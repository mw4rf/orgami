package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import javafx.event.ActionEvent;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.note.Passage;
import orgami.app.session.WorkspaceContent;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.BacklinkSection;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.Backlinks;
import orgami.engine.links.LinkIndex;
import orgami.engine.links.LinkResolver;
import orgami.engine.preferences.LinkPreferences;

/** What links to the entry or the file that is shown. */
@ExtendWith(HeadlessFx.class)
class BacklinksPanelTest {
  private static final String TARGETS =
      """
      #+title: Trees
      * Oak
      :PROPERTIES:
      :ID: oak-1
      :END:
      Strong wood.
      * Pine
      Soft wood.
      """;

  private static final String LINKS =
      """
      #+title: Walks
      Everything about [[file:../a.org][the trees]].
      * Forest
      ** North path
      Nothing here,
      but [[id:oak-1][a strong one]] there, and [[https://example.org][a page]].
      Again [[file:../a.org::*Oak]].
      * To [[id:oak-1][the oak]]
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path walks;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    walks = files.write("sub/walks.org", LINKS);
  }

  @AfterEach
  void close() {
    note.close();
    files.close();
  }

  private void open(Messages.Language language) {
    note =
        new NoteWindow(
            files, TARGETS.getBytes(java.nio.charset.StandardCharsets.UTF_8), "", language);
  }

  private BacklinkSection ofEntry() {
    return note.workbench.backlinks().ofEntry();
  }

  private BacklinkSection ofFile() {
    return note.workbench.backlinks().ofFile();
  }

  private WorkspaceContent content() {
    return note.session.stateProperty().get().content();
  }

  private void awaitRows(BacklinkSection section, int total) {
    HeadlessFx.waitUntil("rows", () -> section.shown().total() == total);
    HeadlessFx.awaitLayout(note.scene);
  }

  private Optional<String> edited() {
    return NoteWindow.fx(
        () -> note.editor().passage().flatMap(Passage::entry).map(EntryInfo::title));
  }

  @Test
  void anEntryHasWhatLinksToItWithItsLine() {
    open(Messages.Language.ENGLISH);
    note.select("Oak");
    awaitRows(ofEntry(), 2);

    List<LinkedFrom.Row> rows = ofEntry().shown().rows();
    assertEquals("North path", rows.get(0).name());
    assertEquals(TestWorkspace.shown("sub/walks.org › Forest"), rows.get(0).place());
    assertEquals("but a strong one there, and a page.", rows.get(0).line());
    assertEquals(2, rows.get(0).links());
    assertEquals("To the oak", rows.get(1).name());
    assertEquals(TestWorkspace.shown("sub/walks.org"), rows.get(1).place());
    assertEquals("", rows.get(1).line());
    assertTrue(note.says("Linked from 2 places"));
    assertTrue(note.says(TestWorkspace.shown("sub/walks.org › Forest · 2 links")));

    note.select("Pine");
    awaitRows(ofEntry(), 0);
    assertFalse(NoteWindow.fx(() -> ofEntry().isVisible()));
    assertFalse(note.says("Linked from"));
  }

  /** The list is one part of the form among others: a value that is changed there leaves it. */
  @Test
  void itStandsBelowTypedAndInheritedValues() {
    note =
        new NoteWindow(
            files,
            """
            * Wood
            :PROPERTIES:
            :Region: north
            :END:
            ** Oak
            :PROPERTIES:
            :ID: oak-1
            :Effort: 1:30
            :END:
            """
                .getBytes(java.nio.charset.StandardCharsets.UTF_8),
            """
            [[property]]
            key = "Effort"
            type = "duration"
            [[property]]
            key = "Region"
            type = "text"
            inherit = true
            """,
            Messages.Language.ENGLISH);
    note.select("Oak");
    awaitRows(ofEntry(), 2);
    assertTrue(note.says(note.messages.text("property.from", "Wood")));
    Snapshots.save("backlinks-properties", note.scene);

    TextField effort =
        NoteWindow.fx(() ->
            note.scene.getRoot().lookupAll(".text-field").stream()
                .map(TextField.class::cast)
                .filter(field -> field.getText().equals("1:30"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> {
      effort.requestFocus();
      effort.setText("2h");
      effort.fireEvent(new ActionEvent());
    });
    HeadlessFx.waitUntil(
        "written", () -> files.read(note.file).matches("(?s).*:Effort: +2:00\n.*"));
    HeadlessFx.waitUntil("links", () -> note.workbench.backlinks().found(content()).isPresent());
    awaitRows(ofEntry(), 2);
    assertTrue(NoteWindow.fx(() -> ofEntry().isVisible()));
  }

  @Test
  void aFileHasWhatLinksToItInTheOutlineAndInTheEditor() {
    open(Messages.Language.ENGLISH);
    HeadlessFx.run(
        () -> note.workbench.edit(Passage.wholeFile(content().outline(note.file).orElseThrow())));

    awaitRows(ofFile(), 1);

    LinkedFrom.Row row = ofFile().shown().rows().getFirst();
    assertEquals("Walks", row.name());
    assertEquals("Everything about the trees.", row.line());
    assertTrue(note.says("Trees"));
    assertFalse(note.says(note.messages.text("empty.inspector.title")));

    HeadlessFx.run(() -> ofFile().buttons().getFirst().fire());
    awaitRows(ofFile(), 0);
    HeadlessFx.waitUntil(
        "nothing selected", () -> note.says(note.messages.text("empty.inspector.title")));
    assertTrue(note.workbench.selectedEntriesProperty().get().isEmpty());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aRowGoesToItsEntryByAClickAndByEnter(boolean enter) {
    open(Messages.Language.ENGLISH);
    note.edit("Oak");
    awaitRows(ofEntry(), 2);
    note.replace("Strong wood", "Old wood");

    HeadlessFx.run(() -> {
      var button = ofEntry().buttons().getFirst();
      if (enter) {
        button.requestFocus();
        button.fireEvent(
            new KeyEvent(
                KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false));
      } else {
        button.fire();
      }
    });

    note.awaitInspector("North path");
    assertEquals(Optional.empty(), edited());
    assertTrue(files.read(note.file).contains("\nOld wood.\n"));
  }

  @Test
  void theListIsRightAfterASaveAndAfterAnotherProgram() {
    open(Messages.Language.ENGLISH);
    note.select("Pine");
    awaitRows(ofEntry(), 0);

    files.edit(walks, "Nothing here", "See [[file:../a.org::*Pine]]");
    files.refresh(note.session, walks);
    awaitRows(ofEntry(), 1);
    assertEquals("See *Pine".length() > 0 ? 1 : 0, ofEntry().shown().rows().getFirst().links());

    // Without a link, this entry is left alone; its own link to itself counts.
    note.edit("Pine");
    note.replace("Soft wood", "See [[*Pine][itself]]");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    awaitRows(ofEntry(), 2);
    assertEquals("See itself.", ofEntry().shown().rows().getFirst().line());
  }

  @Test
  void aLongListIsCut() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 60; i++) {
      text.append("* Walk ").append(i).append("\n[[id:oak-1]]\n");
    }
    files.write("sub/walks.org", text.toString());
    open(Messages.Language.ENGLISH);
    note.select("Oak");
    awaitRows(ofEntry(), 60);
    assertEquals(LinkPreferences.DEFAULTS.shown(), NoteWindow.fx(() -> ofEntry().buttons().size()));
    assertTrue(note.says("10 more"));
  }

  @ParameterizedTest
  @ValueSource(longs = {1, 2, 3})
  void afterEachChangeTheListIsThatOfAFullRebuild(long seed) {
    open(Messages.Language.ENGLISH);
    Random random = new Random(seed);
    List<Path> all = List.of(note.file, walks, files.write("c.org", "* C\n"));
    files.refresh(note.session, all.getLast());
    for (int step = 0; step < 25; step++) {
      Path file = all.get(random.nextInt(all.size()));
      String text = randomText(random);
      if (random.nextBoolean()) {
        files.write(file, text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        files.refresh(note.session, file);
      } else {
        HeadlessFx.run(
            () -> note.workbench.edit(Passage.wholeFile(content().outline(file).orElseThrow())));
        String before = note.text();
        if (before.equals(text)) {
          continue;
        }
        HeadlessFx.run(() -> {
          var document = note.control().document();
          note.control().select(document.pointAt(0), document.end());
          note.control().type(text);
        });
        note.run(CommandId.SAVE);
        HeadlessFx.waitUntil("written", () -> files.read(file).equals(text));
        HeadlessFx.waitUntil("saved", () -> !note.editor().isModified());
      }
      check(random, all);
    }
  }

  private static final List<String> LINES =
      List.of(
          "* Oak",
          "* Pine",
          "** Birch",
          "* A\n:PROPERTIES:\n:ID: one\n:END:",
          "* B\n:PROPERTIES:\n:ID: two\n:END:",
          "[[id:one]] and [[id:two][two]]",
          "[[*Oak]]",
          "file:a.org",
          "[[file:../a.org::*Pine][up]]",
          "[[file:sub/walks.org::*Birch][down]]",
          "[[file:c.org]] [[file:c.org::spot]]",
          "Here is <<spot>>.",
          "Words, https://example.org");

  private static String randomText(Random random) {
    StringBuilder text = new StringBuilder();
    // Often there is no link at all.
    int bound = random.nextInt(4) == 0 ? 3 : LINES.size();
    for (int lines = random.nextInt(8); lines >= 0; lines--) {
      text.append(LINES.get(random.nextInt(bound))).append('\n');
    }
    return text.toString();
  }

  /** Every entry and file has the links of a rebuild; what is shown is what they are for one. */
  private void check(Random random, List<Path> all) {
    HeadlessFx.waitUntil("links", () -> note.workbench.backlinks().found(content()).isPresent());
    WorkspaceContent now = content();
    Backlinks found = NoteWindow.fx(() -> note.workbench.backlinks().found(now).orElseThrow());
    Backlinks rebuilt =
        Backlinks.of(new LinkResolver(LinkIndex.of(now.index()), now.roots(), note.session.home()));
    List<EntryInfo> entries = new ArrayList<>();
    for (Path path : all) {
      assertEquals(rebuilt.to(path), found.to(path));
      for (EntryInfo entry : now.outline(path).orElseThrow().entries()) {
        entries.add(entry);
        assertEquals(rebuilt.to(entry), found.to(entry));
      }
    }
    Path file = all.get(random.nextInt(all.size()));
    HeadlessFx.run(() -> note.workbench.openFile(file));
    if (now.outline(file).orElseThrow().entries().isEmpty() || random.nextInt(3) == 0) {
      HeadlessFx.run(() -> note.workbench.edit(Passage.wholeFile(now.outline(file).orElseThrow())));
      LinkedFrom expected =
          LinkedFrom.of(
              rebuilt.to(file), now, PlaceNames.titles(now), LinkPreferences.DEFAULTS.shown());
      HeadlessFx.waitUntil(
          "list of the file",
          () -> ofFile().shown().equals(expected) && ofEntry().shown().total() == 0);
    } else {
      List<EntryInfo> of = entries.stream().filter(one -> one.file().path().equals(file)).toList();
      EntryInfo entry = of.get(random.nextInt(of.size()));
      HeadlessFx.run(() -> note.workbench.goTo(entry));
      LinkedFrom expected =
          LinkedFrom.of(
              rebuilt.to(entry), now, PlaceNames.titles(now), LinkPreferences.DEFAULTS.shown());
      HeadlessFx.waitUntil(
          "list of the entry",
          () -> ofEntry().shown().equals(expected) && ofFile().shown().total() == 0);
    }
  }

  /** {@code links.shown} */
  @Test
  void onlyAsManyPlacesAreListedAsThePreferencesSay() {
    note =
        new NoteWindow(
            files,
            TARGETS.getBytes(java.nio.charset.StandardCharsets.UTF_8),
            "[links]\nshown = 1\n",
            Messages.Language.ENGLISH);
    note.select("Oak");
    awaitRows(ofEntry(), 2);
    assertEquals(1, ofEntry().shown().rows().size());
    assertTrue(note.says(note.messages.count("backlinks.more", 1)));

    files.preferences(files.read(files.preferencesFile()).replace("shown = 1\n", "shown = 2\n"));
    note.session.refresh();
    HeadlessFx.waitUntil("both", () -> ofEntry().shown().rows().size() == 2);
  }

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void theListIsReadable(Messages.Language language) {
    open(language);
    note.select("Oak");
    awaitRows(ofEntry(), 2);
    String name = language.name().toLowerCase(Locale.ROOT);
    Snapshots.save("backlinks-entry-" + name, note.scene);
    HeadlessFx.run(() -> note.workbench.openFile(note.file));
    HeadlessFx.run(
        () -> note.workbench.edit(Passage.wholeFile(content().outline(note.file).orElseThrow())));
    awaitRows(ofFile(), 1);
    Snapshots.save("backlinks-file-" + name, note.scene);
  }
}
