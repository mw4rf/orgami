package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.session.Environment;
import orgami.app.session.ReminderState.Due;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.RecordingReminders;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.ReminderSheet;
import orgami.engine.index.EntryInfo;
import orgami.engine.reminders.Reminder;
import orgami.engine.reminders.ReminderId;
import orgami.engine.reminders.ReminderPlanner;
import orgami.store.Log;

/** The reminders in the window: the banner, the status bar, the list and the command. */
@ExtendWith(HeadlessFx.class)
class ReminderActionsTest {
  private static final String TEXT =
      """
      * TODO Call the plumber
      DEADLINE: <2026-12-03 Thu>
      * TODO Water *the* plants
      SCHEDULED: <2026-12-02 Wed 11:00>
      * TODO Meeting of the choir
      SCHEDULED: <2026-12-02 Wed 12:00>
      * TODO Something else
      """;
  private static final String RULES =
      """
      [[reminder]]
      query = "sched:any and not done"
      before = ["1h"]
      [[reminder]]
      query = "dead:any and not done"
      before = ["1d"]
      all_day_at = "09:15"
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private final SettableClock clock = new SettableClock("2026-12-02T09:30", ZoneOffset.UTC);
  private final RecordingReminders outside = new RecordingReminders();
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = clock;
    files.lastSeen = outside;
    file = files.write("a.org", TEXT);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String rules) {
    files.preferences(
        rules + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void open(String rules) {
    preferences(rules);
    show();
  }

  private void show() {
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
      session.remindersProperty().subscribe(outside::accept);
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    settle();
  }

  /** Waits until the session has done all that it was asked for, and the window shows it. */
  private void settle() {
    // Refused at once, on the thread of the session: there is no calendar in these preferences.
    AtomicBoolean answered = new AtomicBoolean();
    session.exportCalendar(_ -> answered.set(true));
    HeadlessFx.waitUntil("answer", answered::get);
    HeadlessFx.awaitLayout(scene);
  }

  /** Sets the clock, as if the window got the focus then. */
  private void at(String local) {
    clock.set(local);
    session.refresh();
    settle();
  }

  private void write(String before, String after) {
    files.edit(file, before, after);
    files.refresh(session, file);
    settle();
  }

  private Command command() {
    return window.commands().get(CommandId.SHOW_REMINDERS);
  }

  private void openList() {
    HeadlessFx.run(command()::run);
    HeadlessFx.awaitLayout(scene);
    assertTrue(sheet().isPresent());
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(ReminderActionsTest::all))
        : Stream.of(node);
  }

  private Optional<ReminderSheet> sheet() {
    return HeadlessFx.call(() ->
        all(scene.getRoot())
            .filter(ReminderSheet.class::isInstance)
            .map(ReminderSheet.class::cast)
            .findFirst());
  }

  /** The texts of the lines of the list, from the top. */
  private List<String> lines() {
    ReminderSheet sheet = sheet().orElseThrow();
    return HeadlessFx.call(() ->
        sheet.lookupAll(".reminder-row").stream()
            .filter(row -> row.isVisible() && !texts(row).isEmpty())
            .sorted((a, b) -> Double.compare(a.getLayoutY(), b.getLayoutY()))
            .map(ReminderActionsTest::texts)
            .toList());
  }

  private static String texts(Node node) {
    return all(node)
        .filter(Label.class::isInstance)
        .filter(label -> label.getParent().isVisible() && label.getParent().getParent().isVisible())
        .map(label -> ((Label) label).getText())
        .filter(text -> !text.isEmpty())
        .collect(Collectors.joining(" | "));
  }

  private String status() {
    Hyperlink indicator = (Hyperlink) scene.lookup(".reminder-indicator");
    return HeadlessFx.call(() -> indicator.isVisible() ? indicator.getText() : "");
  }

  private Optional<String> banner() {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == Banner.Tone.REMINDER)
            .map(Banner::text)
            .findFirst());
  }

  private void press(String text) {
    Button button =
        HeadlessFx.call(() ->
            all(scene.getRoot())
                .filter(Button.class::isInstance)
                .map(Button.class::cast)
                .filter(one -> text.equals(one.getText()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.click(button);
    settle();
  }

  private List<String> due() {
    return HeadlessFx.call(() ->
        session.remindersProperty().get().due().stream()
            .map(due -> due.reminder().entry().title())
            .toList());
  }

  private List<String> selected() {
    return HeadlessFx.call(
        () -> workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList());
  }

  private List<String> offered() {
    return HeadlessFx.call(() ->
        Stream.concat(
                window.paletteItems().stream().map(PaletteItem::title),
                ((MenuBar) scene.lookup(".menu-bar"))
                    .getMenus().stream()
                        .flatMap(menu -> menu.getItems().stream())
                        .map(MenuItem::getText)
                        .filter(text -> text != null))
            .toList());
  }

  private Map<Path, String> bytes(Path root) {
    try (Stream<Path> tree = Files.walk(root)) {
      Map<Path, String> all = new TreeMap<>();
      for (Path one : tree.filter(Files::isRegularFile).toList()) {
        all.put(one, Files.getLastModifiedTime(one) + files.read(one));
      }
      return all;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- What the window says ------------------------------------------------------

  @Test
  void aReminderOpensOneBannerAndStaysInTheStatusBar() {
    open(RULES);
    assertEquals("", status());
    assertEquals(Optional.empty(), banner());

    at("2026-12-02T10:00");
    assertEquals("1 reminder", status());
    assertEquals(Optional.of("Water the plants · Scheduled Today 11:00"), banner());
    Node focused = HeadlessFx.call(scene::getFocusOwner);

    at("2026-12-02T11:00");
    assertEquals("2 reminders", status());
    assertEquals(
        Optional.of("Meeting of the choir · Scheduled Today 12:00\nand 1 other"), banner());
    assertEquals(1, HeadlessFx.call(() -> window.banners().banners().size()));
    assertEquals(focused, HeadlessFx.call(scene::getFocusOwner));

    // One that is closed does not come back for a change of the files.
    HeadlessFx.click(scene.lookup(".banner > .icon-button"));
    write("Something else", "Something new");
    assertEquals(Optional.empty(), banner());
    assertEquals("2 reminders", status());
  }

  private void showBanner(Banner.Tone tone, String title) {
    HeadlessFx.run(() ->
        window
            .banners()
            .show(
                new Banner(
                    tone,
                    new Banner.Subject(Banner.Subject.Kind.WRITE, Optional.empty(), title),
                    title,
                    "",
                    List.of())));
  }

  private List<String> banners() {
    return HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::title).toList());
  }

  @Test
  void aReminderTakesThePlaceOfNoOtherBanner() {
    open(RULES);
    showBanner(Banner.Tone.REFUSAL, "refused");
    showBanner(Banner.Tone.WARNING, "not confirmed");
    showBanner(Banner.Tone.WARNING, "warning");
    at("2026-12-02T10:00");
    assertEquals(List.of("warning", "not confirmed", "refused"), banners());
    assertEquals("1 reminder", status());
    openList();
    assertEquals(1, lines().size());
    HeadlessFx.type(KeyCode.ESCAPE);

    // It does not come up when there is room again; the next reminder does, for both.
    HeadlessFx.click(scene.lookup(".banner > .icon-button"));
    write("Something else", "Something new");
    assertEquals(List.of("not confirmed", "refused"), banners());
    at("2026-12-02T11:00");
    assertEquals(List.of("Reminders", "not confirmed", "refused"), banners());
    assertTrue(banner().orElseThrow().endsWith("and 1 other"));
  }

  @Test
  void theBannerOfTheRemindersIsTheFirstToGiveWay() {
    open(RULES);
    showBanner(Banner.Tone.REFUSAL, "first");
    at("2026-12-02T10:00");
    showBanner(Banner.Tone.WARNING, "second");
    assertEquals(List.of("second", "Reminders", "first"), banners());
    // Another one of the reminders has the place of the one before.
    at("2026-12-02T11:00");
    assertEquals(List.of("Reminders", "second", "first"), banners());

    showBanner(Banner.Tone.REFUSAL, "third");
    assertEquals(List.of("third", "second", "first"), banners());
    assertEquals("2 reminders", status());
    // Then it is the turn of the warnings, never of a refusal.
    showBanner(Banner.Tone.WARNING, "fourth");
    assertEquals(List.of("fourth", "third", "first"), banners());
  }

  @Test
  void theBannerOfTheRemindersAloneGivesWayToThreeOthers() {
    open(RULES);
    at("2026-12-02T10:00");
    showBanner(Banner.Tone.REFUSAL, "first");
    showBanner(Banner.Tone.REFUSAL, "second");
    assertEquals(List.of("second", "first", "Reminders"), banners());
    showBanner(Banner.Tone.REFUSAL, "third");
    assertEquals(List.of("third", "second", "first"), banners());
  }

  @Test
  void theListSaysTheDateAndTheRuleAndWhatWasMissed() {
    outside.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    open(RULES);
    at("2026-12-02T10:00");
    HeadlessFx.click(scene.lookup(".reminder-indicator"));
    HeadlessFx.awaitLayout(scene);

    assertEquals(Optional.empty(), banner());
    assertEquals(
        List.of(
            "Water the plants | Today 10:00 | Scheduled Today 11:00"
                + " | Rule “sched:any and not done”, 1 hour before",
            "Call the plumber | Missed: Today 9:15 | Deadline Tomorrow"
                + " | Rule “dead:any and not done”, 1 day before"),
        lines());

    // One that falls due meanwhile joins them, without a banner behind the list.
    at("2026-12-02T11:00");
    assertEquals(3, lines().size());
    assertEquals(Optional.empty(), banner());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(Optional.empty(), sheet());
    assertEquals("3 reminders", status());
  }

  @Test
  void whatIsToldTwoMinutesLateIsNotSaidToBeMissed() {
    open(RULES);
    at("2026-12-02T10:02");
    at("2026-12-02T11:02:01");
    openList();
    List<String> lines = lines();
    assertTrue(lines.get(0).startsWith("Meeting of the choir | Missed: Today 11:00 |"));
    assertTrue(lines.get(1).startsWith("Water the plants | Today 10:00 |"));
  }

  @Test
  void enterAndAClickGoToTheEntryInItsFile() {
    outside.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    open(RULES);
    at("2026-12-02T10:00");
    openList();
    HeadlessFx.type(KeyCode.DOWN, KeyCode.ENTER);
    HeadlessFx.waitUntil("selected", () -> workbench.selectedEntriesProperty().get().size() == 1);
    assertEquals(List.of("Call the plumber"), selected());
    assertEquals(Optional.empty(), sheet());
    assertEquals("2 reminders", status());

    openList();
    HeadlessFx.click(firstTitle());
    HeadlessFx.waitUntil(
        "the other one",
        () ->
            workbench.selectedEntriesProperty().get().stream()
                .anyMatch(entry -> entry.title().startsWith("Water")));
    assertEquals(Optional.empty(), sheet());
  }

  private Node firstTitle() {
    ReminderSheet sheet = sheet().orElseThrow();
    return HeadlessFx.call(() ->
        sheet.lookupAll(".reminder-title").stream()
            .filter(label -> ((Label) label).getText().startsWith("Water"))
            .findFirst()
            .orElseThrow());
  }

  // --- Quiet hours and again ---------------------------------------------------------

  @Test
  void inTheQuietHoursTheReminderIsListedAndTheBannerWaitsForTheirEnd() {
    open(RULES + "[notifications]\nquiet_hours = \"09:45-11:30\"\n");
    at("2026-12-02T10:00");
    assertEquals("1 reminder", status());
    assertEquals(Optional.empty(), banner());
    at("2026-12-02T11:00");
    assertEquals("2 reminders", status());
    assertEquals(Optional.empty(), banner());

    at("2026-12-02T11:30");
    assertEquals(
        Optional.of("Meeting of the choir · Scheduled Today 12:00\nand 1 other"), banner());
    HeadlessFx.click(scene.lookup(".banner > .icon-button"));
    at("2026-12-02T11:40");
    assertEquals(Optional.empty(), banner());
  }

  /** A banner that is there when they begin comes back; other hours count at once. */
  @Test
  void theQuietHoursFollowThePreferences() {
    open(RULES);
    at("2026-12-02T10:00");
    assertTrue(banner().isPresent());
    change(RULES + "[notifications]\nquiet_hours = \"09:00-20:00\"\n");
    assertEquals(Optional.empty(), banner());
    assertEquals("1 reminder", status());
    change(RULES);
    assertTrue(banner().isPresent());
  }

  private void change(String rules) {
    var before = session.stateProperty().get().preferences();
    preferences(rules);
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().equals(before));
    settle();
  }

  private void choose(String name) {
    MenuItem item =
        HeadlessFx.call(() ->
            Window.getWindows().stream()
                .filter(ContextMenu.class::isInstance)
                .flatMap(menu -> ((ContextMenu) menu).getItems().stream())
                .filter(one -> name.equals(one.getText()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> {
      item.getParentPopup().hide();
      item.fire();
    });
    settle();
  }

  @Test
  void aReminderIsPutOffFromTheBannerAndFromTheList() {
    open(RULES);
    at("2026-12-02T10:00");
    openList();
    assertTrue(scene.lookup(".reminder-row:filled .icon-button") != null);
    assertFalse(names().contains("Remind Me Again In…"));
    HeadlessFx.type(KeyCode.ESCAPE);

    change(RULES + "[notifications]\nsnooze = [\"10min\", \"1h\"]\n");
    at("2026-12-02T11:00");
    Map<Path, String> before = bytes(files.root());
    press("Remind Me Again In…");
    choose("10 minutes");
    assertEquals(Optional.empty(), banner());
    assertEquals("", status());
    at("2026-12-02T11:09");
    assertEquals(Optional.empty(), banner());
    at("2026-12-02T11:10");
    assertTrue(banner().orElseThrow().endsWith("and 1 other"));

    // The one that is selected, by the button below the list; the other by its bell.
    openList();
    press("Remind Me Again In…");
    choose("1 hour");
    assertEquals(1, due().size());
    HeadlessFx.click(scene.lookup(".reminder-sheet .reminder-row:filled .icon-button"));
    choose("10 minutes");
    assertEquals(List.of(), due());
    HeadlessFx.type(KeyCode.ESCAPE);
    at("2026-12-02T11:20");
    assertEquals(1, due().size());
    at("2026-12-02T12:10");
    assertEquals(2, due().size());
    assertEquals(before, bytes(files.root()));
  }

  private List<String> names() {
    return HeadlessFx.call(() ->
        all(scene.getRoot())
            .filter(Button.class::isInstance)
            .filter(Node::isVisible)
            .map(button -> ((Button) button).getText())
            .toList());
  }

  @Test
  void whatIsPutOffIsKeptWithoutAWordOfItsEntry() {
    String rules = RULES + "[notifications]\nsnooze = [\"1h\"]\n";
    try (StateFile state = new StateFile(files.data())) {
      files.lastSeen = state.lastSeen();
      open(rules);
      at("2026-12-02T10:00");
      press("Remind Me Again In…");
      choose("1 hour");
      files.close();
    }
    String kept = files.read(files.data().resolve("state.toml"));
    assertTrue(
        kept.matches(
            "(?s).*waiting = \\[\\s*\"[0-9a-f]{32} 2026-12-02T10:00:00Z 2026-12-02T11:00:00Z\",?\\s*].*"),
        kept);
    assertFalse(kept.contains("plants"));

    try (StateFile state = new StateFile(files.data())) {
      files.lastSeen = state.lastSeen();
      show();
      assertEquals(List.of(), due());
      at("2026-12-02T11:00");
      assertEquals(2, due().size());
      assertTrue(banner().isPresent());
      files.close();
    }
  }

  // --- Dismissal -------------------------------------------------------------------

  @Test
  void eachIsDismissedByAKeyOrItsCrossAndNothingIsWritten() {
    outside.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    open(RULES);
    at("2026-12-02T11:00");
    Map<Path, String> before = bytes(files.root());
    openList();
    assertEquals(3, lines().size());

    HeadlessFx.type(KeyCode.DELETE);
    settle();
    assertEquals(List.of("Water *the* plants", "Call the plumber"), due());
    HeadlessFx.click(scene.lookup(".reminder-sheet .reminder-row:filled .icon-button"));
    settle();
    assertEquals(1, due().size());
    assertTrue(sheet().isPresent(), "the cross is not the line");
    HeadlessFx.type(KeyCode.BACK_SPACE);
    settle();
    assertEquals(List.of(), due());
    assertTrue(texts(sheet().orElseThrow()).contains("No reminder is due."));
    HeadlessFx.type(KeyCode.ESCAPE);

    assertEquals("", status());
    at("2026-12-02T13:00");
    assertEquals(List.of(), due());
    assertEquals(0, outside.open());
    assertEquals(before, bytes(files.root()));
  }

  @Test
  void allAreDismissedAtOnceFromTheListAndFromTheBanner() {
    outside.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    open(RULES);
    at("2026-12-02T10:00");
    openList();
    press("Dismiss All");
    assertEquals(Optional.empty(), sheet());
    assertEquals("", status());

    at("2026-12-02T11:00");
    assertTrue(banner().isPresent());
    press("Dismiss All");
    assertEquals(Optional.empty(), banner());
    assertEquals("", status());
    assertEquals(List.of(), due());
  }

  // --- The files -----------------------------------------------------------------------

  @Test
  void aChangeOfTheFilesMovesOrRemovesWhatIsShown() {
    open(RULES);
    at("2026-12-02T11:00");
    assertEquals("2 reminders", status());

    write("12:00", "16:00");
    assertEquals(Optional.of("Water the plants · Scheduled Today 11:00"), banner());
    write("TODO Water", "DONE Water");
    assertEquals("", status());
    assertEquals(Optional.empty(), banner());
    at("2026-12-02T15:00");
    assertEquals(List.of("Meeting of the choir"), due());
  }

  /** With the clock of the machine: nobody asks, and the timer brings it. */
  @Test
  void theTimerOfTheSessionBringsAReminderAtItsInstant() {
    Instant due = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(3, ChronoUnit.HOURS);
    ZoneId zone = ZoneOffset.UTC;
    files.clock =
        Clock.offset(Clock.system(zone), Duration.between(Instant.now(), due.minusSeconds(6)));
    LocalDateTime local = LocalDateTime.ofInstant(due, zone);
    LocalDate day = local.toLocalDate();
    files.today = day;
    files.write("a.org", "* TODO a\nSCHEDULED: <" + day + " " + local.toLocalTime() + ">\n");
    // On a machine so slow that it is due by the time the window is open, it was missed.
    outside.seen = Optional.of(due.minusSeconds(60));
    open("[[reminder]]\nquery = \"sched:any\"\n");
    List<String> first = due();
    if (files.clock.instant().isBefore(due)) {
      assertEquals(List.of(), first);
    }
    HeadlessFx.waitUntil("due", () -> session.remindersProperty().get().due().size() == 1);
    assertFalse(files.clock.instant().isBefore(due));
  }

  // --- The preferences --------------------------------------------------------------------

  @Test
  void withoutARuleThereIsNothing() {
    open("");
    at("2026-12-02T12:00");
    assertFalse(offered().contains("Show Reminders"));
    assertTrue(command().disabled().get() || !command().present().get());
    HeadlessFx.run(command()::run);
    assertEquals(Optional.empty(), sheet());
    assertEquals("", status());
    assertEquals(Optional.empty(), outside.seen);

    preferences(RULES);
    session.refresh();
    HeadlessFx.waitUntil("command", () -> command().present().get());
    assertEquals(2, offered().stream().filter("Show Reminders"::equals).count());
  }

  @Test
  void turnedOffWhileTheListIsOpenAndTheTimerWaits() {
    open(RULES);
    at("2026-12-02T10:00");
    openList();
    preferences("");
    session.refresh();
    HeadlessFx.waitUntil("no command", () -> !command().present().get());
    settle();
    assertEquals(Optional.empty(), sheet());
    assertEquals("", status());
    assertEquals(Optional.empty(), banner());
    at("2026-12-02T11:00");
    assertEquals(List.of(), due());
    assertEquals(0, outside.open());
  }

  @Test
  void aRuleThatIsNotValidIsNamed() {
    open("[[reminder]]\nquery = \"(\"\n" + RULES);
    assertEquals("1 reminder rule is not valid", status());
    // Neither the notices nor the preferences look at queries: it is said here alone.
    assertEquals(List.of("1 reminder rule is not valid"), links());
    openList();
    assertTrue(texts(sheet().orElseThrow()).contains("Reminder rule 1 of the preferences"));
  }

  // --- Between two runs, and what is kept ---------------------------------------------------

  @Test
  void onlyTheInstantIsKeptAndNoTitleLeavesTheWindow() {
    List<String> logged = new CopyOnWriteArrayList<>();
    Log.sendTo(Optional.of((_, _, message) -> logged.add(message)));
    try {
      Environment.LastSeen kept;
      try (StateFile state = new StateFile(files.data())) {
        kept = state.lastSeen();
        files.lastSeen = kept;
        open(RULES);
        at("2026-12-02T11:00");
        assertEquals(2, due().size());
        files.close();
      }
      assertEquals(
          "[reminders]\nseen = \"2026-12-02T11:00:00Z\"",
          files.read(files.data().resolve("state.toml")).strip());

      // It is closed for a day; the deadline of tomorrow was announced before the first run.
      clock.set("2026-12-03T10:00");
      files.today = LocalDate.parse("2026-12-03");
      try (StateFile state = new StateFile(files.data())) {
        files.lastSeen = state.lastSeen();
        show();
        assertEquals(List.of("Call the plumber"), due());
        assertTrue(
            HeadlessFx.call(() -> session.remindersProperty().get().due().getFirst().missed()));
        files.close();
      }
      try (StateFile state = new StateFile(files.data())) {
        files.lastSeen = state.lastSeen();
        show();
        assertEquals(List.of(), due());
        files.close();
      }
    } finally {
      Log.sendTo(Optional.empty());
    }
    String log = String.join("\n", logged);
    for (String word : List.of("plumber", "plants", "choir", "sched:any")) {
      assertFalse(log.contains(word));
      assertFalse(files.read(files.data().resolve("state.toml")).contains(word));
    }
  }

  /** The file is written a moment later, and must not bring back what it said before. */
  @Test
  void rulesRemovedAndAddedAtOnceMissNothing() {
    files.write(
        files.data().resolve("state.toml"),
        "[reminders]\nseen = \"2026-12-02T08:00:00Z\"\n".getBytes(StandardCharsets.UTF_8));
    try (StateFile state = new StateFile(files.data(), Duration.ofHours(1))) {
      files.lastSeen = state.lastSeen();
      open("");
      clock.set("2026-12-02T10:30");
      preferences(RULES);
      session.refresh();
      HeadlessFx.waitUntil("command", () -> command().present().get());
      settle();
      assertEquals(List.of(), due());
      assertTrue(
          files.read(files.data().resolve("state.toml")).contains("08:00"), "not written yet");

      preferences("");
      session.refresh();
      HeadlessFx.waitUntil("no command", () -> !command().present().get());
      clock.set("2026-12-02T11:30");
      preferences(RULES);
      session.refresh();
      HeadlessFx.waitUntil("command", () -> command().present().get());
      settle();
      assertEquals(List.of(), due());
      files.close();
    }
  }

  // --- The two samples -----------------------------------------------------------------------

  private void assertListsWhatThePlannerSays(String from, String to, Path root) {
    Instant start = LocalDateTime.parse(from).toInstant(ZoneOffset.UTC);
    clock.set(to);
    files.today = LocalDate.parse(to.substring(0, 10));
    outside.seen = Optional.of(start);
    Map<Path, String> before = bytes(root);
    show();
    SessionState state = HeadlessFx.call(() -> session.stateProperty().get());
    Set<ReminderId> expected =
        new ReminderPlanner(state.preferences(), state.content().agenda())
                .missed(
                    state.content().listedFiles(),
                    Optional.of(start.plusSeconds(1)),
                    clock.instant(),
                    ZoneOffset.UTC)
                .reminders()
                .stream()
                .map(Reminder::id)
                .collect(Collectors.toSet());
    List<Due> due = HeadlessFx.call(() -> session.remindersProperty().get().due());
    Set<ReminderId> shown = new HashSet<>();
    due.forEach(one -> shown.add(one.reminder().id()));
    assertTrue(expected.size() > 1, () -> expected.size() + " reminders");
    assertEquals(expected, shown);
    openList();
    press("Dismiss All");
    assertEquals(0, outside.open());
    assertEquals(before, bytes(root));
  }

  @Test
  void theSecondSampleHasItsReminders() {
    new EventfulSession(files).withSecondSample().close();
    assertListsWhatThePlannerSays(
        "2024-02-12T12:00", "2024-02-17T09:01", files.home().resolve("toolshed"));
  }

  @Test
  void theDemonstrationHasItsReminders() {
    files.withDemo();
    assertListsWhatThePlannerSays("2026-11-28T12:00", "2026-12-04T09:01", files.root());
  }

  /** What the status bar links to, from the left. */
  private List<String> links() {
    return HeadlessFx.call(() ->
        all(scene.lookup(".status-bar"))
            .filter(node -> node instanceof Hyperlink && node.isVisible())
            .map(node -> ((Hyperlink) node).getText())
            .filter(text -> !text.isEmpty())
            .toList());
  }

  /** The notices, the state of the files and a refusal are there as well. */
  @ParameterizedTest
  @EnumSource
  void remindersSitBesideTheNotices(Language language) {
    messages = Messages.load(language);
    files.write(
        "b.org", "* TODO a\n:PROPERTIES:\n:ID: x\n:END:\n* TODO b\n:PROPERTIES:\n:ID: x\n:END:\n");
    open("[safety]\ndry_run = true\n" + RULES);
    HeadlessFx.run(() ->
        window
            .banners()
            .show(
                new Banner(
                    Banner.Tone.REFUSAL,
                    Banner.Subject.of(Banner.Subject.Kind.SYNC),
                    "Refused",
                    "A text",
                    List.of())));
    at("2026-12-02T11:00");
    assertEquals(2, HeadlessFx.call(() -> window.banners().banners().size()));
    for (double width : List.of(1000.0, WindowState.MIN_WIDTH)) {
      HeadlessFx.run(() -> window.stage().setWidth(width));
      HeadlessFx.awaitLayout(scene);
      List<Bounds> places =
          HeadlessFx.call(() ->
              ((Parent) scene.lookup(".status-bar"))
                  .getChildrenUnmodifiable().stream()
                      .filter(node -> node.isVisible() && node instanceof Labeled)
                      .map(node -> node.localToScene(node.getLayoutBounds()))
                      .toList());
      // The counts of the files, of the notices and of the reminders, and the dry run.
      assertEquals(4, places.size());
      for (int i = 0; i < places.size(); i++) {
        assertTrue(places.get(i).getWidth() > 20, "too narrow to read");
        assertTrue(places.get(i).getMaxX() <= width);
        assertTrue(i == 0 || places.get(i - 1).getMaxX() <= places.get(i).getMinX());
      }
      Snapshots.save(
          "reminders-notices-" + language.name().toLowerCase(Locale.ROOT) + "-" + (int) width,
          scene);
    }
    HeadlessFx.run(() -> window.commands().get(CommandId.SHOW_DIAGNOSTICS).run());
    HeadlessFx.awaitLayout(scene);
    assertTrue(banner().isPresent());
    assertFalse(status().isEmpty());
    openList();
  }

  // --- For whoever looks at it ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String name = "reminders-" + language.name().toLowerCase(Locale.ROOT) + "-";
    outside.seen = Optional.of(Instant.parse("2026-12-02T08:00:00Z"));
    files.write(
        "b.org",
        "* TODO A title that is much longer than the line of the list has room for, whatever the"
            + " size of the window may be\nSCHEDULED: <2026-12-02 Wed 10:20>\n* TODO\n"
            + "DEADLINE: <2026-12-03 Thu 10:00>\n");
    open(RULES + "[[reminder]]\nquery = \"sched:(\"\n");
    at("2026-12-02T10:00");
    Snapshots.save(name + "banner", scene);
    openList();
    Snapshots.save(name + "list", scene);
    HeadlessFx.run(() -> ((Button) scene.lookup(".reminder-sheet .primary-button")).fire());
    openList();
    press(messages.text("reminders.dismiss-all"));
    openList();
    Snapshots.save(name + "none", scene);
  }

  /** Neither the list nor the line at the bottom is part of what the preference turns off. */
  @Test
  void withoutTheBannerTheReminderIsStillListed() {
    open("[notifications]\nbanner = false\n" + RULES);
    at("2026-12-02T10:00");

    assertFalse(session.remindersProperty().get().due().isEmpty());
    assertEquals(
        0L,
        HeadlessFx.<Long>call(() ->
            window.banners().banners().stream()
                .filter(banner -> banner.tone() == Banner.Tone.REMINDER)
                .count()));
    openList();
  }
}
