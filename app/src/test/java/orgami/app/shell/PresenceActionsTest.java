package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.platform.SystemPresence.Line;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakePresence;
import orgami.app.testing.FakePresence.Call;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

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
  private final FakePresence presence = new FakePresence();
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
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String ui) {
    files.preferences("[ui]\n" + ui + "\n[workspace]\nroots = [\"" + files.root() + "\"]\n");
  }

  private void open(String ui) {
    preferences(ui);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      workbench.setPresence(presence);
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
    assertTrue(keys.control() && keys.option() && !keys.command() && !keys.shift());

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

  @Test
  void aShortcutThatCannotServeIsSaid() {
    open("menu_bar_item = false\nglobal_capture_shortcut = \"Shift-N\"");

    waitUntil("notice", () -> !window.banners().banners().isEmpty());
    assertEquals(
        List.of("The shortcut for a new entry cannot be used in every application"), banners());
    assertEquals(0, presence.count(Call.SET_SHORTCUT));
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
