package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettingsRequests;
import orgami.app.testing.TestWorkspace;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.settings.file.Arrangement;
import orgami.engine.settings.file.ImportOutcome.Step;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsFile;
import orgami.engine.settings.file.SettingsFolder;
import orgami.engine.settings.file.SettingsPart;
import orgami.engine.settings.file.SettingsReader;
import orgami.store.ExportFile;

/** The settings exported, imported and restored by a session without a window. */
@ExtendWith(HeadlessFx.class)
class SettingsSessionTest {
  private static final String SHEET =
      "/* mine, no line end */ .entry-title { -fx-underline: true; }";
  private static final String BY_HAND = "\n# by hand\n";

  @TempDir private Path directory;

  /** The computer that exports, and the one that imports. */
  private TestWorkspace one;

  private TestWorkspace two;
  private Path file;

  @BeforeEach
  void twoComputers() throws IOException {
    one = new TestWorkspace(directory.resolve("one"));
    two = new TestWorkspace(directory.resolve("two"));
    file = Files.createDirectories(directory.resolve("stick")).resolve("orgami-settings.toml");
  }

  @AfterEach
  void close() {
    one.close();
    two.close();
  }

  private static void put(TestWorkspace files, String name, String text) {
    files.write(files.data().resolve(name), text.getBytes(StandardCharsets.UTF_8));
  }

  /** The sample configuration, with something in each of the parts. */
  private void configureOne() {
    one.withDemo();
    one.edit(
        one.preferencesFile(),
        "user_stylesheet = \"\"",
        "user_stylesheet = \"own.css\"\npalette = \"moss\"");
    put(one, "themes/moss.css", TestWorkspace.palette("green"));
    put(one, "own.css", SHEET);
    put(
        one,
        "places.toml",
        "[sidebar]\npinned = ["
            + TestWorkspace.quoted("editor " + one.home().resolve("notes/a.org"))
            + "]\n");
    put(one, "state.toml", "[window]\nx = 3.0\nwidth = 900.0\n\n[sidebar]\nshown = false\n");
  }

  private static SettingsRequests requests(Session session) {
    return new SettingsRequests(session, Optional.empty());
  }

