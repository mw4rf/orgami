package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.GridDay;
import orgami.app.calendar.HoursView;
import orgami.app.calendar.TimeGridView;
import orgami.app.calendar.WeekLineView;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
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
}
