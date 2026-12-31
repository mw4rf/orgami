package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import orgami.app.controls.AgendaListView;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/**
 * The two sample workspaces with their preferences, for the scenarios. What a scenario works on is
 * found by its dates and by what the preferences say of it: no text of the samples is in a test,
 * and none in what a test says when it fails.
 */
enum Sample {
  /** The demonstration workspace. */
  FIRST(Path.of("..", "fixtures", "demo", "preferences.toml")),
  /** An unrelated one. */
  SECOND(Path.of("..", "fixtures", "second-sample", "preferences.toml"));

  private final Path preferences;

  Sample(Path preferences) {
    this.preferences = preferences;
  }

  /** Copies the files and the preferences, with the folder of the test in place of the own one. */
  void copyTo(TestWorkspace files) {
    if (this == FIRST) {
      files.withDemo();
    } else {
      Path tree = preferences.resolveSibling("workspace");
      try (Stream<Path> all = Files.walk(tree)) {
        for (Path file : all.filter(Files::isRegularFile).toList()) {
          files.write(files.root().resolve(tree.relativize(file)), Files.readAllBytes(file));
        }
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    String text = files.read(preferences);
    String folder = text.replaceFirst("(?s).*?\nroots = \\[\"([^\"]*)\"].*", "$1");
    files.preferences(
        text.replace("\"" + folder + "\"", TestWorkspace.quoted(files.root()))
                .replace("\"" + folder + "/", "\"" + TestWorkspace.escaped(files.root()) + "/")
                // Git is on demand here, as in withDemo: by itself it would say that it is not
                // ready.
                .replace("[git]\n", "[git]\ncommit = \"manual\"\nsync = \"manual\"\n")
            + EntryWindow.ALL);
  }

  /** Clicks a view in the sidebar, and waits for its rows. */
  static void openView(EntryWindow at, String name) {
    HeadlessFx.click(
        at.scene,
        () ->
            at.scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node.isVisible()
                        && node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row item
                        && item.label().equals(name))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil(
        "view",
        () ->
            Stream.of(".view-title", ".page-title")
                    .map(at.scene::lookup)
                    .anyMatch(title -> title instanceof Labeled text && text.getText().equals(name))
                && at.list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  /** The entries that the session has read. */
  static Stream<EntryInfo> entries(Session session) {
    return EntryWindow.fx(() -> session.stateProperty().get()).content().listedFiles().stream()
        .flatMap(file -> file.entries().stream());
  }

  /** Returns the one entry that a condition is true of. */
  static EntryInfo only(Session session, Predicate<EntryInfo> condition) {
    List<EntryInfo> found = entries(session).filter(condition).toList();
    assertEquals(1, found.size(), "entries found");
    return found.getFirst();
  }

  /** Whether a row is that of an entry. Titles are there more than once in the samples. */
  static boolean isOf(EntryRow row, EntryInfo entry) {
    return path(row.entry()).equals(path(entry)) && row.entry().line() == entry.line();
  }

  /** Selects an entry in the list, and waits until the inspector shows it. */
  static void select(EntryWindow at, EntryInfo entry) {
    HeadlessFx.waitUntil("row", () -> at.list().select(row -> isOf(row, entry)));
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            at.workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().line() == entry.line())
                .isPresent());
    HeadlessFx.awaitLayout(at.scene);
  }

  static Path path(EntryInfo entry) {
    return entry.file().path();
  }

  /** The place of an entry among those of its file. */
  static int index(EntryInfo entry) {
    return entry.file().document().allEntries().indexOf(entry.entry());
  }

  static String ownText(EntryInfo entry) {
    return entry.file().document().source().text(entry.entry().ownSpan());
  }

  /** Whether an entry is scheduled, or due, on a day; what follows the date does not matter. */
  static boolean has(EntryInfo entry, String keyword, LocalDate day) {
    return ownText(entry).contains(keyword + ": <" + day + " ");
  }

  static boolean isOpen(EntryInfo entry) {
    return entry.state().filter(EntryInfo.State.ACTIVE::equals).isPresent();
  }

  /** What an operation of the engine makes of a file, without the window and the store. */
  static String after(
      Operation operation,
      Preferences preferences,
      Path file,
      String text,
      int entry,
      LocalDateTime now) {
    var read = new SettingsReader(preferences).read(file, SourceText.of(text));
    Outcome outcome = operation.plan(new Situation(read, OptionalInt.of(entry), preferences, now));
    return assertInstanceOf(Outcome.Planned.class, outcome)
        .plan()
        .apply(read.document().source())
        .text()
        .text();
  }
}