  private static Session started(TestWorkspace files) {
    Session session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(
        session, state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
    return session;
  }

  private static SettingsFile held(TestWorkspace files) {
    SettingsFile.Head head =
        SettingsFile.Head.of("dev", files.clock.instant(), SettingsFile.Platform.LINUX);
    return assertInstanceOf(
            SettingsFolder.Found.class,
            new SettingsFolder(files.data(), files.home()).collect(head))
        .file();
  }

  private static void assertSameParts(SettingsFile expected, SettingsFile found) {
    assertEquals(expected.preferences(), found.preferences());
    assertEquals(expected.palettes(), found.palettes());
    assertEquals(expected.stylesheet(), found.stylesheet());
    assertEquals(expected.pinned(), found.pinned());
    assertEquals(expected.arrangement(), found.arrangement());
  }

  private void exportOne() {
    configureOne();
    assertInstanceOf(SettingsOutcome.Exported.class, requests(started(one)).export(file, false));
  }

  /** The folder of the files of the first computer is at another place on the second. */
  private Map<String, String> moved() {
    return Map.of(one.root().toString(), two.root().toString());
  }

  /** What writes Org files makes its own folders in the meantime. */
  private static Map<String, String> settings(TestWorkspace files) {
    Map<String, String> found = new TreeMap<>();
    files
        .disk()
        .forEach((path, state) -> {
          if (path.toString().matches(".*\\.(toml|css|org)|.*[/\\\\](themes|imports)")) {
            found.put(path.toString(), state);
          }
        });
    return found;
  }

  // --- Export -----------------------------------------------------------------

  @Test
  void anExportReadsBackAsWhatTheDirectoryHolds() throws IOException {
    configureOne();
    Session session = one.open();

    assertEquals(
        new SettingsOutcome.Exported(
            Map.of(
                SettingsPart.PREFERENCES, 1,
                SettingsPart.PALETTES, 1,
                SettingsPart.STYLESHEET, 1,
                SettingsPart.PINNED, 1,
                SettingsPart.ARRANGEMENT, 2),
            0,
            Optional.empty()),
        requests(session).export(file, false));

    SettingsReader.Read read =
        assertInstanceOf(
            SettingsReader.Read.class,
            SettingsReader.read(Files.readAllBytes(file), Arrangement.PATHS));
    assertEquals(0, read.unknown());
    assertSameParts(held(one), read.file());
    assertEquals(Optional.of(one.read(one.preferencesFile())), read.file().preferences());
    assertEquals(Optional.of("dev"), read.file().head().orgami());
    assertEquals(Optional.of(one.clock.instant()), read.file().head().exported());
    assertTrue(read.file().head().system().isPresent());
  }

  @Test
  void anExportNeedsNoFolderAndADryRunDoesNotStopIt() {
    assertEquals(
        new SettingsOutcome.Exported(Map.of(), 0, Optional.empty()),
        requests(started(two)).export(file, false));

    configureOne();
    one.edit(one.preferencesFile(), "dry_run = false", "dry_run = true");
    assertInstanceOf(SettingsOutcome.Exported.class, requests(started(one)).export(file, true));
  }

  @Test
  void whereNoExportMayGoNothingIsWritten() {
    configureOne();
    one.edit(one.preferencesFile(), "[\"**/*.org\"]", "[\"**/*.org\", \"**/*.toml\"]");
    SettingsRequests requests = requests(one.open());
    Map<String, String> before = settings(one);

    assertEquals(
        new SettingsOutcome.NotExported(ExportFile.Reason.ORG_NAME),
        requests.export(directory.resolve("settings.org"), false));
    assertEquals(
        new SettingsOutcome.NotExported(ExportFile.Reason.ORG_NAME),
        requests.export(one.demo(), true));
    assertEquals(
        new SettingsOutcome.NotExported(ExportFile.Reason.WORKSPACE_FILE),
        requests.export(one.root().resolve("settings.toml"), false));
    assertEquals(
        new SettingsOutcome.NotStarted(ReportOutcome.Reason.OWN_FOLDER),
        requests.export(one.preferencesFile(), true));
    assertEquals(
        new SettingsOutcome.NotExported(ExportFile.Reason.DIRECTORY_NOT_FOUND),
        requests.export(directory.resolve("nowhere/settings.toml"), false));
    assertEquals(before, settings(one));

    assertInstanceOf(SettingsOutcome.Exported.class, requests.export(file, false));
    assertEquals(
        new SettingsOutcome.NotExported(ExportFile.Reason.CHANGED_MEANWHILE),
        requests.export(file, false));
    assertInstanceOf(SettingsOutcome.Exported.class, requests.export(file, true));
  }

  // --- Look --------------------------------------------------------------------

  private static void assertRefused(Phrase why, SettingsLook look) {
    assertEquals(new SettingsLook.Refused(why, List.of()), look);
  }

  @Test
  void whatIsNoSettingsFileIsRefusedInItsOwnWords() throws IOException {
    configureOne();
    SettingsRequests requests = requests(started(one));
    Map<String, String> before = settings(one);

    assertRefused(Phrase.of(Kind.SETTINGS_FILE_MISSING), requests.look(file));
    assertRefused(Phrase.of(Kind.SETTINGS_NOT_A_FILE), requests.look(file.getParent()));
    assertRefused(Phrase.of(Kind.SETTINGS_ARE_PREFERENCES), requests.look(one.preferencesFile()));
    Files.writeString(file, "[orgami_settings]\nformat = 2\n");
    assertEquals(
        "line 2, column 1: the settings file was made by a newer orgami",
        assertInstanceOf(SettingsLook.Refused.class, requests.look(file))
            .why()
            .english()
            .replaceFirst("column [0-9]+", "column 1"));
    try (RandomAccessFile large = new RandomAccessFile(file.toFile(), "rw")) {
      large.setLength(SettingsReader.LARGEST + 1L);
    }
    assertRefused(Phrase.of(Kind.SETTINGS_TOO_LARGE, 8), requests.look(file));
    assertEquals(before, settings(one));
  }

  // --- Import -------------------------------------------------------------------

  @Test
  void anImportIntoAnEmptySessionAppliesWithoutARestart() {
    exportOne();
    two.write("agenda/demo.org", TestWorkspace.resource("/demo/demo.org"));
    Session session = started(two);
    assertInstanceOf(
        NoWorkspace.class, HeadlessFx.call(() -> session.stateProperty().get()).phase());
    SettingsRequests requests = requests(session);

    ImportPlan plan = requests.plan(file, SettingsPart.ALL, moved());
    assertEquals(List.of(), plan.missingRoots());
    SettingsOutcome.Imported imported =
        assertInstanceOf(SettingsOutcome.Imported.class, requests.carryOut(plan));
    assertEquals(
        List.of(
            Step.FORMER,
            Step.PALETTES,
            Step.STYLESHEET,
            Step.PREFERENCES,
            Step.PINNED,
            Step.ARRANGEMENT),
        imported.outcome().written().stream().map(step -> step.step()).toList());
    assertEquals(plan.atNextStart(), imported.atNextStart());
    assertTrue(imported.atNextStart().contains(ImportPlan.AtNextStart.PINNED));
    assertEquals(
        two.read(two.preferencesFile()),
        HeadlessFx.call(() -> session.documentProperty().get().orElseThrow()).text(),
        "the document is that of the import when its end is told");

    SessionState state =
        TestWorkspace.await(
            session,
            now ->
                now.phase() instanceof Ready && now.content().roots().equals(List.of(two.root())));
    assertTrue(state.content().entryCount() > 1);
    Session first = started(one);
    SessionState of = HeadlessFx.call(() -> first.stateProperty().get());
    assertEquals(of.preferences().todo(), state.preferences().todo());
    assertEquals(of.content().entryCount(), state.content().entryCount());
    assertTrue(
        HeadlessFx.call(() -> session.appearance(state.preferences()).palette())
            .startsWith("data:"));
    assertEquals(
        Optional.of(two.data().resolve("own.css").toString()),
        HeadlessFx.call(() -> session.appearance(state.preferences()).userStylesheet()));
    assertEquals(
        one.read(one.preferencesFile())
            .replace(TestWorkspace.escaped(one.root()), TestWorkspace.escaped(two.root())),
        two.read(two.preferencesFile()));
    SettingsFile held = held(two);
    assertEquals(held(one).arrangement(), held.arrangement());
    assertEquals(held(one).pinned(), held.pinned(), "under the other home");
  }

  @Test
  void aRestoreBringsTheFormerSettingsBackAndCanBeTakenBack() {
    exportOne();
    two.write("b.org", "* TODO B\n");
    two.preferences(
        "# two\n[workspace]\nroots = ["
            + TestWorkspace.quoted(two.root())
            + "]\n[ui]\nuser_stylesheet = \"own.css\"\nlater = 1");
    put(two, "themes/moss.css", "/* of two */\n");
    put(two, "own.css", "/* of two */\r\n");
    put(two, "places.toml", "[sidebar]\npinned = []\n");
    put(two, "state.toml", "[window]\nheight = 700.0\n");
    String preferences = two.read(two.preferencesFile());
    SettingsFile before = held(two);
    two.clock = Clock.fixed(Instant.parse("2027-01-01T10:15:00Z"), two.clock.getZone());
    Session session = started(two);
    SettingsRequests requests = requests(session);
    assertEquals(Optional.empty(), SettingsRequests.ask(session::formerSettings));
    assertEquals(
        new SettingsOutcome.Refused(Phrase.of(Kind.SETTINGS_NO_FORMER), List.of()),
        requests.restore());

    assertInstanceOf(
        SettingsOutcome.Imported.class,
        requests.carryOut(requests.plan(file, SettingsPart.ALL, moved())));
    SettingsFile imported = held(two);
    assertEquals(Optional.of(two.clock.instant()), SettingsRequests.ask(session::formerSettings));

    assertInstanceOf(SettingsOutcome.Imported.class, requests.restore());
    assertEquals(preferences, two.read(two.preferencesFile()));
    assertEquals("/* of two */\r\n", two.read(two.data().resolve("own.css")));
    assertSameParts(before, held(two));
    TestWorkspace.await(session, state -> state.preferences().ui().palette().isEmpty());

    assertInstanceOf(SettingsOutcome.Imported.class, requests.restore());
    assertSameParts(imported, held(two));
  }

  @Test
  void aPaletteThatAnImportBroughtStays() {
    exportOne();
    SettingsRequests requests = requests(started(two));
    requests.carryOut(
        requests.plan(file, Set.of(SettingsPart.PALETTES, SettingsPart.PREFERENCES), moved()));
    assertInstanceOf(SettingsOutcome.Imported.class, requests.restore());
    assertTrue(Files.exists(two.data().resolve("themes/moss.css")));
    assertEquals("", two.read(two.preferencesFile()));
  }

  /** Without the preferences, nothing but the colours tells that they are others. */
  @Test
  void palettesAloneApplyAtOnce() {
    exportOne();
    two.write("b.org", "* B\n");
    two.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(two.root())
            + "]\n[ui]\npalette = \"moss\"\n");
    Session session = started(two);
    assertEquals("", palette(session));
    SettingsRequests requests = requests(session);
    assertInstanceOf(
        SettingsOutcome.Imported.class,
        requests.carryOut(requests.plan(file, Set.of(SettingsPart.PALETTES), Map.of())));
    HeadlessFx.waitUntil("colours", () -> paletteNow(session).startsWith("data:"));
  }

