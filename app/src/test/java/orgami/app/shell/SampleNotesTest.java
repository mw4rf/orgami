package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.stream.Stream;
import javafx.scene.control.Button;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.WorkspaceContent;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.Backlinks;
import orgami.engine.links.FoundLink;
import orgami.engine.links.LinkIndex;
import orgami.engine.links.LinkResolver;
import orgami.engine.links.Resolution;
import orgami.engine.preferences.LinkPreferences;

/** Links and notes with the files and the preferences of both samples. No text of them is here. */
@ExtendWith(HeadlessFx.class)
class SampleNotesTest {
  private static final Path SECOND = Path.of("..", "fixtures", "second-sample");

  enum Sample {
    FIRST,
    SECOND
  }

  @TempDir private Path directory;
  private final List<URI> opened = new CopyOnWriteArrayList<>();
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Messages messages;

  private void open(Sample sample) throws IOException {
    files = new TestWorkspace(directory);
    switch (sample) {
      case FIRST -> {
        files.withDemo();
        files.preferences(
            Files.readString(files.preferencesFile()) + "\n[notes.weekly]\nmode = \"file\"\n");
      }
      case SECOND -> {
        Path tree = SECOND.resolve("workspace");
        try (Stream<Path> all = Files.walk(tree)) {
          for (Path file : all.filter(Files::isRegularFile).toList()) {
            files.write(files.root().resolve(tree.relativize(file)), Files.readAllBytes(file));
          }
        }
        files.preferences(
            Files.readString(SECOND.resolve("preferences.toml"))
                .replaceFirst(
                    "roots = \\[\"~/[a-z]*\"\\]",
                    Matcher.quoteReplacement(
                        "roots = [" + TestWorkspace.quoted(files.root()) + "]")));
      }
    }
    messages = Messages.load(Messages.Language.ENGLISH);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      workbench.setLinkOpener(opened::add);
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
  }

  @AfterEach
  void close() {
    HeadlessFx.run(() -> window.stage().hide());
    files.close();
  }

  private WorkspaceContent content() {
    return session.stateProperty().get().content();
  }

  /** The files of the user: the session may still be preparing its own folder. */
  private Map<Path, String> orgFiles() {
    Map<Path, String> all = new TreeMap<>(files.disk());
    all.keySet().removeIf(path -> !path.startsWith(files.root()));
    return all;
  }

  private Map<Path, String> texts() {
    Map<Path, String> all = new TreeMap<>();
    for (Path file : orgFiles().keySet()) {
      if (Files.isRegularFile(file)) {
        all.put(file, files.read(file));
      }
    }
    return all;
  }

  private OrgEditor editor() {
    return workbench.notes().editor();
  }

