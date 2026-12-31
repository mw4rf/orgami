package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Pane;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.calendar.GridDay;
import orgami.app.calendar.HoursView;
import orgami.app.calendar.Period;
import orgami.app.calendar.TimeGridView;
import orgami.app.calendar.TimelinePeriod;
import orgami.app.calendar.WeekLineView;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/**
 * What the keys of {@code [calendar]} change in the window, at once when the file of the
 * preferences changes. The day is Thursday 29 February 2024, at 14:05.
 */
@ExtendWith(HeadlessFx.class)
class CalendarPreferencesTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String WALK = "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n* TODO Read\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private EntryWindow at;

  /** Of a window that starts without the help of {@link EntryWindow}. */
  private Session session;

  private MainWindow window;
  private Workbench workbench;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = TODAY;
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void open(String settings) {
    at = EntryWindow.of(files, Messages.load(Language.ENGLISH), WALK, settings);
  }

  private void open(String text, String settings) {
    at = EntryWindow.of(files, Messages.load(Language.ENGLISH), text, settings);
  }

  /** Closes the window and opens it again, another day or the same. */
  private void openAgain(LocalDate today) {
    WindowState last = fx(at.window::state);
    HeadlessFx.run(at.window.stage()::hide);
    files.today = today;
    start(last);
  }

  private void start(WindowState state) {
    session = files.session(Optional.empty());
    Messages messages = Messages.load(Language.ENGLISH);
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              files.layout.map(InterfacePreferences.DEFAULTS::with).orElseThrow(),
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    session.start();
    TestWorkspace.await(session, now -> now.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(window.stage().getScene());
  }

  /** Writes the files and the preferences, and starts without a window before. */
  private void begin(String settings) {
    files.write("a.org", WALK);
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    start(WindowState.DEFAULT);
  }

  private void awaitKind(Period.Kind kind) {
    HeadlessFx.waitUntil(
        kind + "",
        () ->
            workbench.calendar().node().getScene() != null
                && workbench.calendar().kind() == kind
                && workbench.calendar().statusProperty().get() == CalendarPage.Status.READY);
  }

  private void change(String settings) {
    files.preferences(
        settings
            + "\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
    at.session.refresh();
  }

  private CalendarPage calendar() {
    return at.workbench.calendar();
  }

  private void show(CommandId view) {
    at.run(view);
    awaitCalendar();
  }

  private void awaitCalendar() {
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void awaitDays(LocalDate first, int count) {
    List<LocalDate> expected = first.datesUntil(first.plusDays(count)).toList();
    HeadlessFx.waitUntil("days from " + first, () -> days().equals(expected));
    awaitCalendar();
  }

  private List<LocalDate> days() {
    return fx(() ->
        calendar().hours().orElseThrow().modelProperty().get().days().stream()
            .map(GridDay::date)
            .toList());
  }

  private Class<? extends HoursView> inSight() {
    return fx(() ->
        ((Pane) calendar().node()).getChildren().getFirst() instanceof HoursView view
            ? view.getClass()
            : HoursView.class);
  }

  private void awaitView(Class<? extends HoursView> view) {
    HeadlessFx.waitUntil(view.getSimpleName(), () -> inSight().equals(view));
    awaitCalendar();
  }

  // --- [calendar.hours] ------------------------------------------------------

  @Test
  void theDayOfTheJournalHasItsLineOfNowOrNot() {
    files.layout = Optional.of(Layout.JOURNAL);
    open("");
    at.run(CommandId.SHOW_JOURNAL);
    HeadlessFx.waitUntil("line of now", () -> isInSight(".day-now"));

    change("calendar.hours.show_now = false");
    HeadlessFx.waitUntil("no line of now", () -> !isInSight(".day-now"));
    // The entries of the day are there all the same.
    assertTrue(isInSight(".day-column-number"));
  }

  private boolean isInSight(String selector) {
    return fx(
        () -> at.scene.getRoot().lookupAll(selector).stream().anyMatch(EntryWindow::isInSight));
  }

  // --- [calendar.week] -------------------------------------------------------

  @Test
  void aWeekHasColumnsOrLinesWhateverTheLayout() {
    open("");
    show(CommandId.SHOW_WEEK);
    awaitView(TimeGridView.class);

    change("calendar.week.style = \"lines\"");
    awaitView(WeekLineView.class);
    Snapshots.save("calendar-week-style-lines", at.scene);
    // The other days keep their columns.
    show(CommandId.SHOW_THREE_DAYS);
    awaitView(TimeGridView.class);

    show(CommandId.SHOW_WEEK);
    change("");
    awaitView(TimeGridView.class);
  }

  @Test
  void theWeekOfTheJournalCanHaveColumns() {
    files.layout = Optional.of(Layout.JOURNAL);
    open("");
    show(CommandId.SHOW_WEEK);
    awaitView(WeekLineView.class);

    change("calendar.week.style = \"columns\"");
    awaitView(TimeGridView.class);
    Snapshots.save("calendar-week-style-columns", at.scene);
  }

  @Test
  void aWeekStartsOnTheDayWantedOrOnThatOfToday() {
    open("");
    show(CommandId.SHOW_WEEK);
    awaitDays(LocalDate.of(2024, 2, 26), 7);

    change("calendar.week.starts_on = \"today\"");
    awaitDays(TODAY, 7);
    at.run(CommandId.GO_BACK);
    awaitDays(TODAY.minusDays(7), 7);
    at.run(CommandId.GO_FORWARD);
    at.run(CommandId.GO_FORWARD);
    awaitDays(TODAY.plusDays(7), 7);
  }

  // --- [calendar] ------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "day, DAY",
    "days, THREE_DAYS",
    "week, WEEK",
    "month, MONTH",
    "year, YEAR",
    "list, LIST"
  })
  void aWindowWithoutAPastStartsWithTheViewWanted(String word, Period.Kind kind) {
    // It says more than the span, which the calendar follows as well.
    begin("agenda.default_span = \"day\"\ncalendar.default_view = \"" + word + "\"");
    awaitKind(kind);
    assertEquals(TODAY, fx(() -> workbench.calendar().date()));
  }

  @ParameterizedTest
  @CsvSource({"'', WEEK", "calendar.default_view = \"month\", MONTH"})
  void theTabOfTheAgendaHasTheViewWantedAtFirst(String settings, Period.Kind kind) {
    files.layout = Optional.of(Layout.JOURNAL);
    begin(settings);
    HeadlessFx.waitUntil("journal", () -> EntryWindow.isInSight(workbench.journalView()));
    HeadlessFx.run(window.commands().get(CommandId.SHOW_AGENDA)::run);
    awaitKind(kind);
  }

  @ParameterizedTest
  @CsvSource({
    "same-day, 0, 7",
    "same-day, 1, 1",
    "today, 0, 0",
    "today, 1, 1",
    "last, 0, 7",
    "last, 1, 7"
  })
  void theCalendarComesBackOnTheDateWanted(String word, int daysLater, int expected) {
    open("calendar.reopen_at = \"" + word + "\"");
    show(CommandId.SHOW_WEEK);
    at.run(CommandId.GO_FORWARD);
    awaitDays(LocalDate.of(2024, 3, 4), 7);

    openAgain(TODAY.plusDays(daysLater));
    awaitKind(Period.Kind.WEEK);
    assertEquals(TODAY.plusDays(expected), fx(() -> workbench.calendar().date()));
  }

  @Test
  void someDaysAreAsManyAsWantedAndTheCommandSaysIt() {
    open("");
    show(CommandId.SHOW_THREE_DAYS);
    awaitDays(TODAY, 3);
    assertEquals("Show Three Days", title(CommandId.SHOW_THREE_DAYS));

    change("calendar.days_count = 5");
    awaitDays(TODAY, 5);
    assertEquals("Show 5 Days", title(CommandId.SHOW_THREE_DAYS));
    assertEquals("29 Feb – 4 Mar 2024", viewTitle());
    Snapshots.save("calendar-days-count", at.scene);
    at.run(CommandId.GO_FORWARD);
    awaitDays(TODAY.plusDays(5), 5);

    // The user is on a day that fewer days have not: it stays.
    on(() -> calendar().grid().goTo(TODAY.plusDays(9)));
    change("calendar.days_count = 2");
    awaitDays(TODAY.plusDays(9), 2);

    change("");
    awaitDays(TODAY.plusDays(9), 3);
    assertEquals("Show Three Days", title(CommandId.SHOW_THREE_DAYS));
  }

  private String title(CommandId id) {
    return fx(() -> at.window.commands().get(id).title());
  }

  private String viewTitle() {
    return fx(() -> ((Labeled) at.scene.lookup(".view-title")).getText());
  }

  private void on(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(at.scene);
  }

  @Test
  void theColumnBesideTheCalendarHasTheEntriesWanted() {
    open("");
    show(CommandId.SHOW_WEEK);
    at.run(CommandId.TOGGLE_ENTRIES_COLUMN);
    awaitColumn("Not Scheduled", List.of("Walk", "Read"));

    change("calendar.plan_query = \"read\"");
    awaitColumn("To Plan", List.of("Read"));
    Snapshots.save("calendar-plan-query", at.scene);
    change("");
    awaitColumn("Not Scheduled", List.of("Walk", "Read"));
  }

  private void awaitColumn(String name, List<String> titles) {
    HeadlessFx.waitUntil(
        name,
        () ->
            EntryWindow.all(at.scene.getRoot().lookup(".entries-column"))
                    .anyMatch(node -> node instanceof Labeled text && name.equals(text.getText()))
                && EntryWindow.all(at.scene.getRoot().lookup(".entries-column"))
                    .filter(AgendaListView.class::isInstance)
                    .map(AgendaListView.class::cast)
                    .flatMap(list -> list.listProperty().get().items().stream())
                    .filter(EntryRow.class::isInstance)
                    .map(row -> ((EntryRow) row).plainTitle())
                    .toList()
                    .equals(titles));
    HeadlessFx.awaitLayout(at.scene);
  }

  @Test
  void theLineOfTheNoteIsThereOrNot() {
    open("");
    show(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil("note", () -> EntryWindow.isInSight(at.workbench.calendarNote()));

    change("calendar.note_line = false");
    HeadlessFx.waitUntil("no note", () -> !EntryWindow.isInSight(at.workbench.calendarNote()));
    Snapshots.save("calendar-note-line", at.scene);
    // The page of the note is another thing.
    assertFalse(fx(() -> at.window.commands().get(CommandId.SHOW_DAY_NOTE).disabled().get()));
  }

  // --- [calendar.list] and [calendar.year] -------------------------------------

  @Test
  void theListAsksForAsManyDaysAsWanted() {
    open("");
    show(CommandId.SHOW_LIST);
    awaitPeriod(TODAY.minusDays(60), TODAY.plusDays(60));

    change("calendar.list.days = 100");
    awaitPeriod(TODAY.minusDays(100), TODAY.plusDays(100));
    assertEquals(TODAY, fx(() -> calendar().date()));
  }

  private void awaitPeriod(LocalDate first, LocalDate last) {
    HeadlessFx.waitUntil(
        "days",
        () -> {
          TimelinePeriod now = calendar().timeline().modelProperty().get().period();
          // It may have gone on by itself, where there is room for more.
          return !now.first().isAfter(first)
              && !now.last().isBefore(last)
              && (now.first().toEpochDay() - TODAY.toEpochDay())
                      % (first.toEpochDay() - TODAY.toEpochDay())
                  == 0;
        });
  }

  @ParameterizedTest
  @CsvSource({"'', DAY", "day, DAY", "week, WEEK", "month, MONTH"})
  void aDayOfTheYearOpensTheViewWanted(String word, Period.Kind kind) {
    open(word.isEmpty() ? "" : "calendar.year.click_opens = \"" + word + "\"");
    show(CommandId.SHOW_YEAR);
    on(() -> calendar().year().goTo(LocalDate.of(2024, 6, 12)));
    on(calendar().year()::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("view", () -> calendar().kind() == kind);
    awaitCalendar();
    assertEquals(LocalDate.of(2024, 6, 12), fx(() -> calendar().date()));
  }
}
