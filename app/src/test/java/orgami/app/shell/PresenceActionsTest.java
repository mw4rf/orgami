package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemPresence.Line;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakePresence;
import orgami.app.testing.FakePresence.Call;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.PreferenceProblem;

/** The item in the menu bar and the shortcut of the system, on a system that is not there. */
@ExtendWith(HeadlessFx.class)
class PresenceActionsTest {
  private static final String TODAY = "Today, Wednesday 2 December 2026";
  private static final String TEXT =
      """
      * TODO Water *the* plants
      SCHEDULED: <2026-12-02 Wed 11:00>
      * TODO Call the plumber
      DEADLINE: <2026-12-03 Thu>
      * TODO Paint the fence
      SCHEDULED: <2026-12-01 Tue>
      * DONE Sweep the yard
      SCHEDULED: <2026-12-02 Wed>
      * Choir
      <2026-12-02 Wed 09:00>
      * TODO Another day
      SCHEDULED: <2026-12-05 Sat>
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private FakePresence presence = new FakePresence();
  private String version = "1.0.0";
  private NativeTrials trials;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = LocalDate.of(2026, 12, 2);
    file = files.write("a.org", TEXT);
  }

  @AfterEach
  void close() {
    trials.close();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String ui) {
    files.preferences(
        "[ui]\n" + ui + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void open(String ui) {
    preferences(ui);
    session = files.session(Optional.empty());
    trials = new NativeTrials(files.data(), version);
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
      workbench.setPresence(presence, trials);
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
  }

  /** Changes the preferences as an editor does. */
  private void change(String ui) {
    var before = session.stateProperty().get().preferences();
    preferences(ui);
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().equals(before));
  }

  /** The next start: the window and the process of the last one are gone. */
  private void openAgain(String ui) {
    HeadlessFx.run(() -> window.stage().close());
    trials.close();
    presence = new FakePresence();
    open(ui);
  }

  private Path record(String part) {
    return files.data().resolve("trial-" + part + ".toml");
  }

  /** Whether the next start of this version finds that a part has not survived. */
  private boolean isOnTrial(String part) {
    return Files.exists(record(part)) && files.read(record(part)).contains("version = \"1.0.0\"");
  }

  /**
   * Opens the window until a call, and leaves on disk what was there then, as a process does that
   * the call ends.
   */
  private void dieIn(Call call, String part, String ui) {
    AtomicReference<String> left = new AtomicReference<>();
    presence.before =
        now -> {
          if (now == call) {
            left.compareAndSet(null, files.read(record(part)));
          }
        };
    open(ui);
    HeadlessFx.waitUntil("call", () -> left.get() != null);
    HeadlessFx.run(() -> window.stage().close());
    trials.close();
    files.write(record(part), left.get().getBytes(StandardCharsets.UTF_8));
    presence = new FakePresence();
  }

  private void tryAgain() {
    HeadlessFx.run(() -> window.banners().banners().getFirst().actions().getFirst().run().run());
  }

  private void waitUntil(String what, BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, condition);
  }

  private void awaitMenu(String line) {
    waitUntil("menu", () -> presence.menu().isPresent() && presence.texts().contains(line));
  }

  private void choose(String line) {
    HeadlessFx.run(() -> presence.choose(line));
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> banners() {
    return HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::title).toList());
  }

  private List<String> selected() {
    return HeadlessFx.call(
        () -> workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList());
  }

  private boolean capturing() {
    return HeadlessFx.call(() -> window.sheets().openProperty().get());
  }

  // --- The menu --------------------------------------------------------------

  @Test
  void theMenuHasTheOpenEntriesOfToday() {
    open("");
    awaitMenu(TODAY);

    assertEquals(
        List.of(
            TODAY,
            "9:00  Choir",
            "11:00  Water the plants",
            "Paint the fence",
            "Call the plumber · Deadline Tomorrow",
            "",
            "New Entry…",
            "Show orgami"),
        HeadlessFx.call(presence::texts));
    List<Line> lines = HeadlessFx.call(() -> presence.menu().orElseThrow());
    assertTrue(lines.getFirst().action().isEmpty() && lines.get(5).action().isEmpty());
    assertEquals(6, lines.stream().filter(line -> line.action().isPresent()).count());
    assertEquals(List.of(), banners());
  }

  @Test
  void theMenuFollowsTheFilesAndTheDay() {
    open("");
    awaitMenu("Paint the fence");
    files.edit(file, "TODO Paint the fence", "DONE Paint the fence");
    files.refresh(session, file);
    waitUntil("without", () -> !presence.texts().contains("Paint the fence"));

    files.today = LocalDate.of(2026, 12, 5);
    session.refresh();
    awaitMenu("Another day");
  }

  /** 2 December 2026 is the first Wednesday of its month. */
  @Test
  void theMenuHasTheDatesOfTheDiary() {
    files.write(
        "a.org", "* Club\n%%(diary-float t 3 1) The *monthly* meeting\n%%(diary-float t 4) x\n");
    open("");
    awaitMenu(TODAY);

    assertEquals(
        List.of(TODAY, "The monthly meeting", "", "New Entry…", "Show orgami"),
        HeadlessFx.call(presence::texts));
  }

  @Test
  void whatIsHiddenInTheListsIsNotInTheMenu() {
    files.write(
        "a.org",
        """
        * TODO Waits
        SCHEDULED: <2026-12-02>
        ** TODO Goes on
        SCHEDULED: <2026-12-02>
        """);
    open("[todo]\nenforce_dependencies = true\n[agenda]\ndim_blocked = \"hide\"");
    awaitMenu("Goes on");
    assertFalse(HeadlessFx.call(presence::texts).contains("Waits"));
  }

  @Test
  void aDayWithNothingSaysSo() {
    files.write("a.org", "* TODO Some day\n");
    open("");
    awaitMenu(TODAY);

    assertEquals(
        List.of(TODAY, "Nothing left for today", "", "New Entry…", "Show orgami"),
        HeadlessFx.call(presence::texts));
  }

  @Test
  void aLongDayIsCutAndALongTitleToo() {
    files.write(
        "a.org",
        IntStream.range(0, 18)
            .mapToObj(i ->
                "* TODO " + (i == 0 ? "x".repeat(80) : "Row " + i) + "\nSCHEDULED: <2026-12-02>\n")
            .collect(Collectors.joining()));
    open("");
    awaitMenu(TODAY);

    List<String> texts = HeadlessFx.call(presence::texts);
    assertEquals("x".repeat(59) + "…", texts.get(1));
    assertEquals("Row 14", texts.get(15));
    assertEquals("3 more…", texts.get(16));
    choose("3 more…");
    waitUntil("today", () -> workbench.list().list().listProperty().get().items().size() >= 18);
  }

  @Test
  void choosingALineSelectsItsEntryInTheWindow() {
    open("");
    awaitMenu("Paint the fence");
    HeadlessFx.run(() -> window.stage().setIconified(true));

    choose("Paint the fence");
    waitUntil("selection", () -> !workbench.selectedEntriesProperty().get().isEmpty());
    assertEquals(List.of("Paint the fence"), selected());

    assertEquals(1, presence.count(Call.BRING_TO_FRONT));
    assertFalse(HeadlessFx.call(() -> window.stage().isIconified()));
  }

  @Test
  void theLineForANewEntryOpensTheSheetAndNothingElseGoesBehindIt() {
    open("");
    awaitMenu("Paint the fence");
    choose("Show orgami");
    assertFalse(capturing());

    choose("New Entry…");
    assertTrue(capturing());
    assertNotNull(HeadlessFx.call(() -> workbench.captures().sheet()));

    choose("Paint the fence");
    assertEquals(List.of(), selected());
    assertEquals(3, presence.count(Call.BRING_TO_FRONT));
  }

  // --- What the preferences choose -------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "'scheduled' | 11:00  Water the plants",
        "'late' | Paint the fence",
        "'warning' | Call the plumber · Deadline Tomorrow",
        "'deadline' | Pay the rent · Deadline Today",
        "'timestamp' | 9:00  Choir",
        "'diary' | Club",
        "'warning', 'timestamp' | 9:00  Choir, Call the plumber · Deadline Tomorrow",
        "| Nothing left for today",
      })
  void onlyTheKindsThatAreWantedAreInTheMenu(String wanted, String expected) {
    files.write(
        "a.org",
        TEXT
            + "* TODO Pay the rent\nDEADLINE: <2026-12-02 Wed>\n* x\n%%(diary-float t 3 1) Club\n");
    open("[menu_bar]\nshow = [" + (wanted == null ? "" : wanted) + "]");
    awaitMenu(TODAY);

    List<String> texts = HeadlessFx.call(presence::texts);
    assertEquals(expected, String.join(", ", texts.subList(1, texts.size() - 3)));
  }

  @Test
  void theSizeOfTheMenuFollowsThePreferencesAtOnce() {
    files.write(
        "a.org",
        IntStream.range(0, 5)
            .mapToObj(i -> "* TODO " + "x".repeat(30) + i + "\nSCHEDULED: <2026-12-02>\n")
            .collect(Collectors.joining()));
    open("");
    awaitMenu("x".repeat(30) + "4");

    change("[menu_bar]\nitems = 2\ntitle_length = 20");
    awaitMenu("3 more…");
    String cut = "x".repeat(19) + "…";
    assertEquals(
        List.of(TODAY, cut, cut, "3 more…", "", "New Entry…", "Show orgami"),
        HeadlessFx.call(presence::texts));
  }

  private static final String VIEWS =
      """
      [menu_bar]
      items = 2
      view = "%s"
      [[view]]
      name = "Open"
      [[view.block]]
      query = "todo:any and not done"
      [[view.block]]
      query = "Paint"
      [[view]]
      name = "None"
      [[view.block]]
      query = "tag:nothing"
      """;

  /** An entry that two blocks have is there once, and the last line opens the view. */
  @Test
  void theMenuCanHaveAViewInstead() {
    open(VIEWS.formatted("Open"));
    awaitMenu("Open");

    List<String> texts = HeadlessFx.call(presence::texts);
    assertEquals("Open", texts.getFirst());
    assertEquals("2 more…", texts.get(3));
    assertFalse(texts.contains(TODAY));
    choose("2 more…");
    HeadlessFx.waitUntil(
        "view",
        () ->
            workbench.list().list().listProperty().get().items().stream()
                    .filter(EntryRow.class::isInstance)
                    .count()
                == 5);

    change(VIEWS.formatted("None"));
    awaitMenu("None");
    assertEquals(
        List.of("None", messages.text("presence.empty.view"), "", "New Entry…", "Show orgami"),
        HeadlessFx.call(presence::texts));
  }

  @Test
  void aViewThatIsNotThereLeavesTheAgendaOfToday() {
    open(VIEWS.formatted("Other").replace("items = 2\n", ""));
    awaitMenu(TODAY);
    assertTrue(HeadlessFx.call(presence::texts).contains("Paint the fence"));
  }

  // --- The preferences -------------------------------------------------------

  @Test
  void withThePreferenceOffNothingIsInstalledAndAChangeAppliesAtOnce() {
    open("menu_bar_item = false");
    assertEquals(0, presence.count(Call.PREPARE));
    assertEquals(0, presence.count(Call.SHOW_MENU));

    change("menu_bar_item = true");
    awaitMenu("Paint the fence");

    change("menu_bar_item = false");
    waitUntil("hidden", () -> presence.menu().isEmpty());
    // A change of the files does not bring it back.
    long shown = presence.count(Call.SHOW_MENU);
    files.edit(file, "Paint", "Repair");
    files.refresh(session, file);
    HeadlessFx.awaitLayout(scene);
    assertEquals(shown, presence.count(Call.SHOW_MENU));
  }

  @Test
  void theShortcutOpensTheSheetAndFollowsThePreference() {
    open("menu_bar_item = false\nglobal_capture_shortcut = \"Ctrl-Alt-N\"");
    waitUntil("shortcut", () -> presence.shortcut().isPresent());
    var keys = HeadlessFx.call(() -> presence.shortcut().orElseThrow());
    assertEquals(KeyCode.N, keys.key());
    // Where there is no Command key, Control is the key of the shortcuts.
    assertEquals(HostKeys.COMMAND, keys.control());
    assertEquals(!HostKeys.COMMAND, keys.command());
    assertTrue(keys.option() && !keys.shift());

    HeadlessFx.run(presence::press);
    assertTrue(capturing());
    assertEquals(1, presence.count(Call.BRING_TO_FRONT));

    change("menu_bar_item = false\nglobal_capture_shortcut = \"F6\"");
    waitUntil(
        "other keys", () -> presence.shortcut().filter(now -> now.key() == KeyCode.F6).isPresent());
    assertEquals(1, presence.count(Call.REMOVE_SHORTCUT));

    change("menu_bar_item = false");
    waitUntil("none", () -> presence.shortcut().isEmpty());
    assertEquals(List.of(), banners());
  }

  // --- The tray --------------------------------------------------------------

  @Test
  void theTrayHasTheSameMenuAndATooltip() {
    presence.place = Place.TRAY;
    open("");
    awaitMenu("Paint the fence");
    awaitMenu("New Entry…");
    String day = HeadlessFx.call(() -> presence.texts().getFirst());
    assertEquals("orgami · " + day, HeadlessFx.call(presence::tooltip));
    HeadlessFx.waitUntil(
        "survived", () -> presence.count(Call.SHOW_MENU) > 1 && !isOnTrial("tray"));
    assertFalse(Files.exists(record("menu-bar-item")));
  }

  @Test
  void aSystemWithoutATrayIsNoFailure() {
    presence.place = Place.TRAY;
    presence.hasPlace = false;
    open("");
    waitUntil("asked", () -> presence.count(Call.PREPARE) == 1);
    HeadlessFx.waitUntil("answered", () -> Files.exists(record("tray")) && !isOnTrial("tray"));
    files.edit(file, "Paint", "Repair");
    files.refresh(session, file);
    HeadlessFx.awaitLayout(scene);

    assertEquals(1, presence.count(Call.PREPARE));
    assertEquals(0, presence.count(Call.SHOW_MENU));
    assertEquals(List.of(), banners());
  }

  /** Plain Java has no such shortcut: the preferences say so, and nothing else does. */
  @Test
  void whereThereIsATrayTheShortcutIsNotAskedFor() {
    presence.place = Place.TRAY;
    files.globalShortcut = false;
    open("global_capture_shortcut = \"Shift-N\"");
    awaitMenu("Paint the fence");
    HeadlessFx.awaitLayout(scene);

    assertEquals(0, presence.count(Call.SET_SHORTCUT));
    assertFalse(Files.exists(record("capture-shortcut")));
    assertEquals(List.of(), banners());
    var problems = session.stateProperty().get().preferenceProblems();
    assertEquals(1, problems.size());
    assertEquals(PreferenceProblem.Severity.NOTE, problems.getFirst().severity());
    assertEquals("ui.global_capture_shortcut", problems.getFirst().path());
  }

  @Test
  void aTrayThatRefusesTheIconIsSaidOnce() {
    presence.place = Place.TRAY;
    presence.refusing = true;
    open("");
    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(List.of("The icon in the tray could not be installed"), banners());
    assertEquals(Optional.empty(), HeadlessFx.call(presence::menu));
    assertEquals(1, presence.count(Call.SHOW_MENU));
  }

  @Test
  void aShortcutThatCannotServeIsSaid() {
    open("menu_bar_item = false\nglobal_capture_shortcut = \"Shift-N\"");

    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(
        List.of("The shortcut for a new entry cannot be used in every application"), banners());
    assertEquals(0, presence.count(Call.SET_SHORTCUT));
  }

  // --- What ends the process -------------------------------------------------

  @ParameterizedTest
  @EnumSource(names = {"PREPARE", "SHOW_MENU"})
  void aMenuThatEndedTheApplicationIsNotInstalledUntilTheUserAsks(Call call) {
    dieIn(call, "menu-bar-item", "");

    open("");
    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(List.of("The menu-bar item ended orgami last time, and stays off"), banners());
    files.edit(file, "Paint", "Repair");
    files.refresh(session, file);
    HeadlessFx.awaitLayout(scene);
    assertEquals(0, presence.count(Call.PREPARE) + presence.count(Call.SHOW_MENU));
    assertFalse(files.read(files.preferencesFile()).contains("menu_bar_item"));

    // Nor at the start after that, nor by the preference turned off and on.
    openAgain("");
    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    change("menu_bar_item = false");
    change("menu_bar_item = true");
    HeadlessFx.awaitLayout(scene);
    assertEquals(0, presence.count(Call.PREPARE) + presence.count(Call.SHOW_MENU));

    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    tryAgain();
    awaitMenu("Repair the fence");
    HeadlessFx.waitUntil("survived", () -> !isOnTrial("menu-bar-item"));
  }

  @Test
  void aShortcutThatEndedTheApplicationLeavesTheMenuAlone() {
    String ui = "global_capture_shortcut = \"Ctrl-Alt-N\"";
    dieIn(Call.SET_SHORTCUT, "capture-shortcut", ui);

    open(ui);
    awaitMenu("Paint the fence");
    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(
        List.of("The shortcut for a new entry ended orgami last time, and stays off"), banners());
    assertEquals(0, presence.count(Call.SET_SHORTCUT));

    tryAgain();
    waitUntil("shortcut", () -> presence.shortcut().isPresent());
    HeadlessFx.waitUntil("survived", () -> !isOnTrial("capture-shortcut"));
  }

  @Test
  void anotherVersionTriesAgain() {
    dieIn(Call.SHOW_MENU, "menu-bar-item", "");
    version = "1.0.1";
    open("");
    awaitMenu("Paint the fence");
    assertEquals(List.of(), banners());
  }

  @Test
  void theRecordStaysUntilTheMenuWasMadeAgain() {
    List<Boolean> onTrial = new CopyOnWriteArrayList<>();
    presence.before = _ -> onTrial.add(isOnTrial("menu-bar-item"));
    open("");
    HeadlessFx.waitUntil("survived", () -> presence.count(Call.SHOW_MENU) > 1);
    HeadlessFx.waitUntil("end", () -> !isOnTrial("menu-bar-item"));
    assertFalse(onTrial.contains(false));

    openAgain("");
    awaitMenu("Paint the fence");
    assertEquals(List.of(), banners());
  }

  /** A window that is closed at once has not killed anything. */
  @Test
  void anEndInOrderIsNoDeath() {
    open("");
    awaitMenu("Paint the fence");
    openAgain("");
    awaitMenu("Paint the fence");
    assertEquals(List.of(), banners());
  }

  @Test
  void aPartWithoutARecordIsNotCalled() throws IOException {
    Files.createDirectories(record("menu-bar-item"));
    open("");
    // It cannot be read: it may be the record of a death.
    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(List.of("The menu-bar item ended orgami last time, and stays off"), banners());

    tryAgain();
    waitUntil(
        "failure",
        () ->
            window.banners().banners().stream()
                .anyMatch(
                    banner -> banner.title().equals("The menu-bar item could not be installed")));
    assertEquals(0, presence.count(Call.PREPARE) + presence.count(Call.SHOW_MENU));
  }

  @Test
  void aDryRunWritesNothingAndInstallsNothingWithoutANotice() {
    String shortcut = "global_capture_shortcut = \"F6\"";
    String dry = shortcut + "\n[safety]\ndry_run = true";
    open(dry);
    files.edit(file, "Paint", "Repair");
    files.refresh(session, file);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), banners());
    assertEquals(0, presence.count(Call.PREPARE));
    assertFalse(Files.exists(record("menu-bar-item")) || Files.exists(record("capture-shortcut")));

    change(shortcut);
    awaitMenu("Repair the fence");
    waitUntil("shortcut", () -> presence.shortcut().isPresent());

    change(dry);
    waitUntil("off", () -> presence.menu().isEmpty() && presence.shortcut().isEmpty());
    assertEquals(List.of(), banners());
  }

  // --- What goes wrong -------------------------------------------------------

  @ParameterizedTest
  @EnumSource(names = {"PREPARE", "SHOW_MENU"})
  void aMenuThatCannotBeInstalledIsSaidOnceAndNotTriedAgain(Call call) {
    presence.failing.add(call);
    open("");
    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(List.of("The menu-bar item could not be installed"), banners());
    assertEquals(Optional.empty(), HeadlessFx.call(presence::menu));

    long tried = presence.count(call);
    HeadlessFx.run(() -> window.banners().clear(Banner.Subject.Kind.PRESENCE));
    files.edit(file, "Paint", "Repair");
    files.refresh(session, file);
    HeadlessFx.awaitLayout(scene);
    assertEquals(tried, presence.count(call));
    assertEquals(List.of(), banners());

    // The preference turned off and on is another try.
    presence.failing.clear();
    change("menu_bar_item = false");
    change("menu_bar_item = true");
    awaitMenu("Repair the fence");
  }

  @Test
  void aShortcutThatCannotBeInstalledIsSaid() {
    presence.failing.add(Call.SET_SHORTCUT);
    open("menu_bar_item = true\nglobal_capture_shortcut = \"Ctrl-Alt-N\"");

    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(List.of("The shortcut for a new entry could not be installed"), banners());
    // One does not take the other with it.
    awaitMenu("Paint the fence");
  }

  @Test
  void theWindowWorksWhenTheSystemDoesNotBringItToTheFront() {
    presence.failing.add(Call.BRING_TO_FRONT);
    open("");
    awaitMenu("New Entry…");
    choose("New Entry…");
    assertTrue(capturing());
  }

  @ParameterizedTest
  @EnumSource(names = {"CLOSE", "BRING_TO_FRONT"})
  void closingTheWindowLeavesNothing(Call failing) {
    presence.failing.add(failing);
    open("global_capture_shortcut = \"Ctrl-Alt-N\"");
    awaitMenu("Paint the fence");
    waitUntil("shortcut", () -> presence.shortcut().isPresent());

    HeadlessFx.run(() -> window.stage().close());

    assertEquals(1, presence.count(Call.CLOSE));
    assertFalse(HeadlessFx.call(() -> window.stage().isShowing()));
    // The fake refuses any call after that.
    files.edit(file, "Paint", "Repair");
    files.refresh(session, file);
    HeadlessFx.run(() -> {});
    assertEquals(1, presence.count(Call.CLOSE));
  }
}