  /** A file in a folder that is made after the question, or a heading in the tree of days. */
  @ParameterizedTest
  @EnumSource
  void theNoteOfTheWeekIsMadeAsThePreferencesSay(Sample sample) throws IOException {
    open(sample);
    Map<Path, String> before = texts();
    HeadlessFx.run(window.commands().get(CommandId.OPEN_WEEKLY_NOTE)::run);
    if (sample == Sample.FIRST) {
      HeadlessFx.waitUntil(
          "question", () -> window.stage().getScene().getRoot().lookup(".primary-button") != null);
      assertEquals(before, texts());
      HeadlessFx.run(() ->
          NoteWindow.all(window.stage().getScene().getRoot())
              .filter(node ->
                  node instanceof Button button
                      && button.getText().equals(messages.text("notes.folder.yes")))
              .map(Button.class::cast)
              .findFirst()
              .orElseThrow()
              .fire());
    }
    LocalDate today = session.stateProperty().get().today();
    String week =
        String.format(
            Locale.ROOT,
            "%d-W%02d",
            today.get(IsoFields.WEEK_BASED_YEAR),
            today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    HeadlessFx.waitUntil("note", () -> editor().passage().isPresent());
    Map<Path, String> after = texts();
    Path file = HeadlessFx.call(() -> editor().passage().orElseThrow().path());
    String text = after.remove(file);
    String old = before.remove(file);
    assertEquals(before, after, "no other file");
    if (sample == Sample.FIRST) {
      assertEquals(week + ".org", file.getFileName().toString());
      assertTrue(old == null && text.endsWith("#+title: " + week + "\n"));
    } else {
      assertEquals(1, text.lines().filter(line -> line.equals("** " + week)).count());
      List<String> lines = new ArrayList<>(text.lines().toList());
      old.lines().forEach(lines::remove);
      lines.removeIf(String::isBlank);
      assertTrue(lines.size() <= 2, "the week, and its year if it was missing");
    }
  }

  @ParameterizedTest
  @EnumSource
  void everyLinkIsFollowedAndSeenFromItsTarget(Sample sample) throws IOException {
    open(sample);
    Map<Path, String> disk = orgFiles();
    WorkspaceContent content = content();
    LinkResolver resolver =
        new LinkResolver(LinkIndex.of(content.index()), content.roots(), session.home());
    Backlinks rebuilt = Backlinks.of(resolver);
    HeadlessFx.waitUntil("links", () -> workbench.backlinks().found(content).isPresent());
    Backlinks found = HeadlessFx.call(() -> workbench.backlinks().found(content).orElseThrow());
    int inside = 0;
    int refused = 0;
    for (var index : content.index().files()) {
      FileOutline outline = index.outline();
      Path file = outline.file().path();
      assertEquals(rebuilt.to(file), found.to(file));
      for (EntryInfo entry : outline.entries()) {
        assertEquals(rebuilt.to(entry), found.to(entry));
      }
      for (FoundLink link : FoundLink.all(outline)) {
        int before = opened.size();
        HeadlessFx.run(() -> workbench.edit(Passage.wholeFile(outline)));
        HeadlessFx.waitUntil(
            "file", () -> editor().passage().filter(one -> one.path().equals(file)).isPresent());
        HeadlessFx.run(() -> {
          editor().requestFocus();
          editor().moveTo(editor().passage().orElseThrow().offsetOf(link.link().span().start()));
          editor().followLink();
        });
        switch (resolver.resolve(link)) {
          case Resolution.Found target -> {
            inside++;
            HeadlessFx.waitUntil(
                "target",
                () ->
                    editor()
                        .passage()
                        .filter(one ->
                            one.path().equals(target.file()) && one.entry().equals(target.entry()))
                        .isPresent());
            LinkedFrom expected =
                LinkedFrom.of(
                    target.entry().map(rebuilt::to).orElseGet(() -> rebuilt.to(target.file())),
                    content,
                    PlaceNames.titles(content),
                    LinkPreferences.DEFAULTS.shown());
            assertTrue(expected.total() > 0);
            HeadlessFx.waitUntil(
                "list",
                () ->
                    (target.entry().isPresent()
                            ? workbench.backlinks().ofEntry()
                            : workbench.backlinks().ofFile())
                        .shown()
                        .equals(expected));
          }
          case Resolution.External(String type, _)
              when List.of("http", "https", "mailto").contains(type) ->
              HeadlessFx.waitUntil("opened", () -> opened.size() == before + 1);
          case Resolution.External _, Resolution.Unresolved _ -> {
            refused++;
            HeadlessFx.waitUntil(
                "told or offered",
                () ->
                    window.stage().getScene().getRoot().lookup(".editor-prompt") != null
                        || !window.banners().banners().isEmpty());
            assertEquals(before, opened.size());
          }
        }
      }
    }
    // Whatever the first sample links to is elsewhere.
    assertEquals(sample == Sample.SECOND, inside > 0, "links inside");
    assertTrue(inside + refused + opened.size() > 0, "no link at all");
    assertEquals(disk, orgFiles());
  }

  @ParameterizedTest
  @EnumSource
  void theNotesAreListedAndTheNoteOfADayIsMade(Sample sample) throws IOException {
    open(sample);
    List<Path> listed =
        HeadlessFx.call(() ->
            workbench.sidebar().rows().stream()
                .map(SidebarModel.Row::key)
                .filter(SidebarItem.Note.class::isInstance)
                .map(key -> ((SidebarItem.Note) key).path())
                .sorted()
                .toList());
    List<Path> expected =
        orgFiles().keySet().stream()
            .filter(path -> path.startsWith(files.root().resolve("handbook")))
            .filter(path -> path.toString().endsWith(".org"))
            .sorted()
            .toList();
    assertEquals(expected, listed);
    assertEquals(sample == Sample.SECOND, !listed.isEmpty());

    LocalDate day = session.stateProperty().get().today().minusDays(3);
    Map<Path, String> before = orgFiles();
    Path tree = files.root().resolve("desk/visitors.org");
    String visitors = sample == Sample.SECOND ? files.read(tree) : "";
    HeadlessFx.run(() -> workbench.notebook().openDay(day));
    if (sample == Sample.FIRST) {
      // Its folder is not there: nothing is made before the user agrees.
      HeadlessFx.waitUntil(
          "question", () -> window.stage().getScene().getRoot().lookup(".sheet") != null);
      assertEquals(before, orgFiles());
      return;
    }
    HeadlessFx.waitUntil(
        "day",
        () ->
            editor()
                .passage()
                .flatMap(Passage::entry)
                .filter(entry -> entry.title().startsWith(day.toString()))
                .isPresent());
    // What was there is there still, in the same order.
    int at = 0;
    List<String> lines = files.read(tree).lines().toList();
    for (String line : visitors.lines().toList()) {
      while (at < lines.size() && !lines.get(at).equals(line)) {
        at++;
      }
      assertTrue(at < lines.size(), "a line is gone");
      at++;
    }
    Map<Path, String> after = orgFiles();
    before.keySet().removeIf(path -> path.equals(tree) || Files.isDirectory(path));
    after.keySet().removeIf(path -> path.equals(tree) || Files.isDirectory(path));
    assertEquals(before, after);
  }
}
