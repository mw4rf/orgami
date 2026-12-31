package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.history.ConflictSheet;
import orgami.app.i18n.Messages;
import orgami.app.session.Standing;
import orgami.app.session.SyncState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.sync.GitSync;
import orgami.store.Log;

/** The choice between two versions of a note, in the window, with git and two clones. */
@ExtendWith(HeadlessFx.class)
class ConflictWindowTest {
  private static final String TEXT = "* Walk\nTake the long way.\n* Read\nA page.\n* Rest\nNow.\n";
  private static final String MINE = TEXT.replace("long", "short").replace("A page", "Two pages");
  private static final String THEIRS = TEXT.replace("long", "steep").replace("Now", "Later");
  private static final String OF_BOTH = TEXT.replace("A page", "Two pages").replace("Now", "Later");
  private static final List<String> MARKS = List.of("<<<<<<<", "=======", ">>>>>>>", "|||||||");

  @TempDir private Path directory;
  private final SettableClock clock = new SettableClock("2026-12-02T09:30", ZoneOffset.UTC);
  private final List<String> logged = new CopyOnWriteArrayList<>();
  private TestWorkspace files;
  private TestRepositories repositories;
  private NoteWindow at;

  @BeforeEach
  void prepare() {
    Log.sendTo(
        Optional.of(
            new Log.Sink() {
              @Override
              public void accept(Level level, String source, String message) {
                logged.add(message);
              }

              @Override
              public CompletableFuture<List<String>> tail(int count) {
                return CompletableFuture.completedFuture(List.of());
              }
            }));
    files = new TestWorkspace(directory);
    files.clock = clock;
    repositories = new TestRepositories(directory, files.root(), TEXT);
    files.git =
        new GitSync(
            repositories.starter(),
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
  }

  /** After every path: no mark of a conflict anywhere, and nothing of the texts written down. */
  @AfterEach
  void close() throws IOException {
    try {
      if (at != null) {
        at.close();
      }
      files.close();
      Log.sendTo(Optional.empty());
      repositories.git(repositories.there, "pull", "--quiet", "--ff-only");
      for (Path clone : List.of(repositories.here, repositories.there)) {
        for (var file : files(clone).entrySet()) {
          for (String mark : MARKS) {
            assertFalse(file.getValue().contains(mark), file.getKey());
          }
        }
      }
      List<String> kept = new ArrayList<>(logged);
      Path state = files.data().resolve("state.toml");
      if (Files.exists(state)) {
        kept.add(files.read(state));
      }
      for (String line : kept) {
        for (String word : List.of("steep", "short", "Two pages", "Walk", "a.org")) {
          assertFalse(line.contains(word), line);
        }
      }
    } finally {
      Log.sendTo(Optional.empty());
    }
  }

  // --- Support ----------------------------------------------------------------

  /** The files of a clone, without those of git. */
  private static TreeMap<String, String> files(Path clone) throws IOException {
    TreeMap<String, String> all = new TreeMap<>();
    try (Stream<Path> found = Files.walk(clone)) {
      for (Path file :
          found
              .filter(Files::isRegularFile)
              .filter(file -> !clone.relativize(file).startsWith(".git"))
              .toList()) {
        all.put(clone.relativize(file).toString(), Files.readString(file, StandardCharsets.UTF_8));
      }
    }
    return all;
  }

  private void open() {
    at =
        new NoteWindow(
            files,
            TEXT.getBytes(StandardCharsets.UTF_8),
            "[git]\nenabled = true\nrepository = " + TestWorkspace.quoted(files.root()) + "\n",
            Messages.Language.ENGLISH);
    await(Standing.Kind.UP_TO_DATE);
  }

  private void await(Standing.Kind kind) {
    HeadlessFx.waitUntil(
        kind.toString(),
        () -> {
          SyncState state = at.session.syncProperty().get();
          return state.running().isEmpty() && state.standing().kind() == kind;
        });
    HeadlessFx.awaitLayout(at.scene);
  }

  private void pass(int minutes) {
    clock.set(clock.instant().plus(Duration.ofMinutes(minutes)));
    at.session.refresh();
  }

  private void meetConflict() {
    open();
    repositories.pushFromThere("a.org", THEIRS);
    files.refresh(at.session, files.write("a.org", MINE));
    pass(15);
    await(Standing.Kind.NEEDS_CHOICE);
  }

  private void commitHere(String subject) {
    repositories.git(files.root(), "add", "--all", ".");
    repositories.git(files.root(), "commit", "--quiet", "-m", subject);
  }

  private String head() {
    return repositories.git(files.root(), "rev-parse", "HEAD");
  }

  private List<String> parents() {
    return List.of(repositories.git(files.root(), "log", "-1", "--format=%P").split(" "));
  }

  private String theirs() {
    return repositories.git(repositories.there, "rev-parse", "HEAD");
  }

  private Optional<Node> sheet() {
    return NoteWindow.fx(() ->
        NoteWindow.all(at.scene.getRoot()).filter(ConflictSheet.class::isInstance).findFirst());
  }

  private void openSheet() {
    at.run(CommandId.RESOLVE_CONFLICT);
    awaitRead();
  }

  private void awaitRead() {
    HeadlessFx.waitUntil("read", () -> !choices("Mine").isEmpty() || !choices("Keep").isEmpty());
    HeadlessFx.awaitLayout(at.scene);
  }

  private boolean says(String key) {
    String text = Messages.load(Messages.Language.ENGLISH).text(key);
    return NoteWindow.fx(() ->
        sheet().stream()
            .flatMap(NoteWindow::all)
            .anyMatch(node ->
                node instanceof Label label && label.isVisible() && label.getText().equals(text)));
  }

  private List<ToggleButton> choices(String word) {
    return NoteWindow.fx(() ->
        sheet().stream()
            .flatMap(NoteWindow::all)
            .filter(ToggleButton.class::isInstance)
            .map(ToggleButton.class::cast)
            .filter(button -> button.isManaged() && button.getText().equals(word))
            .filter(button -> button.getParent().isVisible())
            .toList());
  }

  private Button button(String word) {
    return NoteWindow.fx(() ->
        sheet().stream()
            .flatMap(NoteWindow::all)
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> button.getText().equals(word))
            .findFirst()
            .orElseThrow());
  }