  private static String palette(Session session) {
    return HeadlessFx.call(() -> paletteNow(session));
  }

  private static String paletteNow(Session session) {
    return session.appearance(session.stateProperty().get().preferences()).palette();
  }

  @Test
  void whilePreferencesHaveErrorsNothingIsExportedImportedOrRestored() {
    exportOne();
    two.write("b.org", "* B\n");
    String valid = "[workspace]\nroots = [" + TestWorkspace.quoted(two.root()) + "]\n";
    two.preferences(valid);
    SettingsRequests requests = requests(started(two));
    ImportPlan plan = requests.plan(file, SettingsPart.ALL, moved());
    assertInstanceOf(SettingsOutcome.Imported.class, requests.carryOut(plan));
    two.preferences(valid);
    plan = requests.plan(file, SettingsPart.ALL, moved());

    two.preferences("[workspace]\nroots = 5\n");
    Map<String, String> before = settings(two);
    Path other = directory.resolve("other.toml");
    for (SettingsOutcome outcome :
        List.of(requests.carryOut(plan), requests.restore(), requests.export(other, false))) {
      SettingsOutcome.Refused refused = assertInstanceOf(SettingsOutcome.Refused.class, outcome);
      assertEquals(Phrase.of(Kind.SETTINGS_HERE_HAVE_ERRORS), refused.why());
      assertEquals(List.of(2), refused.problems().stream().map(problem -> problem.line()).toList());
    }
    SettingsLook.Refused look = assertInstanceOf(SettingsLook.Refused.class, requests.look(file));
    assertEquals(1, look.problems().size());
    assertEquals(before, settings(two));
    assertFalse(Files.exists(other));
  }

