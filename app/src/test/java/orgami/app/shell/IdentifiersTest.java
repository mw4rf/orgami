package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;

/** The identifiers that {@code ids.ensure} gives without being asked, in the window. */
@ExtendWith(HeadlessFx.class)
class IdentifiersTest {
  private static final Pattern ID = Pattern.compile("(?m)^:ID: +(\\S+)$");
  private static final Pattern UUID =
      Pattern.compile("(?i)[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
  private static final String GIVEN = ":PROPERTIES:\n:ID:       *\n:END:\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    if (note != null) {
      note.close();
    }
    files.close();
  }

  /** The preferences of a sample, with a value for {@code ids.ensure}. */
  private String sample(String resource, String folder, String ensure) throws IOException {
    return Files.readString(Path.of("..", "fixtures" + resource))
        .replace("\"" + folder + "\"", TestWorkspace.quoted(files.root()))
        .replaceFirst("(?m)^ensure = .*$", "ensure = \"" + ensure + "\"");
  }

  private void open(String settings, String text) {
    files.write("a.org", text);
    files.preferences(settings + EntryWindow.ALL);
    at = EntryWindow.opened(files, messages);
  }

  private String text() {
    return files.read(files.root().resolve("a.org"));
  }

  /** Waits for a text in which {@code *} stands for each identifier that is made. */
  private String await(String expected) {
    HeadlessFx.waitUntil("file", () -> masked(text()).equals(expected));
    return text();
  }

  private static String masked(String text) {
    Matcher id = ID.matcher(text);
    return id.replaceAll(found ->
        UUID.matcher(found.group(1)).matches()
            ? ":ID:       *"
            : Matcher.quoteReplacement(found.group()));
  }

  @ParameterizedTest
  @CsvSource({"/demo/preferences.toml, ~/org", "/second-sample/preferences.toml, ~/toolshed"})
  void aChangedEntryGetsOneInTheSameWrite(String resource, String folder) throws IOException {
    String before = "* A\ntext\n* B\n:PROPERTIES:\n:ID: own\n:END:\n* C\n";
    open(sample(resource, folder, "touched"), before);
    at.select("A");
    at.type(messages.text("inspector.title"), "New");
    String written = await(before.replace("* A\n", "* New\n" + GIVEN));

    at.run(CommandId.UNDO);
    at.awaitFile(before);
    at.run(CommandId.REDO);
    at.awaitFile(written);

    // What has one keeps it.
    at.select("New");
    at.type(messages.text("inspector.title"), "Again");
    at.awaitFile(written.replace("* New", "* Again"));
    at.select("B");
    at.type(messages.text("inspector.title"), "Other");
    at.awaitFile(written.replace("* New", "* Again").replace("* B", "* Other"));
  }

  @ParameterizedTest
  @CsvSource({"/demo/preferences.toml, ~/org", "/second-sample/preferences.toml, ~/toolshed"})
  void everyEntryOfTheFileGetsOneAndOneUndoTakesAll(String resource, String folder)
      throws IOException {
    String before = "#+TITLE: T\n* A\ntext\n** B\n:PROPERTIES:\n:ID: own\n:END:\n* C\n";
    open(sample(resource, folder, "file"), before);
    files.write("b.org", "* Other\n");
    at.select("A");
    at.type(messages.text("inspector.title"), "New");
    String written =
        await(before.replace("* A\n", "* New\n" + GIVEN).replace("* C\n", "* C\n" + GIVEN));
    // The other files are not written.
    assertEquals("* Other\n", files.read(files.root().resolve("b.org")));

    at.run(CommandId.UNDO);
    at.awaitFile(before);
    HeadlessFx.waitUntil(
        "nothing left", () -> at.window.commands().get(CommandId.UNDO).disabled().get());
    at.run(CommandId.REDO);
    at.awaitFile(written);
  }

  /** The second change is asked for before the first one is over: each can still be undone. */
  @Test
  void twoChangesAtOnceAreTwoSteps() throws IOException {
    open(sample("/second-sample/preferences.toml", "~/toolshed", "file"), "* A\n* B\n");
    HeadlessFx.run(() -> {
      for (EntryRow row : at.rows()) {
        at.session
            .writer()
            .submit(
                Change.title(new SelectedEntry(row.entry()), row.plainTitle() + " new"), _ -> {});
      }
    });
    String written = await("* A new\n" + GIVEN + "* B new\n" + GIVEN);
    at.run(CommandId.UNDO);
    HeadlessFx.waitUntil("one", () -> !text().equals(written));
    at.run(CommandId.UNDO);
    at.awaitFile("* A\n* B\n");
  }

  @Test
  void withNothingAskedNothingIsGiven() throws IOException {
    for (String ensure : new String[] {"never", "created"}) {
      open(sample("/second-sample/preferences.toml", "~/toolshed", ensure), "* A\n* B\n");
      at.select("A");
      at.type(messages.text("inspector.title"), "New");
      at.awaitFile("* New\n* B\n");
      HeadlessFx.run(at.window.stage()::close);
      at = null;
      files.close();
      files = new TestWorkspace(directory.resolve(ensure));
    }
  }

  // --- The note editor -------------------------------------------------------

  private void edit(String resource, String folder, String ensure, String text) throws IOException {
    String settings = sample(resource, folder, ensure);
    note = new NoteWindow(files, text.getBytes(StandardCharsets.UTF_8), settings, Language.ENGLISH);
    note.edit("A");
  }

  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org, created",
    "/second-sample/preferences.toml, ~/toolshed, created",
    "/demo/preferences.toml, ~/org, touched",
    "/second-sample/preferences.toml, ~/toolshed, file",
  })
  void aHeadingThatIsTypedGetsOneAtTheSave(String resource, String folder, String ensure)
      throws IOException {
    edit(resource, folder, ensure, "* A\n** Old\ntext\n");
    note.replace("text\n", "text\n** New\nmore\n");
    note.run(CommandId.SAVE);
    String given =
        switch (ensure) {
          case "created" -> "* A\n** Old\ntext\n** New\n" + GIVEN + "more\n";
          case "touched" -> "* A\n** Old\ntext\n** New\n" + GIVEN + "more\n";
          default -> "* A\n" + GIVEN + "** Old\n" + GIVEN + "text\n** New\n" + GIVEN + "more\n";
        };
    String written = await(given);
    String shown = written.substring(written.indexOf("** Old"));
    HeadlessFx.waitUntil("shown", () -> note.text().equals(shown));
    assertTrue(NoteWindow.fx(() -> !note.editor().isModified()));

    // The next save keeps them all.
    note.replace("more\n", "last\n");
    note.run(CommandId.SAVE);
    String expected = written.replace("more\n", "last\n");
    note.awaitFile(expected);
  }

  /** What is typed while the file is being completed stays, and the next save keeps the lines. */
  @Test
  void whatIsTypedDuringTheSaveKeepsTheIdentifiers() throws IOException {
    edit("/second-sample/preferences.toml", "~/toolshed", "file", "* A\n** Old\ntext\n");
    note.replace("text\n", "text\n** New\nmore\n");
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      String text = note.editor().text();
      note.window.commands().get(CommandId.SAVE).run();
      // Before anything can come back from the session.
      TextPoint end = control.document().pointAt(text.indexOf("more") + "more".length());
      control.select(end, end);
      control.type(" and more");
    });
    HeadlessFx.waitUntil("taken", () -> masked(note.text()).contains("** New\n" + GIVEN));
    note.run(CommandId.SAVE);
    await("* A\n" + GIVEN + "** Old\n" + GIVEN + "text\n** New\n" + GIVEN + "more and more\n");
  }
}
