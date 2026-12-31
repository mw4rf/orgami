package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.session.SessionState.Loading;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.sync.GitSync;
import orgami.store.ChangeDetector;
import orgami.store.ReadOnlyReason;
import orgami.store.ScanProblem;

@ExtendWith(HeadlessFx.class)
class SessionTest {
  @TempDir private Path directory;
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    // There is no window here, and the preferences are compared with those of the files.
    files.layout = Optional.empty();
  }

  @AfterEach
  void close() {
    files.close();
  }

  private SessionState start(Optional<Path> override) {
    Session session = files.session(override);
    session.start();
    return TestWorkspace.await(
        session, state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
  }

  private SessionState start() {
    return start(Optional.empty());
  }

  /** What it would have looked at in an hour keeps its thread no longer than it is open. */
  @Test
  void theThreadOfAClosedSessionEnds() {
    files.write("a.org", "* A\n");
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    Set<Thread> before = sessionThreads();
    files.open();
    Set<Thread> own = sessionThreads();
    own.removeAll(before);
    assertFalse(own.isEmpty());
    files.close();
    HeadlessFx.waitUntil("end", () -> own.stream().noneMatch(Thread::isAlive));
  }

  // --- Notifications of the system --------------------------------------------

  /** Notes what the session asks for: "again" or "first", and "stopped" for each folder. */
  private List<String> recordedWakeUps() {
    List<String> asked = Collections.synchronizedList(new ArrayList<>());
    files.wakeUps =
        again ->
            (_, wakeUp) -> {
              asked.add(again ? "again" : "first");
              wakeUp.run();
              return Optional.of(() -> asked.add("stopped"));
            };
    return asked;
  }

  private String withWatch(boolean watch, String more) {
    return "[workspace]\nroots = ["
        + TestWorkspace.quoted(files.root())
        + "]\nwatch = "
        + watch
        + "\n"
        + more;
  }

  @Test
  void aDryRunIsToldOfChangesToo() {
    List<String> asked = recordedWakeUps();
    files.preferences(withWatch(true, "[safety]\ndry_run = true\n"));

    start();
    assertEquals(List.of("first"), asked);

    files.close();
    assertEquals(List.of("first", "stopped"), asked);
  }

  @Test
  void whoeverTurnsTheNotificationsOnAgainAsksForWhatWasGivenUp() {
    List<String> asked = recordedWakeUps();
    files.preferences(withWatch(true, ""));
    Session session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);

    files.preferences(withWatch(false, ""));
    session.refresh();
    HeadlessFx.waitUntil("off", () -> asked.equals(List.of("first", "stopped")));
    files.preferences(withWatch(true, ""));
    session.refresh();
    HeadlessFx.waitUntil("on", () -> asked.equals(List.of("first", "stopped", "again")));
    // Another change of the preferences asks for nothing.
    files.preferences(withWatch(true, "[log]\ndone = \"time\"\n"));
    session.refresh();

    HeadlessFx.waitUntil(
        "open again", () -> asked.equals(List.of("first", "stopped", "again", "stopped", "first")));
  }

  private static Set<Thread> sessionThreads() {
    return Thread.getAllStackTraces().keySet().stream()
        .filter(thread -> thread.getName().equals("orgami-session"))
        .collect(Collectors.toSet());
  }

  // --- Preferences -----------------------------------------------------------

  /** Keeps every state that is published, in order. */
  private static List<SessionState> recorded(Session session) {
    List<SessionState> states = Collections.synchronizedList(new ArrayList<>());
    HeadlessFx.run(() -> session.stateProperty().addListener((_, _, state) -> states.add(state)));
    return states;
  }

  @Test
  void preferencesThatChangeApplyWithoutLosingSightOfTheFiles() {
    files.withDemo();
    files.write("a.org", "* BLOCKED A\n");
    Session session = files.open();
    SessionState before = HeadlessFx.call(() -> session.stateProperty().get());
    int entries = before.content().entryCount();
    List<SessionState> published = recorded(session);

    String text = files.read(files.preferencesFile());
    files.preferences(text + "\n[[todo.sequence]]\nactive = [\"BLOCKED\"]\ndone = [\"DROPPED\"]\n");
    session.refresh();
    SessionState after =
        TestWorkspace.await(session, state -> !state.preferences().equals(before.preferences()));

    assertEquals(
        Optional.of("BLOCKED"),
        after
            .content()
            .outline(files.root().resolve("a.org"))
            .orElseThrow()
            .entries()
            .getFirst()
            .keyword());
    assertEquals(entries, after.content().entryCount());
    assertTrue(published.stream().allMatch(state -> state.phase() instanceof Ready));
    assertTrue(published.stream().allMatch(state -> state.content().entryCount() == entries));

    // The files are followed as before.
    Path added = files.write("b.org", "* B\n");
    assertEquals(entries + 1, files.refresh(session, added).content().entryCount());
  }

  @Test
  void aMistakeInThePreferencesLeavesTheFormerOnesInForce() {
    files.withDemo();
    Session session = files.open();
    String text = files.read(files.preferencesFile());
    SessionState before = HeadlessFx.call(() -> session.stateProperty().get());

    files.preferences(text + "\n[agenda\n");
    session.refresh();
    SessionState wrong = TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    assertEquals(before.preferences(), wrong.preferences());
    assertSame(before.content(), wrong.content());

    files.preferences(text);
    session.refresh();
    SessionState again = TestWorkspace.await(session, state -> !state.hasInvalidPreferences());
    assertSame(before.content(), again.content());

    // A warning is told and changes nothing.
    files.preferences(text + "\n[unknown]\nkey = 1\n");
    session.refresh();
    SessionState warned =
        TestWorkspace.await(session, state -> !state.preferenceProblems().isEmpty());
    assertFalse(warned.hasInvalidPreferences());
    assertSame(before.content(), warned.content());

    // The file is taken away: the folder stays open, with the default settings.
    try {
      Files.delete(files.preferencesFile());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    session.refresh();
    SessionState without =
        TestWorkspace.await(session, state -> state.preferences().equals(Preferences.DEFAULTS));
    assertEquals(before.content().roots(), without.content().roots());
  }

  private static final PreferencePath FIRST_VIEW = PreferencePath.of("view").item(0);

  private static String view(String name) {
    return "\n[[view]]\nname = \"" + name + "\"\n\n[[view.block]]\nquery = \"done\"\n";
  }

  private static PreferencesDocument document(String text) {
    return PreferencesDocument.of(text.getBytes(StandardCharsets.UTF_8));
  }

  private Session openWithViewOne() {
    files.write("a.org", "* A\n");
    files.preferences(view("One"));
    Session session = files.session(Optional.of(files.root()));
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    return session;
  }

  /** The first view is another one by now: the change would be valid there, and wrong. */
  @Test
  void aChangeMadeForAnOlderDocumentIsNotWrittenInTheOneOfNow() {
    Session session = openWithViewOne();
    PreferencesDocument seen =
        HeadlessFx.call(() -> session.documentProperty().get().orElseThrow());

    String byHand = view("Zero") + view("One");
    files.preferences(byHand);
    session.refresh();
    TestWorkspace.await(session, state -> state.preferences().views().size() == 2);
    assertEquals(
        Optional.of(document(byHand)), HeadlessFx.call(() -> session.documentProperty().get()));

    List<EditOutcome> outcomes = Collections.synchronizedList(new ArrayList<>());
    session.edit(
        seen, List.of(new PreferencesChange.Set(FIRST_VIEW.key("name"), "First")), outcomes::add);
    HeadlessFx.waitUntil("answer", () -> !outcomes.isEmpty());

    assertEquals(byHand, files.read(files.preferencesFile()));
    assertEquals(List.of(new EditOutcome.Outdated(document(byHand))), outcomes);
  }

  @Test
  void aViewSavedForAnOlderDocumentIsAddedAtTheEndOfTheOneOfNow() {
    Session session = openWithViewOne();
    ViewPreferences saved =
        new ViewPreferences(
            "Two",
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "",
                    "done",
                    Optional.empty(),
                    ViewPreferences.NamedGroup.NONE,
                    List.of(),
                    List.of(),
                    Optional.empty())));

    String byHand = view("Zero") + view("One");
    List<EditOutcome> first = Collections.synchronizedList(new ArrayList<>());
    List<Optional<Phrase>> done = Collections.synchronizedList(new ArrayList<>());
    HeadlessFx.run(() -> {
      PreferencesDocument seen = session.documentProperty().get().orElseThrow();
      files.preferences(byHand);
      // Has the session read the file. The property cannot follow before the end of this action.
      session.edit(seen, List.of(new PreferencesChange.Remove(FIRST_VIEW)), first::add);
      session.saveView(saved, done::add);
      assertEquals(Optional.of(seen), session.documentProperty().get());
    });
    HeadlessFx.waitUntil("answer", () -> !done.isEmpty());

    assertEquals(byHand + view("Two"), files.read(files.preferencesFile()));
    assertEquals(List.of(Optional.empty()), done);
    assertEquals(List.of(new EditOutcome.Outdated(document(byHand))), first);
  }

  @Test
  void otherFoldersInThePreferencesAreOpened() {
    files.withDemo();
    files.write(files.home().resolve("other/o.org"), "* O\n".getBytes(StandardCharsets.UTF_8));
    files.timing =
        new ChangeDetector.Timing(Duration.ofMillis(50), Duration.ofMillis(1), Duration.ofHours(1));
    Session session = files.open();

    files.preferences("[workspace]\nroots = [\"~/other\"]\n");

    // Nobody asks for it.
    SessionState state =
        TestWorkspace.await(
            session, now -> now.content().roots().equals(List.of(files.home().resolve("other"))));
    assertEquals(1, state.content().entryCount());
  }

  /** The stylesheet, the repository and the calendar; the folders are in the tests around. */
  @Test
  void theOtherPathsOfThePreferencesAreBelowTheHomeAfterATildeAndASlash() throws IOException {
    AtomicReference<Path> repository = new AtomicReference<>();
    files.git =
        new GitSync(
            description -> {
              repository.set(description.directory().toPath());
              throw new IOException("no git in this test");
            },
            GitSync.Limits.DEFAULT);
    Files.createDirectories(files.home().resolve("name"));
    Session session = openWithPaths("~/name");

    assertEquals(Optional.of(files.home().resolve("name/own.css").toString()), stylesheet(session));
    assertInstanceOf(SyncRecord.Ran.class, synchronise(session));
    assertEquals(files.home().resolve("name").toRealPath(), repository.get().toRealPath());
    assertInstanceOf(CalendarOutcome.Exported.class, export(session));
    assertTrue(Files.exists(files.home().resolve("name/own.ics")));
  }

  @Test
  void aNameThatOnlyStartsWithATildeIsTakenAsItIsWritten() throws IOException {
    // What must not be used, although it is there.
    Path wrong = Files.createDirectories(files.home().resolve("name"));
    Files.createDirectories(files.home().resolve("ame"));
    Session session = openWithPaths("~name");

    // A stylesheet may be named from the folder of the preferences.
    Path expected = files.preferencesFile().resolveSibling("~name/own.css");
    assertEquals(Optional.of(expected.toString()), stylesheet(session));
    // The two others must be whole paths.
    assertEquals(new SyncRecord.NotStarted(SyncRecord.Reason.RELATIVE_PATH), synchronise(session));
    assertEquals(
        new CalendarOutcome.NotStarted(CalendarOutcome.Reason.INCOMPLETE_PATH), export(session));
    for (Path folder : List.of(wrong, files.home().resolve("ame"))) {
      assertEquals(0, folder.toFile().list().length);
    }
  }

  @Test
  void aFolderWhoseNameOnlyStartsWithATildeIsAnErrorOfThePreferences() {
    files.write(files.home().resolve("name/a.org"), "* A\n".getBytes(StandardCharsets.UTF_8));
    files.preferences("[workspace]\nroots = [\"~name\"]\n");
    SessionState state = start();
    assertInstanceOf(NoWorkspace.class, state.phase());
    assertTrue(state.hasInvalidPreferences());
  }

  @Test
  void theHomeItselfMayBeTheFolder() {
    files.write(files.home().resolve("a.org"), "* A\n".getBytes(StandardCharsets.UTF_8));
    files.preferences("[workspace]\nroots = [\"~\"]\n");
    assertEquals(List.of(files.home()), start().content().roots());
  }

  private Session openWithPaths(String folder) {
    files.write("a.org", "* TODO A\nSCHEDULED: <2026-12-02 Wed>\n");
    files.preferences(
        """
        [workspace]
        roots = ["ROOT"]
        [ui]
        user_stylesheet = "FOLDER/own.css"
        [git]
        enabled = true
        commit = "manual"
        sync = "manual"
        repository = "FOLDER"
        [ical]
        enabled = true
        output = "FOLDER/own.ics"
        """
            .replace("ROOT", TestWorkspace.escaped(files.root()))
            .replace("FOLDER", folder));
    return files.open();
  }

  @Test
  void aStylesheetBesideThePreferencesApplies() {
    files.write("a.org", "* A\n");
    files.write(
        files.preferencesFile().resolveSibling("looks/own.css"),
        ".root { -fx-base: red; }".getBytes(StandardCharsets.UTF_8));
    Session session = openWithStylesheet("looks/own.css");

    assertEquals(List.of(), problems(session));
    HeadlessFx.run(() -> {
      Scene scene = new Scene(new Pane());
      Theme.apply(scene, session.appearance(session.stateProperty().get().preferences()));
      assertEquals(
          files.preferencesFile().resolveSibling("looks/own.css").toUri().toString(),
          scene.getStylesheets().getLast());
    });
  }

  @ParameterizedTest
  @ValueSource(strings = {"none.css", "~/none.css", "/none/none.css", "a\\u0000b"})
  void aStylesheetThatIsNotThereIsSaidAndTheWindowIsShownWithoutIt(String name) {
    files.write("a.org", "* A\n");
    Session session = openWithStylesheet(name);

    assertEquals(
        List.of(
            "line 2, column 19: ui.user_stylesheet: there is no such file, nothing is read from it"),
        problems(session));
    assertEquals(
        problems(session),
        HeadlessFx.call(() ->
            session.documentProperty().get().orElseThrow().result().problems().stream()
                .map(Object::toString)
                .toList()));
    HeadlessFx.run(() -> {
      Scene scene = new Scene(new Pane());
      Theme.apply(scene, session.appearance(session.stateProperty().get().preferences()));
      scene.getRoot().applyCss();
    });

    // Once the preferences are written with another one, nothing is said any more.
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    session.refresh();
    TestWorkspace.await(session, state -> state.preferenceProblems().isEmpty());
  }

  @Test
  void aPaletteBesideThePreferencesApplies() {
    files.write("a.org", "* A\n");
    palette("moss.css", TestWorkspace.palette("green"));
    Session session = openWithPalette("moss");

    assertEquals(List.of(), problems(session));
    String green = shown(session);
    assertTrue(green.startsWith("data:"));

    // Nobody but the user touches the preferences.
    palette("moss.css", TestWorkspace.palette("blue"));
    session.refresh();
    HeadlessFx.waitUntil("other colours", () -> !shownNow(session).equals(green));
    String blue = shown(session);
    assertTrue(blue.startsWith("data:"));

    palette("moss.css", TestWorkspace.palette("blue").replaceFirst("-og-line: [^;]+;", ""));
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferenceProblems().isEmpty());
    assertEquals("", shown(session));
    assertEquals(
        List.of(
            "line 2, column 11: ui.palette: the file themes/moss.css gives no colour for -og-line"
                + " in the light appearance, the colours of the layout are used instead"),
        problems(session));

    palette("moss.css", TestWorkspace.palette("blue"));
    session.refresh();
    TestWorkspace.await(session, state -> state.preferenceProblems().isEmpty());
    assertEquals(blue, shown(session));
  }

  /** A file that cannot be used leaves what applied, with its palette. */
  @Test
  void aPaletteStaysWhileThePreferencesHaveErrors() {
    files.write("a.org", "* A\n");
    palette("moss.css", TestWorkspace.palette("green"));
    Session session = openWithPalette("moss");
    String green = shown(session);
    files.preferences("[ui]\npalette = 1\n");
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    assertEquals(green, shown(session));
  }

  @Test
  void aPaletteOfOrgamiIsStrongerThanAFileOfItsName() {
    files.write("a.org", "* A\n");
    palette("garnet.css", TestWorkspace.palette("green"));
    Session session = openWithPalette("garnet");
    assertEquals(List.of(), problems(session));
    assertEquals("garnet", shown(session));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          none         | there is no palette "none" and no file themes/none.css
          ../moss      | there is no palette "../moss" and no file themes/../moss.css
          a\\u0000b  | there is no palette "a\u0000b" and no file themes/a\u0000b.css
          folder       | the file themes/folder.css cannot be read
          empty        | the file themes/empty.css gives no colour for -og-window in the light appearance
          light        | the file themes/light.css gives no colour for -og-window in the dark appearance
          """)
  void aWrongPaletteIsSaidAndThatOfTheLayoutIsShown(String name, String problem)
      throws IOException {
    files.write("a.org", "* A\n");
    palette("../moss.css", TestWorkspace.palette("green"));
    palette("empty.css", "");
    palette("light.css", TestWorkspace.palette("green").split("@media")[0]);
    Files.createDirectories(files.data().resolve("themes/folder.css"));
    Session session = openWithPalette(name);

    assertEquals(
        List.of(
            "line 2, column 11: ui.palette: "
                + problem
                + ", the colours of the layout are used instead"),
        problems(session));
    assertEquals("", shown(session));
  }

  private void palette(String name, String css) {
    files.write(
        files.data().resolve("themes").resolve(name).normalize(),
        css.getBytes(StandardCharsets.UTF_8));
  }

  private static String shown(Session session) {
    return HeadlessFx.call(() -> shownNow(session));
  }

  private static String shownNow(Session session) {
    return session.appearance(session.stateProperty().get().preferences()).palette();
  }

  private Session openWithPalette(String name) {
    files.preferences(
        "[ui]\npalette = \""
            + name
            + "\"\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
    return files.open();
  }

  private Session openWithStylesheet(String name) {
    files.preferences(
        "[ui]\nuser_stylesheet = \""
            + name
            + "\"\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
    return files.open();
  }

  /** The logical families are on every system. */
  @Test
  void aFontThatIsNotThereIsSaid() {
    files.preferences(
        """
        [ui.fonts]
        interface = "No such font"
        monospace = "monospaced"
        editor = "Neither this one"
        [workspace]
        roots = [%s]
        """
            .formatted(TestWorkspace.quoted(files.root())));
    Session session = files.open();
    assertEquals(
        List.of(
            "line 2, column 13: ui.fonts.interface: orgami cannot use the font \"No such font\" here,"
                + " the built-in one is used instead",
            "line 4, column 10: ui.fonts.editor: orgami cannot use the font \"Neither this one\""
                + " here, the built-in one is used instead"),
        problems(session));
  }

  private static List<String> problems(Session session) {
    return HeadlessFx.call(() ->
        session.stateProperty().get().preferenceProblems().stream().map(Object::toString).toList());
  }

  private static Optional<String> stylesheet(Session session) {
    return HeadlessFx.call(
        () -> session.appearance(session.stateProperty().get().preferences()).userStylesheet());
  }

  private static SyncRecord.End synchronise(Session session) {
    session.synchronise();
    HeadlessFx.waitUntil("sync", () -> !session.syncProperty().get().records().isEmpty());
    return HeadlessFx.call(() -> session.syncProperty().get().records().getFirst().end());
  }

  private static CalendarOutcome export(Session session) {
    AtomicReference<CalendarOutcome> outcome = new AtomicReference<>();
    session.exportCalendar(outcome::set);
    HeadlessFx.waitUntil("calendar", () -> outcome.get() != null);
    return outcome.get();
  }

  /** What the session writes itself is no change of another program. */
  @Test
  void theFolderThatIsWrittenIsNotReadAsAChange() {
    files.write("a.org", "* A\n");
    Session session = files.session(Optional.empty());
    session.start();
    session.open(List.of(files.root()));
    SessionState opened = TestWorkspace.await(session, now -> now.phase() instanceof Ready);
    session.refresh();
    session.refresh();
    // Those two may still read when this is written, and find all of it, none or only its name.
    Path added = files.write("b.org", "* B\n");
    SessionState next = files.refresh(session, added);
    assertTrue(next.firstLaunch());
    assertEquals(opened.content().entryCount() + 1, next.content().entryCount());
  }

  /** The engine's default folder is the user's: it is opened only if a file names it. */
  @Test
  void withoutPreferencesNoFolderIsOpened() {
    files.write(files.home().resolve("org/a.org"), "* A\n".getBytes(StandardCharsets.UTF_8));

    SessionState state = start();
    assertInstanceOf(NoWorkspace.class, state.phase());
    assertEquals(Preferences.DEFAULTS, state.preferences());
    assertFalse(Files.exists(files.data()));

    files.preferences("[tags]\ninherit = false\n");
    state = start();
    assertInstanceOf(NoWorkspace.class, state.phase());
    assertFalse(state.preferences().tags().inherit());

    files.preferences("[workspace]\nroots = [\"~/org\"]\n");
    assertEquals(1, start().content().files().size());
  }

  @Test
  void invalidPreferencesAreReportedAndNeverWritten() {
    files.write("a.org", "* A\n");
    String text = "[workspace]\nroots = 3 # mine\n";
    files.preferences(text);
    Session session = files.session(Optional.empty());
    session.start();
    SessionState state = TestWorkspace.await(session, now -> now.phase() instanceof NoWorkspace);
    assertTrue(state.hasInvalidPreferences());
    assertEquals(2, state.preferenceProblems().getFirst().line());

    session.open(List.of(files.root()));
    state = TestWorkspace.await(session, now -> now.phase() instanceof Ready);

    assertEquals(1, state.content().entryCount());
    assertEquals(SessionProblem.Kind.NOT_SAVED, state.problems().getFirst().kind());
    assertTrue(state.hasInvalidPreferences());
    assertEquals(text, files.read(files.preferencesFile()));

    // Still unusable: the chosen folder stays. Then without error, but without a folder either.
    session.retry();
    TestWorkspace.await(session, now -> now.phase() instanceof Ready && now.problems().isEmpty());
    files.preferences("[tags]\ninherit = false\n");
    session.retry();
    state =
        TestWorkspace.await(
            session, now -> now.phase() instanceof Ready && !now.hasInvalidPreferences());
    assertEquals(List.of(files.root()), state.content().roots());
  }

  @Test
  void theChosenFolderIsWrittenAndTheRestOfTheFileKept() {
    files.write("a.org", "* A\n");
    files.preferences("# mine\nfuture = 1\n\n[tags]\ninherit = false # so\n");
    Session session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(session, now -> now.phase() instanceof NoWorkspace);

    session.open(List.of(files.root()));
    SessionState state = TestWorkspace.await(session, now -> now.phase() instanceof Ready);

    assertTrue(state.firstLaunch());
    assertEquals(List.of(), state.problems());
    String text = files.read(files.preferencesFile());
    assertTrue(text.startsWith("# mine\nfuture = 1\n\n[tags]\ninherit = false # so\n"), text);

    state = start();
    assertEquals(List.of(files.root()), state.content().roots());
    assertFalse(state.firstLaunch());
    assertFalse(state.preferences().tags().inherit());
  }

  @Test
  void aFolderChosenWithoutPreferencesMakesTheFile() {
    files.write("a.org", "* A\n");
    Session session = files.session(Optional.empty());
    session.start();
    session.open(List.of(files.root()));
    TestWorkspace.await(session, now -> now.phase() instanceof Ready);

    assertEquals(1, start().content().files().size());
  }

  @Test
  void theFolderOfTheCommandLineLeavesThePreferencesAlone() throws IOException {
    files.write("a.org", "* A\n");
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(directory.resolve("nowhere")) + "]\n");
    byte[] before = Files.readAllBytes(files.preferencesFile());
    Session session = files.session(Optional.of(files.root()));
    session.start();
    TestWorkspace.await(session, now -> now.phase() instanceof Ready);
    Path other = files.write(directory.resolve("other/b.org"), new byte[0]).getParent();

    session.open(List.of(other));
    SessionState state =
        TestWorkspace.await(
            session,
            now -> now.phase() instanceof Ready && now.content().roots().equals(List.of(other)));

    assertEquals(List.of(), state.problems());
    assertArrayEquals(before, Files.readAllBytes(files.preferencesFile()));
  }

  /** A defect may not leave the user with a window that loads for ever, or with none. */
  @Test
  void aFailureBeforeTheFilesAreReadIsAStateToo() {
    files.withDemo();
    Executor pool = files.loader;
    AtomicBoolean broken = new AtomicBoolean(true);
    files.loader =
        work -> {
          if (broken.get()) {
            throw new IllegalStateException("expected by the test");
          }
          pool.execute(work);
        };
    Session session = files.session(Optional.empty());
    session.start();
    SessionState state = TestWorkspace.await(session, now -> now.phase() instanceof NoWorkspace);

    assertEquals(
        List.of(new SessionProblem(SessionProblem.Kind.DEFECT, "IllegalStateException")),
        state.problems());

    broken.set(false);
    session.retry();
    state = TestWorkspace.await(session, now -> now.phase() instanceof Ready);
    assertEquals(List.of(), state.problems());
  }

  // --- Folders and files -----------------------------------------------------

  @Test
  void aMissingAndAnUnreadableFolderAreExplained() throws IOException {
    Path closed = files.write("closed/a.org", "* A\n").getParent();
    Path missing = directory.resolve("missing");
    files.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + ", "
            + TestWorkspace.quoted(missing)
            + "]\n");
    try (Closeable _ = Systems.closed(closed)) {
      SessionState state = start();

      assertInstanceOf(Ready.class, state.phase());
      assertEquals(
          Set.of(ScanProblem.Kind.UNREADABLE, ScanProblem.Kind.MISSING_ROOT),
          Set.copyOf(state.content().problems().stream().map(ScanProblem::kind).toList()));
    }
  }

  @Test
  void filesThatCannotBeWrittenSayWhy() {
    files.write("latin.org", "* A\n");
    files.write(files.root().resolve("latin.org"), new byte[] {'*', ' ', (byte) 0xe9, '\n'});
    files.write("large.org", "* Large\n" + "text\n".repeat(400));
    files.write("old.org_archive", "* Old\n");
    files.preferences(
        "[workspace]\nmax_file_size_kb = 1\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");

    WorkspaceContent content = start().content();

    assertInstanceOf(ReadOnlyReason.NotUtf8.class, reason(content, "latin.org"));
    assertInstanceOf(ReadOnlyReason.TooLarge.class, reason(content, "large.org"));
    assertInstanceOf(ReadOnlyReason.Archive.class, reason(content, "old.org_archive"));
    assertTrue(content.hasReadOnlyFiles());
    assertEquals(2, content.index().files().size());
    assertEquals(
        List.of(files.root().resolve("large.org")),
        content.listedFiles().stream().map(file -> file.file().path()).toList());
  }

  private ReadOnlyReason reason(WorkspaceContent content, String name) {
    return content.files().get(files.root().resolve(name)).readOnlyReasons().getFirst();
  }

  /** The order of the folders in the preferences decides, before that of the paths. */
  @Test
  void onlyTheFilesOfAgendaAreasAndOfNoAreaAreListedInTheOrderOfTheFolders() {
    files.write("z/agenda/one.org", "* A\n");
    files.write("z/notes/two.org", "* B\n");
    files.write("a/loose.org", "* C\n");
    files.preferences(
        """
        [workspace]
        roots = ["%1$s/z", "%1$s/a"]
        [[workspace.area]]
        name = "Agenda"
        paths = ["agenda/**"]
        [[workspace.area]]
        name = "Notes"
        paths = ["notes/**"]
        agenda = false
        """
            .formatted(TestWorkspace.escaped(files.root())));

    WorkspaceContent content = start().content();

    assertEquals(3, content.index().files().size());
    assertEquals(
        List.of("one.org", "loose.org"),
        content.listedFiles().stream()
            .map(file -> file.file().path().getFileName().toString())
            .toList());
  }

  // --- Threads ---------------------------------------------------------------

  @Test
  void everyStateIsPublishedOnTheJavaFxThreadAndNoFileIsReadThere() {
    files.withDemo();
    List<Boolean> loadedOnFx = Collections.synchronizedList(new ArrayList<>());
    Executor pool = files.loader;
    files.loader =
        work ->
            pool.execute(() -> {
              loadedOnFx.add(Platform.isFxApplicationThread());
              work.run();
            });
    Session session = files.session(Optional.empty());
    List<Boolean> publishedOnFx = Collections.synchronizedList(new ArrayList<>());
    HeadlessFx.run(() ->
        session
            .stateProperty()
            .addListener((_, _, _) -> publishedOnFx.add(Platform.isFxApplicationThread())));

    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);

    assertTrue(publishedOnFx.size() >= 2, "" + publishedOnFx);
    assertFalse(publishedOnFx.contains(false), "a state was published on another thread");
    assertTrue(loadedOnFx.size() >= 2);
    assertFalse(loadedOnFx.contains(true), "a file was read on the JavaFX thread");
  }

  @Test
  void theWindowStaysResponsiveWhileTheFilesAreRead() {
    files.withDemo();
    CountDownLatch gate = new CountDownLatch(1);
    CountDownLatch blocked = new CountDownLatch(1);
    Executor pool = files.loader;
    files.loader =
        work ->
            pool.execute(() -> {
              blocked.countDown();
              try {
                gate.await();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              work.run();
            });
    Session session = files.session(Optional.empty());
    Scene scene = Snapshots.show(HeadlessFx.call(Pane::new), 200, 100);

    session.start();
    try {
      TestWorkspace.await(
          session, state -> state.phase() instanceof Loading && blocked.getCount() == 0);
      for (int i = 0; i < 3; i++) {
        HeadlessFx.awaitLayout(scene);
      }
      assertInstanceOf(Loading.class, HeadlessFx.call(() -> session.stateProperty().get().phase()));
    } finally {
      gate.countDown();
    }
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
  }

  @Test
  void theProgressIsPublished() {
    for (int i = 0; i < 20; i++) {
      files.write("f" + i + ".org", "* A\n");
    }
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    Session session = files.session(Optional.empty());
    List<Loading> progress = new ArrayList<>();
    HeadlessFx.run(() ->
        session
            .stateProperty()
            .addListener((_, _, state) -> {
              if (state.phase() instanceof Loading loading) {
                progress.add(loading);
              }
            }));

    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);

    assertEquals(new Loading(0, 0), progress.getFirst());
    assertTrue(progress.stream().anyMatch(loading -> loading.total() == 20), "" + progress);
    assertEquals(
        progress.stream().map(Loading::read).sorted().toList(),
        progress.stream().map(Loading::read).toList());
  }

  // --- Changes ---------------------------------------------------------------

  @Test
  void aChangeOfOneFileReadsThatFileOnly() throws IOException {
    files.withDemo();
    Path other = files.write("agenda/other.org", "* TODO A\n");
    Session session = files.open();
    WorkspaceContent before = HeadlessFx.call(() -> session.stateProperty().get()).content();
    assertEquals(2, before.reread().size());

    files.write(other, "* TODO A\n* TODO B\n".getBytes(StandardCharsets.UTF_8));
    WorkspaceContent after = files.refresh(session, other).content();

    assertEquals(Set.of(other), after.reread());
    assertEquals(before.entryCount() + 1, after.entryCount());
    assertSame(
        before.index().file(files.demo()).orElseThrow(),
        after.index().file(files.demo()).orElseThrow());
    assertNotSame(
        before.index().file(other).orElseThrow(), after.index().file(other).orElseThrow());

    Files.delete(other);
    after = files.refresh(session, other).content();
    assertEquals(Set.of(), after.reread());
    assertEquals(Set.of(files.demo()), after.files().keySet());
  }

  @Test
  void aChangeIsFoundWithoutBeingAskedFor() {
    files.withDemo();
    files.timing =
        new ChangeDetector.Timing(
            Duration.ofMillis(100), Duration.ofMillis(10), Duration.ofSeconds(1));
    Session session = files.open();

    Path added = files.write("agenda/added.org", "* A\n");

    TestWorkspace.await(session, state -> state.content().files().containsKey(added));
  }

  @Test
  void howOftenIsLookedFollowsThePreferences() {
    files.withDemo();
    Session session = files.open();
    String roots = "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n";

    files.preferences(roots + "poll_seconds = 7\nverify_minutes = 9\n");
    session.refresh();
    TestWorkspace.await(session, now -> now.preferences().workspace().pollSeconds() == 7);

    HeadlessFx.waitUntil(
        "timing",
        () ->
            files.asked.stream()
                .anyMatch(one -> one.pollSeconds() == 7 && one.verifyMinutes() == 9));
  }

  @Test
  void anotherDayIsAnotherState() {
    files.withDemo();
    Session session = files.open();
    WorkspaceContent content = HeadlessFx.call(() -> session.stateProperty().get()).content();

    files.today = files.today.plusDays(1);
    session.refresh();
    SessionState state = TestWorkspace.await(session, now -> now.today().equals(files.today));

    assertEquals(files.today, state.today());
    assertSame(content, state.content());
  }

  @Test
  void whatADescriptionSaysIsNoContent() {
    files.withDemo();
    Session session = files.open();
    SessionState state = HeadlessFx.call(() -> session.stateProperty().get());

    assertEquals(
        "SessionState[Ready[], WorkspaceContent[files=1, entries="
            + state.content().entryCount()
            + "], today=2026-12-02]",
        state.toString());
  }
}