  @Test
  void aChangeByHandSinceTheLookStopsTheImportBeforeAnythingIsWritten() {
    exportOne();
    two.write("b.org", "* B\n");
    two.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(two.root()) + "]\n");
    Session session = started(two);
    SettingsRequests requests = requests(session);
    ImportPlan plan = requests.plan(file, SettingsPart.ALL, moved());
    String byHand = two.read(two.preferencesFile()) + BY_HAND + "[ui]\nfont_scale = 1.1\n";
    two.preferences(byHand);
    Map<String, String> before = settings(two);

    assertEquals(
        new SettingsOutcome.Refused(Phrase.of(Kind.SETTINGS_CHANGED), List.of()),
        requests.carryOut(plan));
    assertEquals(before, settings(two));
    // As a change that is refused: what the user wrote applies.
    TestWorkspace.await(session, state -> state.preferences().ui().fontScale() == 1.1);
  }

  /** The session has not looked at the file again, but the plan was made for it. */
  @Test
  void aChangeByHandJustBeforeTheLookIsReplaced() {
    exportOne();
    two.write("b.org", "* B\n");
    two.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(two.root()) + "]\n");
    SettingsRequests requests = requests(started(two));
    two.preferences(two.read(two.preferencesFile()) + BY_HAND);
    assertInstanceOf(
        SettingsOutcome.Imported.class,
        requests.carryOut(requests.plan(file, SettingsPart.ALL, moved())));
    assertFalse(two.read(two.preferencesFile()).contains(BY_HAND));
  }

  /** What fails half way is told with what was written before. */
  @Test
  void anImportThatStopsSaysWhatItHasWritten() throws IOException {
    exportOne();
    Session session = started(two);
    Keeper broken =
        new Keeper() {
          @Override
          public void pinned(List<String> places) throws IOException {
            throw new IOException("zqx");
          }

          @Override
          public void arrangement(Map<PreferencePath, Object> values) {
            throw new AssertionError("after a stop");
          }

          @Override
          public void writeWhatWaits() {}
        };
    SettingsRequests requests = new SettingsRequests(session, Optional.of(broken));
    SettingsOutcome.Failed failed =
        assertInstanceOf(
            SettingsOutcome.Failed.class,
            requests.carryOut(requests.plan(file, SettingsPart.ALL, moved())));
    assertEquals(Phrase.of(Kind.SETTINGS_NOT_WRITTEN), failed.why());
    assertEquals(Step.PINNED, failed.soFar().stop().orElseThrow().at());
    // What is written applies.
    TestWorkspace.await(session, state -> !state.preferences().views().isEmpty());
  }

  @Test
  void theFolderOfTheCommandLineStaysOpen() {
    exportOne();
    two.write("b.org", "* B\n");
    Session session = two.session(Optional.of(two.root()));
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    SettingsRequests requests = requests(session);
    assertInstanceOf(
        SettingsOutcome.Imported.class,
        requests.carryOut(requests.plan(file, SettingsPart.ALL, Map.of())));
    SessionState state =
        TestWorkspace.await(
            session, now -> now.phase() instanceof Ready && !now.preferences().views().isEmpty());
    assertEquals(List.of(two.root()), state.content().roots());
    assertEquals(one.read(one.preferencesFile()), two.read(two.preferencesFile()));
  }

  @Test
  void aClosedSessionSaysSo() {
    exportOne();
    Session session = started(two);
    SettingsRequests requests = requests(session);
    ImportPlan plan = requests.plan(file, SettingsPart.ALL, moved());
    two.close();
    SettingsOutcome closed = new SettingsOutcome.NotStarted(ReportOutcome.Reason.CLOSED);
    assertEquals(closed, requests.export(file, true));
    assertEquals(closed, requests.carryOut(plan));
    assertEquals(closed, requests.restore());
    assertRefused(Phrase.of(Kind.SESSION_CLOSED), requests.look(file));
    assertEquals(Optional.empty(), SettingsRequests.ask(session::formerSettings));
  }

  // --- The log ------------------------------------------------------------------

  @Test
  void theLogAndTheOutcomesHoldNoTextOfTheSettings() throws IOException {
    TestWorkspace marked = new TestWorkspace(directory.resolve("zqxcomputer"));
    Path settings = file.resolveSibling("zqxsettings.toml");
    StringBuilder told = new StringBuilder();
    try (EventfulSession eventful = new EventfulSession(marked).withMarkedWorkspace()) {
      put(marked, "themes/zqxpalette.css", "/* zqx */");
      put(marked, "places.toml", "[sidebar]\npinned = [\"editor /zqx/a.org\"]\n");
      put(marked, "state.toml", "[journal]\nlevel = \"zqx\"\n");
      SettingsRequests requests = requests(started(marked));
      told.append(requests.export(settings, false));
      told.append(requests.export(marked.root().resolve("zqxfile.org"), false));
      told.append(requests.look(settings.resolveSibling("zqxnone.toml")));
      told.append(requests.look(settings));
      ImportPlan plan = requests.plan(settings, SettingsPart.ALL, Map.of());
      told.append(plan).append(requests.carryOut(plan)).append(requests.restore());
      marked.preferences("zqx = [1]\n[ui]\nfont_scale = \"zqx\"\n");
      told.append(requests.carryOut(plan)).append(requests.look(settings));
      Files.writeString(settings, "zqx = [");
      told.append(requests.look(settings));
      marked.close();
      String log = eventful.logged();
      for (String expected :
          List.of(
              "The settings were exported: 4 parts",
              "Settings were imported: ",
              "A settings file is refused: NOT_TOML",
              "An import of settings stopped at ")) {
        assertTrue(log.contains(expected), () -> "not logged: " + expected);
      }
      for (String text : List.of(log, told.toString())) {
        assertFalse(text.toLowerCase(Locale.ROOT).contains("zqx"), text);
        assertFalse(text.contains(directory.toString()), text);
      }
    } finally {
      marked.close();
    }
  }
}
