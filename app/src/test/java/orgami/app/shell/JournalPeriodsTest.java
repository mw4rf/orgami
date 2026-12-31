package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.event.Event;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.DayStream;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalPage;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Measures;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.journal.DayJournal;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.journal.PeriodJournal;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.NotePeriod;

/**
 * The levels Week, Month and Year of the Journal (plan/UI.md §3, Journal). Today is Wednesday 2
 * December 2026, in a week of two months.
 */
@ExtendWith(HeadlessFx.class)
class JournalPeriodsTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
  private static final String DAYS =
      "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n";

  private static final String PROPERTIES =
      """
      properties = ["Mood", "Sleep", "Sky"]
      [[property]]
      key = "Mood"
      type = "integer"
      [[property]]
      key = "Sleep"
      type = "duration"
      [[property]]
      key = "Sky"
      """;

  private static final String ON =
      """
      [notes.weekly]
      mode = "file"
      directory = "periods"
      [notes.monthly]
      mode = "file"
      directory = "periods"
      [notes.yearly]
      mode = "file"
      directory = "periods"
      """;

  private static final String HOLIDAY =
      "[[agenda.holiday]]\nname = \"Feast of the lamps\"\ndate = \"12-04\"\n";

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * DONE Review of the drawings
      CLOSED: [2026-11-30 Mon 09:40] SCHEDULED: <2026-11-30 Mon 09:00>
      :LOGBOOK:
      CLOCK: [2026-11-30 Mon 09:00]--[2026-11-30 Mon 11:40] =>  2:40
      :END:
      * DONE Letter to the mason
      CLOSED: [2026-12-01 Tue 16:00] SCHEDULED: <2026-12-01 Tue>
      :LOGBOOK:
      CLOCK: [2026-12-01 Tue 15:10]--[2026-12-01 Tue 15:55] =>  0:45
      :END:
      * TODO Call the lantern maker
      SCHEDULED: <2026-12-01 Tue 14:00>
      * TODO Paint the lantern :yard:
      SCHEDULED: <2026-12-02 Wed>
      * TODO Order the slates
      SCHEDULED: <2026-12-03 Thu>
      * TODO Hand in the plans
      DEADLINE: <2026-12-10 Thu -2d>
      * Fair of the village
      <2026-12-05 Sat>--<2026-12-06 Sun>
      * DONE Oil for the bench
      CLOSED: [2026-10-14 Wed 18:00] SCHEDULED: <2026-10-14 Wed>
      :LOGBOOK:
      CLOCK: [2026-10-14 Wed 09:00]--[2026-10-14 Wed 12:30] =>  3:30
      :END:
      * TODO Call the glazier
      SCHEDULED: <2026-12-21 Mon>
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock("2026-12-02T11:26:00", ZoneOffset.UTC);
    files.write("house.org", HOUSE);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void writeDays() {
    day("2026-10-14", 2, "6:30", "grey", "The bench is dry.\n");
    day("2026-11-30", 4, "7:30", "clear", "Frost at the *window*.\n- [X] Buy varnish\n");
    day(
        "2026-12-01",
        3,
        "8:00",
        "snow",
        "The lantern maker has an old zinc one.\n- [ ] Its price\n");
    day("2026-12-02", 5, "6:45", "snow", "Snow on the hill.\n* The boat\n- [ ] Sand the hull\n");
  }

  private void day(String day, int mood, String sleep, String sky, String text) {
    files.write(
        "days/" + day + ".org",
        ":PROPERTIES:\n:Mood: "
            + mood
            + "\n:Sleep: "
            + sleep
            + "\n:Sky: "
            + sky
            + "\n:END:\n#+title: "
            + day
            + "\n"
            + text);
  }

  private void writePeriods() {
    files.write(
        "periods/2026-W49.org",
        "#+title: 2026-W49\nThe week of the lanterns: the roof can wait.\n\n"
            + "- [X] Letter to the mason\n- [ ] Plans for the yard\n");
    files.write("periods/2026-12.org", "#+title: 2026-12\nA quiet month, by the fire.\n");
    files.write("periods/2026.org", "#+title: 2026\nThe year of the house.\n* Trips\nTwo.\n");
  }

  private void open(String preferences, double width, WindowState state) {
    files.preferences(
        preferences
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
    session = files.session(Optional.empty());
    show(width, state);
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void open(String preferences) {
    open(preferences, 1000, WindowState.DEFAULT);
  }

  private void show(double width, WindowState state) {
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 700);
    scene = fx(() -> window.stage().getScene());
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private void awaitPage() {
    for (int i = 0; i < 3; i++) {
      HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    awaitPage();
  }

  private static CommandId command(NotePeriod kind) {
    return switch (kind) {
      case WEEK -> CommandId.SHOW_JOURNAL_WEEK;
      case MONTH -> CommandId.SHOW_JOURNAL_MONTH;
      case YEAR -> CommandId.SHOW_JOURNAL_YEAR;
    };
  }

  private PeriodJournal journal() {
    return fx(() -> page().period().orElseThrow());
  }

  private static Stream<Node> seen(Node in) {
    return EntryWindow.all(in).filter(EntryWindow::isInSight);
  }

  private List<Node> rows() {
    return List.copyOf(((Parent) page().lookup(".period-rows")).getChildrenUnmodifiable());
  }

  private List<String> spoken() {
    return fx(() -> rows().stream().map(Node::getAccessibleText).toList());
  }

  private String text(String style) {
    return fx(() -> ((Labeled) page().lookup(style)).getText());
  }

  private boolean says(String text) {
    return fx(() ->
        seen(page()).anyMatch(node -> node instanceof Text one && one.getText().contains(text)));
  }

  private String current() {
    return fx(() ->
        page().lookupAll(".week-day").stream()
            .filter(node ->
                node.getPseudoClassStates().stream()
                    .anyMatch(state -> state.getPseudoClassName().equals("selected")))
            .map(Node::getAccessibleText)
            .findFirst()
            .orElse(""));
  }

  private void assertAt(JournalLevel level, String title) {
    awaitPage();
    assertEquals(level, fx(() -> page().level()));
    if (level == JournalLevel.DAY) {
      assertEquals(LocalDate.parse(title), fx(() -> page().day().orElseThrow().day()));
    } else {
      assertEquals(title, text(".period-name"));
    }
  }

  private Button button(String key) {
    return seen(page())
        .filter(node -> node instanceof Button one && one.getText().equals(messages.text(key)))
        .map(Button.class::cast)
        .findFirst()
        .orElseThrow();
  }

  private void awaitWriting() {
    HeadlessFx.waitUntil("editor", () -> workbench.notes().isOpen() && workbench.isComplete());
    awaitPage();
  }

  // --- The figures -------------------------------------------------------------------

  private Summary ofDay(LocalDate day) {
    SessionState state = session.stateProperty().get();
    return DayJournal.of(
            new DayJournal.Request(
                state.content().listedFiles(),
                state.content().agenda(),
                state.preferences(),
                day,
                TODAY,
                11 * 60 + 26,
                _ -> true,
                List::of))
        .summary();
  }

  @ParameterizedTest
  @CsvSource({
    "WEEK, monday",
    "WEEK, sunday",
    "MONTH, monday",
    "MONTH, sunday",
    "YEAR, monday",
    "YEAR, sunday"
  })
  void theFiguresAreThoseOfTheDays(NotePeriod kind, String weekStart) {
    writeDays();
    open(DAYS + "[agenda]\nweek_start = \"" + weekStart + "\"\n");
    run(command(kind));
    PeriodJournal journal = journal();
    int done = 0;
    int tasks = 0;
    long minutes = 0;
    for (LocalDate day = journal.period().first();
        !day.isAfter(journal.period().last());
        day = day.plusDays(1)) {
      Summary summary = ofDay(day);
      done += summary.done();
      tasks += summary.tasks();
      minutes += summary.clockedMinutes();
    }
    assertEquals(new Summary(done, tasks, minutes), journal.totals().summary());
    assertTrue(done > 0 && minutes > 0);
    assertTrue(text(".period-column .day-column-summary").contains(done + " of " + tasks));
    assertEquals(kind == NotePeriod.WEEK ? 7 : journal.parts().size(), fx(() -> rows().size()));
    if (kind == NotePeriod.WEEK) {
      assertEquals(weekStart.equals("sunday") ? "Sunday" : "Monday", text(".period-row-name"));
    }
  }

  @Test
  void aRowOfADaySaysAllOfIt() {
    writeDays();
    open(DAYS + HOLIDAY);
    run(CommandId.SHOW_JOURNAL_WEEK);
    assertEquals("Week 49", text(".period-name"));
    assertEquals("30 November to 6 December 2026", text(".period-detail"));
    List<String> rows = spoken();
    assertTrue(rows.get(0).contains("Monday 30 November 2026"), rows.get(0));
    assertTrue(rows.get(0).contains("1 of 1 done"), rows.get(0));
    assertTrue(rows.get(0).contains("2 hours 40"), rows.get(0));
    assertTrue(rows.get(4).contains("Feast of the lamps"), rows.get(4));
    assertTrue(says("Feast of the lamps"));
    // Those that have a note have its corner.
    assertEquals(
        3,
        fx(() ->
            page().lookupAll(".period-row .day-corner").stream()
                .filter(EntryWindow::isInSight)
                .count()));
  }

  @Test
  void thePropertiesOfTheDaysAreAddedUp() {
    writeDays();
    open(DAYS + PROPERTIES);
    run(CommandId.SHOW_JOURNAL_WEEK);
    List<String> figures =
        fx(() ->
            page().lookupAll(".period-table-figure").stream()
                .map(Node::getAccessibleText)
                .toList());
    assertEquals(4, figures.size(), figures.toString());
    assertEquals("Mood, Total: 12", figures.get(0));
    assertEquals("Mood, Mean: 4", figures.get(1).replace("4.00", "4"));
    assertEquals("Sleep, Total: 22:15", figures.get(2));
    assertEquals("Sleep, Mean: 7:25", figures.get(3));
    assertEquals("3 days", text(".period-table-days"));
  }

  @Test
  void withoutPropertiesThereIsNoTable() {
    writeDays();
    open(DAYS);
    run(CommandId.SHOW_JOURNAL_MONTH);
    assertTrue(fx(() -> page().lookup(".period-table") == null));
  }

  @Test
  void aFilterOfTheWindowAppliesToTheFigures() {
    writeDays();
    open(DAYS);
    run(CommandId.SHOW_JOURNAL_WEEK);
    int all = journal().totals().summary().tasks();
    run(CommandId.TOGGLE_SIDEBAR);
    HeadlessFx.click(scene, () -> tag("yard"));
    HeadlessFx.waitUntil(
        "filtered",
        () -> page().period().filter(one -> one.totals().summary().tasks() < all).isPresent());
    awaitPage();
    assertTrue(journal().totals().summary().tasks() > 0);
    assertTrue(text(".period-detail").contains("yard"), text(".period-detail"));
  }

  private Node tag(String name) {
    ListView<?> list = (ListView<?>) scene.lookup(".sidebar-list");
    List<Row> rows = workbench.sidebar().rows();
    int index =
        IntStream.range(0, rows.size())
            .filter(i ->
                rows.get(i).key() instanceof SidebarItem.Tag && rows.get(i).label().equals(name))
            .findFirst()
            .orElseThrow();
    list.scrollTo(index);
    list.layout();
    return list.lookupAll(".sidebar-row").stream()
        .filter(node -> node instanceof ListCell<?> cell && cell.getIndex() == index)
        .findFirst()
        .orElseThrow();
  }

  // --- The note -----------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(NotePeriod.class)
  void withoutNotesOfThePeriodItSaysWhereToTurnThemOn(NotePeriod kind) {
    writeDays();
    open(DAYS);
    run(command(kind));
    assertTrue(says(messages.text("journal.period.off." + kind.word())));
    assertTrue(journal().totals().summary().tasks() > 0);
    HeadlessFx.click(scene, () -> button("journal.off.open"));
    HeadlessFx.waitUntil("preferences", () -> preferences().isPresent());
    Stage preferences = preferences().orElseThrow();
    HeadlessFx.awaitLayout(preferences.getScene());
    assertEquals(
        "notes/periodic",
        fx(() ->
            ((TreeView<?>) preferences.getScene().lookup(".preference-navigation"))
                .getSelectionModel()
                .getSelectedItem()
                .getValue()
                .toString()));
    HeadlessFx.run(preferences::hide);
  }

  private Optional<Stage> preferences() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(Stage.class::isInstance)
            .map(Stage.class::cast)
            .filter(stage ->
                stage.isShowing() && messages.text("preferences.title").equals(stage.getTitle()))
            .findFirst());
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        letter,
                        letter,
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  /** The bytes are those of the command that makes the note in the other layouts. */
  @ParameterizedTest
  @CsvSource({
    "WEEK, 2026-W49, OPEN_WEEKLY_NOTE",
    "MONTH, 2026-12, OPEN_MONTHLY_NOTE",
    "YEAR, 2026, OPEN_YEARLY_NOTE"
  })
  void theNoteIsCreatedAndWrittenInPlace(NotePeriod kind, String name, CommandId open)
      throws Exception {
    writeDays();
    Files.createDirectories(files.root().resolve("periods"));
    open(DAYS + ON);
    Path file = files.root().resolve("periods/" + name + ".org");
    run(command(kind));
    assertTrue(fx(() -> page().pane().isDraft()));
    assertTrue(says(name));
    assertFalse(Files.exists(file), "to look writes nothing");
    HeadlessFx.run(page().pane()::focusPage);
    write("A");
    write(" quiet time.");
    awaitWriting();
    assertEquals(JournalLevel.of(kind), fx(() -> page().level()));
    HeadlessFx.waitUntil("written", () -> Files.exists(file));
    HeadlessFx.waitUntil("saved", () -> files.read(file).contains("A quiet time."));
    assertEquals(Optional.of(file), fx(() -> workbench.notes().file()));
    assertTrue(fx(() -> page().pane().isEditor()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("page", () -> !page().pane().isEditor());
    awaitPage();
    assertFalse(fx(() -> page().pane().isDraft()));
    assertTrue(says("A quiet time."));
    String text = files.read(file);

    // In a layout without tabs the command makes the note.
    Files.delete(file);
    session.refresh();
    HeadlessFx.waitUntil("gone", () -> page().pane().isDraft());
    runElsewhere(CommandId.LAYOUT_PANES);
    HeadlessFx.waitUntil("panes", () -> !window.hasTabs().get());
    runElsewhere(open);
    HeadlessFx.waitUntil("made again", () -> workbench.notes().file().equals(Optional.of(file)));
    String made = files.read(file);
    assertFalse(made.isEmpty());
    assertEquals(made + "A quiet time.", text.stripTrailing());
  }

  /** The heading alone is the pale page, and the entry is made at its place in the tree. */
  @Test
  void theNoteOfAWeekInADateTreeIsCreatedByTyping() {
    Path tree = files.write("tree.org", "* 2025\nLast year.\n");
    open(DAYS + "[notes.weekly]\nmode = \"datetree\"\ndatetree_file = \"tree.org\"\n");
    run(CommandId.SHOW_JOURNAL_WEEK);
    assertTrue(fx(() -> page().pane().isDraft()));
    assertTrue(says("2026-W49"));
    assertFalse(says("Last year."));
    assertEquals("* 2025\nLast year.\n", files.read(tree));
    HeadlessFx.run(page().pane()::focusPage);
    write("Snow.");
    awaitWriting();
    HeadlessFx.waitUntil("saved", () -> files.read(tree).contains("Snow."));
    assertEquals(
        "* 2025\nLast year.\n* 2026\n** 2026-W49\nSnow.", files.read(tree).stripTrailing());
  }

  /** Without waiting for the page of the Journal, which is not there. */
  private void runElsewhere(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  /** It is a step of the history, and nothing is made before something is written. */
  @ParameterizedTest
  @CsvSource({
    "WEEK, Week 49, 2026-W49, OPEN_WEEKLY_NOTE",
    "MONTH, December, 2026-12, OPEN_MONTHLY_NOTE",
    "YEAR, 2026, 2026, OPEN_YEARLY_NOTE"
  })
  void theCommandOfTheNoteGoesToItsLevel(
      JournalLevel level, String title, String name, CommandId open) throws Exception {
    writeDays();
    Files.createDirectories(files.root().resolve("periods"));
    open(DAYS + ON);
    HeadlessFx.run(() -> workbench.showPeriod(NotePeriod.MONTH, LocalDate.of(2026, 10, 14)));
    assertAt(JournalLevel.MONTH, "October");
    run(open);
    assertAt(level, title);
    assertTrue(fx(() -> page().pane().isDraft()));
    assertFalse(fx(() -> workbench.notes().isOpen()));
    Path file = files.root().resolve("periods/" + name + ".org");
    assertFalse(Files.exists(file));
    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.MONTH, "October");
    run(open);
    write("Snow.");
    awaitWriting();
    HeadlessFx.waitUntil("saved", () -> Files.exists(file) && files.read(file).contains("Snow."));
    assertAt(level, title);
  }

  /** The links with the note of a day in the Agenda lead there as well. */
  @Test
  void theLinkOfTheCalendarGoesToTheLevel() {
    writeDays();
    writePeriods();
    open(DAYS + ON);
    runElsewhere(CommandId.SHOW_YEAR);
    HeadlessFx.waitUntil(
        "link",
        () ->
            workbench.calendarNote().links().stream()
                .anyMatch(link -> link.getText().equals("2026")));
    HeadlessFx.run(() ->
        workbench.calendarNote().links().stream()
            .filter(link -> link.getText().equals("2026"))
            .findFirst()
            .orElseThrow()
            .fire());
    assertAt(JournalLevel.YEAR, "2026");
    assertTrue(says("The year of the house."));
    assertFalse(fx(() -> workbench.notes().isOpen()));
  }

  /** On a Sunday of such weeks the week has the note of the next ISO week. */
  @Test
  void theNoteOfTheIsoWeekOfTodayIsOpenedWhereWeeksStartOnSunday() {
    files.today = LocalDate.of(2026, 12, 6);
    files.clock = new SettableClock("2026-12-06T11:26:00", ZoneOffset.UTC);
    writePeriods();
    open(DAYS + ON + "[agenda]\nweek_start = \"sunday\"\n");
    run(CommandId.OPEN_WEEKLY_NOTE);
    assertAt(JournalLevel.WEEK, "Week 49");
    assertTrue(says("The week of the lanterns"));
  }

  @Test
  void theNoteIsReadWithTheDaysOfThePeriodUnderIt() {
    writeDays();
    writePeriods();
    open(DAYS + ON);
    run(CommandId.SHOW_JOURNAL_WEEK);
    assertTrue(says("The week of the lanterns"));
    assertTrue(says("Snow on the hill."));
    assertEquals(
        List.of(TODAY, TODAY.minusDays(1), TODAY.minusDays(2)),
        fx(() -> days().datesProperty().get()));
    run(CommandId.SHOW_JOURNAL_MONTH);
    assertTrue(says("A quiet month"));
    assertEquals(2, fx(() -> days().datesProperty().get().size()));
    run(CommandId.SHOW_JOURNAL_YEAR);
    assertTrue(says("The year of the house."));
    assertEquals(4, fx(() -> days().datesProperty().get().size()));
  }

  private DayStream days() {
    return (DayStream) page().lookup(".period-days .day-stream");
  }

  // --- To go about --------------------------------------------------------------------

  @Test
  void previousNextAndTodayGoByThePeriod() {
    writeDays();
    open(DAYS);
    run(CommandId.SHOW_JOURNAL_WEEK);
    assertTrue(current().contains("Week 49, 30 November to 6 December 2026"), current());
    run(CommandId.GO_FORWARD);
    assertAt(JournalLevel.WEEK, "Week 50");
    run(CommandId.GO_BACK);
    run(CommandId.GO_BACK);
    assertAt(JournalLevel.WEEK, "Week 48");
    run(CommandId.GO_TODAY);
    assertAt(JournalLevel.WEEK, "Week 49");
    run(CommandId.SHOW_JOURNAL_MONTH);
    assertAt(JournalLevel.MONTH, "December");
    run(CommandId.GO_FORWARD);
    assertAt(JournalLevel.MONTH, "January");
    assertEquals("2027", text(".period-detail"));
    run(CommandId.SHOW_JOURNAL_YEAR);
    assertAt(JournalLevel.YEAR, "2027");
    run(CommandId.GO_BACK);
    assertAt(JournalLevel.YEAR, "2026");
    // A date is shown at the level where one is.
    HeadlessFx.run(() -> workbench.showPeriod(NotePeriod.WEEK, LocalDate.of(2026, 10, 14)));
    assertAt(JournalLevel.WEEK, "Week 42");
  }

  @Test
  void aDayOfTheSmallMonthIsShownInItsWeek() {
    writeDays();
    open(DAYS);
    run(CommandId.SHOW_JOURNAL_WEEK);
    run(CommandId.SHOW_SMALL_MONTH);
    HeadlessFx.waitUntil("small month", () -> workbench.smallMonth().isPresent());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        scene,
        () ->
            workbench.smallMonth().orElseThrow().lookupAll(".month-day").stream()
                .filter(node -> node.getAccessibleText().contains("16 December"))
                .findFirst()
                .orElseThrow());
    assertAt(JournalLevel.WEEK, "Week 51");
  }

  /** The note is that of the ISO week, which is another one if the weeks start on Sunday. */
  @ParameterizedTest
  @CsvSource({"monday, false", "sunday, true"})
  void aWeekFromSundaySaysOfWhichWeekTheNoteIs(String weekStart, boolean said) {
    writeDays();
    writePeriods();
    open(DAYS + ON + "[agenda]\nweek_start = \"" + weekStart + "\"\n");
    run(CommandId.SHOW_JOURNAL_WEEK);
    assertTrue(says("The week of the lanterns"));
    assertEquals(said, says("The note is that of week 49 from Monday to Sunday."));
  }

  @Test
  void aRowGoesOneLevelDownAndBackReturns() {
    writeDays();
    open(DAYS);
    run(CommandId.SHOW_JOURNAL_YEAR);
    HeadlessFx.click(scene, () -> rows().get(9));
    assertAt(JournalLevel.MONTH, "October");
    HeadlessFx.click(scene, () -> rows().get(2));
    assertAt(JournalLevel.WEEK, "Week 42");
    HeadlessFx.click(scene, () -> rows().get(2));
    assertAt(JournalLevel.DAY, "2026-10-14");
    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.WEEK, "Week 42");
    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.MONTH, "October");
    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.YEAR, "2026");
    run(CommandId.PLACE_FORWARD);
    assertAt(JournalLevel.MONTH, "October");
  }

  @Test
  void theKeyboardAloneIsEnough() {
    writeDays();
    writePeriods();
    open(DAYS + ON);
    run(CommandId.SHOW_JOURNAL_YEAR);
    assertTrue(fx(() -> page().lookup(".period-rows").isFocused()), "the rows have the keyboard");
    assertTrue(focusedRow().contains("December"), focusedRow());
    HeadlessFx.type(KeyCode.HOME);
    assertTrue(focusedRow().contains("January"), focusedRow());
    HeadlessFx.type(KeyCode.END);
    HeadlessFx.type(KeyCode.ENTER);
    assertAt(JournalLevel.MONTH, "December");
    assertTrue(focusedRow().contains("Week 49"), focusedRow());
    HeadlessFx.type(KeyCode.ENTER);
    assertAt(JournalLevel.WEEK, "Week 49");
    HeadlessFx.type(KeyCode.UP);
    // The note, then the days under it.
    List<String> styles = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      HeadlessFx.type(KeyCode.TAB);
      styles.add(
          fx(() -> {
            Node node = scene.getFocusOwner();
            while (node != null
                && !node.getStyleClass().contains("period-days")
                && node != page().pane()) {
              node = node.getParent();
            }
            return node == null ? "" : node == page().pane() ? "note" : "days";
          }));
    }
    assertTrue(styles.indexOf("note") >= 0, styles.toString());
    assertTrue(styles.indexOf("days") > styles.indexOf("note"), styles.toString());
    // The row.
    HeadlessFx.run(() -> page().lookup(".week-day:selected").requestFocus());
    HeadlessFx.type(KeyCode.RIGHT);
    assertAt(JournalLevel.WEEK, "Week 50");
  }

  private String focusedRow() {
    return fx(() ->
        page().lookup(".period-rows").queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM)
                instanceof Node node
            ? node.getAccessibleText()
            : "");
  }

  @ParameterizedTest
  @ValueSource(strings = {"Week", "Month", "Year"})
  void theLevelSurvivesARestart(String name) {
    writeDays();
    open(DAYS);
    HeadlessFx.click(
        scene,
        () ->
            page().lookupAll(".toggle-button").stream()
                .filter(node -> node instanceof ToggleButton one && one.getText().equals(name))
                .findFirst()
                .orElseThrow());
    awaitPage();
    JournalLevel level = JournalLevel.valueOf(name.toUpperCase(Locale.ROOT));
    assertEquals(level, fx(() -> page().level()));
    WindowState left = fx(() -> window.state());
    assertEquals(level.word(), left.journal().level());
    HeadlessFx.run(window.stage()::hide);
    HeadlessFx.run(() -> window = null);

    show(1000, left);
    awaitPage();
    assertEquals(level, fx(() -> page().level()));
    assertTrue(fx(() -> page().period().isPresent()));
    run(CommandId.SHOW_JOURNAL_DAY);
    assertAt(JournalLevel.DAY, TODAY.toString());
  }

  // --- A whole year -------------------------------------------------------------------

  @Test
  void aYearOfNotesIsShownInTime() {
    for (LocalDate day = LocalDate.of(2026, 1, 1); day.getYear() == 2026; day = day.plusDays(1)) {
      day(
          day.toString(),
          1 + day.getDayOfYear() % 5,
          "7:15",
          "grey",
          "Some words of a day. ".repeat(day.getDayOfYear() % 17) + "\n- [ ] A box\n");
    }
    open(DAYS + PROPERTIES);
    List<Double> millis = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      HeadlessFx.run(window.commands().get(CommandId.SHOW_JOURNAL_DAY)::run);
      awaitPage();
      int year = i % 2 == 0 ? 2026 : 2025;
      long start = System.nanoTime();
      HeadlessFx.run(() -> workbench.showPeriod(NotePeriod.YEAR, LocalDate.of(year, 6, 1)));
      HeadlessFx.waitUntil("year", () -> page().isReady() && page().period().isPresent());
      if (year == 2026) {
        millis.add((System.nanoTime() - start) / 1e6);
      }
    }
    HeadlessFx.run(() -> workbench.showPeriod(NotePeriod.YEAR, TODAY));
    awaitPage();
    Measures measures = new Measures("journal-year");
    measures.addMillis("a year of 365 notes", millis);
    measures.add("nodes", fx(() -> EntryWindow.all(page()).count()));
    measures.write();
    assertEquals(365, fx(() -> days().datesProperty().get().size()));
    assertTrue(millis.stream().sorted().toList().get(1) < 1_000, millis.toString());
    assertTrue(fx(() -> days().lookupAll(".stream-day").size()) < 12);
  }

  // --- Screen readers, and what is to be looked at -------------------------------------

  @ParameterizedTest
  @EnumSource(NotePeriod.class)
  void thePeriodsHaveTheirNamesTheirKeysAndTheirContrast(NotePeriod kind) {
    writeDays();
    writePeriods();
    open(DAYS + PROPERTIES + ON + HOLIDAY);
    run(command(kind));
    String name = "journal " + kind.word();
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> {
      audit.readNames(name, page());
      audit.readSizes(name, page());
    });
    audit.measure(name, scene, this::page);
    audit.walk(name, scene, this::page);
    AccessibilityBaseline.check("journal-" + kind.word(), audit);
  }

  /** Nothing but its ring and its caret says that a pale page has the keyboard. */
  @ParameterizedTest
  @EnumSource(NotePeriod.class)
  void thePalePageOfAPeriodShowsThatItHasTheKeyboard(NotePeriod kind) {
    open(DAYS + ON);
    run(command(kind));
    assertTrue(fx(() -> page().pane().isDraft()));
    HeadlessFx.run(page().pane()::focusPage);
    HeadlessFx.awaitLayout(scene);
    String name = "pale " + kind.word();
    Snapshots.save(
        "journal-period-" + kind.name().toLowerCase(Locale.ROOT) + "-pale-focused", scene);
    AccessibilityAudit audit = new AccessibilityAudit();
    audit.measure(name, scene, this::page);
    audit.walk(name, scene, this::page);
    AccessibilityBaseline.check("journal-pale-" + kind.word(), audit);
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
    writeDays();
    writePeriods();
    open(DAYS + PROPERTIES + ON + HOLIDAY, width, WindowState.DEFAULT);
    for (NotePeriod kind : NotePeriod.values()) {
      run(command(kind));
      String name = "journal-period-" + kind.name().toLowerCase(Locale.ROOT) + "-full" + end;
      Snapshots.save(name, scene);
      String today =
          fx(() -> ((Labeled) days().lookup(".stream-day:today .stream-day-date")).getText());
      assertTrue(today.startsWith(messages.text("date.today")), today);
    }
    assertEquals(4, fx(() -> days().datesProperty().get().size()));
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void imagesWithoutANote(int width, Language language) {
    messages = Messages.load(language);
    open(DAYS, width, WindowState.DEFAULT);
    run(CommandId.SHOW_JOURNAL_WEEK);
    Snapshots.save(
        "journal-period-week-off-" + width + "-" + language.name().toLowerCase(Locale.ROOT), scene);
    assertTrue(says(messages.text("journal.period.off.weekly")));
    HeadlessFx.run(window.stage()::hide);
    open(DAYS + ON, width, WindowState.DEFAULT);
    run(CommandId.SHOW_JOURNAL_MONTH);
    Snapshots.save(
        "journal-period-month-draft-" + width + "-" + language.name().toLowerCase(Locale.ROOT),
        scene);
    assertTrue(fx(() -> page().pane().isDraft()));
  }
}