  private void press(ButtonBase button) {
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void mergeAndAwaitEnd() {
    assertFalse(button("Merge").isDisabled());
    press(button("Merge"));
    HeadlessFx.waitUntil("closed", () -> sheet().isEmpty());
    await(Standing.Kind.UP_TO_DATE);
  }

  /** One merge of what both sides had, which the remote has too. */
  private void assertOneMerge(String mine, String theirs) {
    assertEquals(List.of(mine, theirs), parents());
    assertEquals(head(), repositories.git(repositories.remote, "rev-parse", "main"));
    assertEquals("", repositories.git(files.root(), "status", "--porcelain"));
    assertEquals("1", repositories.git(files.root(), "rev-list", "--merges", "--count", "HEAD"));
  }

  // --- The choices --------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"Mine, short", "Theirs, steep", "Both, "})
  void theOneEntryIsMergedAsItWasChosen(String word, String way) {
    meetConflict();
    String mine = head();
    openSheet();
    assertEquals(1, choices("Mine").size());
    assertTrue(button("Merge").isDisabled());
    assertEquals(MINE, files.read(at.file));
    press(choices(word).getFirst());
    // The choice alone writes nothing.
    assertEquals(MINE, files.read(at.file));
    assertEquals(mine, head());
    mergeAndAwaitEnd();
    String expected =
        way == null
            ? OF_BOTH.replace(
                "* Walk\nTake the long way.\n",
                "* Walk\nTake the short way.\n* Walk\nTake the steep way.\n")
            : OF_BOTH.replace("long", way);
    assertEquals(expected, files.read(at.file));
    assertEquals(expected.strip(), repositories.pushed("a.org"));
    assertOneMerge(mine, theirs());
    assertEquals(List.of(), at.banners());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void laterLeavesEverythingAsItIs(boolean escape) throws IOException {
    meetConflict();
    openSheet();
    press(choices("Theirs").getFirst());
    String head = head();
    var before = files(files.root());
    int commands = repositories.commands.size();
    if (escape) {
      HeadlessFx.type(KeyCode.ESCAPE);
    } else {
      press(button("Later"));
    }
    HeadlessFx.awaitLayout(at.scene);
    assertTrue(sheet().isEmpty());
    await(Standing.Kind.NEEDS_CHOICE);
    assertEquals(before, files(files.root()));
    assertEquals(head, head());
    assertEquals(commands, repositories.commands.size());
    assertEquals("", repositories.git(files.root(), "status", "--porcelain"));
    assertTrue(at.isEnabled(CommandId.RESOLVE_CONFLICT));
  }

  @Test
  void aFileThatIsNoNoteAndANoteAreMergedTogether() throws IOException {
    open();
    Files.writeString(repositories.there.resolve("readme.txt"), "theirs\n");
    repositories.pushFromThere("a.org", THEIRS);
    files.write("readme.txt", "mine\n");
    files.write("a.org", MINE);
    commitHere("mine");
    String mine = head();
    files.refresh(at.session, at.file);
    pass(15);
    await(Standing.Kind.NEEDS_CHOICE);
    openSheet();
    assertEquals(2, choices("Mine").size());
    assertEquals(1, choices("Both").size());
    press(choices("Mine").getFirst());
    assertTrue(button("Merge").isDisabled());
    press(choices("Theirs").getLast());
    mergeAndAwaitEnd();
    assertEquals(OF_BOTH.replace("long", "short"), files.read(at.file));
    assertEquals("theirs\n", files.read(files.root().resolve("readme.txt")));
    assertOneMerge(mine, theirs());
  }

  @ParameterizedTest
  @CsvSource({"true, Keep", "true, Delete", "false, Keep", "false, Delete"})
  void aNoteThatOneSideDeletedIsKeptOrDeleted(boolean deletedHere, String word) throws IOException {
    // A second note, so that the folder is never without one.
    repositories.pushFromThere("b.org", TEXT);
    repositories.git(files.root(), "pull", "--quiet", "--ff-only");
    open();
    Path file = files.root().resolve("b.org");
    if (deletedHere) {
      repositories.pushFromThere("b.org", THEIRS);
      Files.delete(file);
    } else {
      Files.delete(repositories.there.resolve("b.org"));
      repositories.pushFromThere("c.org", "* C\n");
      files.write("b.org", MINE);
    }
    commitHere("mine");
    String mine = head();
    at.session.refresh();
    pass(15);
    await(Standing.Kind.NEEDS_CHOICE);
    openSheet();
    press(choices(word).getFirst());
    mergeAndAwaitEnd();
    assertEquals(word.equals("Keep"), Files.exists(file));
    if (word.equals("Keep")) {
      assertEquals(deletedHere ? THEIRS : MINE, files.read(file));
    }
    assertOneMerge(mine, theirs());
  }

  // --- When a side moves ----------------------------------------------------------

  @Test
  void aCommitOfTheOtherSideIsTakenIntoANewComparison() {
    meetConflict();
    String mine = head();
    openSheet();
    press(choices("Mine").getFirst());
    String more = THEIRS.replace("A page.", "A page.\nAloud.") + "* New\n";
    repositories.pushFromThere("a.org", more);
    String remote = theirs();
    press(button("Merge"));
    HeadlessFx.waitUntil("again", () -> says("conflict.again"));
    awaitRead();
    assertEquals(mine, head());
    assertEquals(MINE, files.read(at.file));
    assertEquals(remote, repositories.git(repositories.remote, "rev-parse", "main"));
    // That of the entry whose texts are the same; the other one is new.
    assertEquals(2, choices("Mine").size());
    assertTrue(choices("Mine").getFirst().isSelected());
    assertFalse(choices("Mine").getLast().isSelected());
    assertTrue(button("Merge").isDisabled());
    press(choices("Theirs").getLast());
    mergeAndAwaitEnd();
    assertEquals(more.replace("steep", "short"), files.read(at.file));
    assertOneMerge(mine, theirs());
  }

  @Test
  void aCommitMadeHereMeanwhileIsNotMergedUnseen() {
    meetConflict();
    openSheet();
    press(choices("Mine").getFirst());
    // As another program would, unknown to the window.
    files.write("a.org", MINE.replace("short", "shortest"));
    commitHere("meanwhile");
    String mine = head();
    press(button("Merge"));
    HeadlessFx.waitUntil("again", () -> says("conflict.again"));
    awaitRead();
    assertEquals(mine, head());
    assertFalse(choices("Mine").getFirst().isSelected());
    assertTrue(button("Merge").isDisabled());
    press(choices("Mine").getFirst());
    mergeAndAwaitEnd();
    assertEquals(OF_BOTH.replace("long", "shortest"), files.read(at.file));
    assertOneMerge(mine, theirs());
  }

  // --- When nothing may be merged ----------------------------------------------------

  @Test
  void underADryRunNothingIsMerged() throws IOException {
    meetConflict();
    openSheet();
    press(choices("Theirs").getFirst());
    String head = head();
    var before = files(files.root());
    files.preferences(files.read(files.preferencesFile()) + "\n[safety]\ndry_run = true\n");
    at.session.refresh();
    HeadlessFx.waitUntil(
        "dry run", () -> at.session.stateProperty().get().preferences().safety().dryRun());
    HeadlessFx.awaitLayout(at.scene);
    if (!button("Merge").isDisabled()) {
      press(button("Merge"));
      HeadlessFx.waitUntil("told", () -> !button("Later").isDisabled());
    }
    assertTrue(sheet().isPresent());
    assertEquals(head, head());
    assertEquals(before, files(files.root()));
  }
}
