package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.calendar.layout.LayoutLimits;
import orgami.app.calendar.layout.Placement;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DayReminders;
import orgami.app.model.EventSource;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.testing.FakeEventSource;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.CalendarEntries.Detail;

/** The reminders of the system among the entries and the events of a time grid. */
class TimeGridModelTest {
  private static final LocalDate TODAY = MONDAY.plusDays(2);
  private static final Messages MESSAGES = Messages.load(Language.ENGLISH);
  private static final String ENTRIES =
      "* Walk\n" + stamp(TODAY, "09:00-10:00") + "\n* Shop\n" + stamp(TODAY, "") + "\n";

  private final FakeEventSource source = new FakeEventSource();

  private TimeGridModel grid(DayReminders.Rule rule) {
    return grid(rule, CalendarEntries.DEFAULTS, MESSAGES);
  }

  private TimeGridModel grid(DayReminders.Rule rule, CalendarEntries look, Messages messages) {
    LocalDate last = MONDAY.plusDays(6);
    return new SystemReminderItems(source, MONDAY, last, TODAY, rule, messages, look)
        .in(
            new SystemEventItems(source.between(MONDAY, last), messages, look)
                .in(SampleGrid.model(ENTRIES, MONDAY, 7, TODAY)));
  }

  private static List<String> strip(TimeGridModel grid, int day) {
    return grid.days().get(day).allDay().stream().map(GridItem::title).toList();
  }

  private static List<String> hours(TimeGridModel grid, int day) {
    return grid.days().get(day).timed().stream().map(shown -> shown.key().title()).toList();
  }

  private static SystemReminder at(String title, LocalDate day, int hour, int minute) {
    return SystemReminder.at(title, day.atTime(hour, minute), "Errands");
  }

  @Test
  void withoutRemindersTheModelIsTheSame() {
    TimeGridModel model = SampleGrid.model(ENTRIES, MONDAY, 7, TODAY);
    for (EventSource none : List.of(source, EventSource.NONE)) {
      assertSame(
          model,
          new SystemReminderItems(
                  none,
                  MONDAY,
                  MONDAY.plusDays(6),
                  TODAY,
                  DayReminders.Rule.DEFAULT,
                  MESSAGES,
                  CalendarEntries.DEFAULTS)
              .in(model));
    }
  }

  @Test
  void oneWithATimeIsInTheHoursAndTheOthersAreAfterTheWholeDays() {
    source
        .with(SystemEvent.allDay("Fair", TODAY, TODAY, "Town", Optional.empty(), Optional.empty()))
        .with(
            SystemReminder.onDay("Bread", TODAY, "Errands"),
            at("Call", TODAY, 9, 30),
            at("Late call", MONDAY, 18, 0),
            SystemReminder.onDay("Later", TODAY.plusDays(1), "Errands"),
            SystemReminder.undated("Some day", "Errands"));
    TimeGridModel grid = grid(DayReminders.Rule.DEFAULT);

    assertEquals(List.of("Walk", "Call"), hours(grid, 2));
    TimedOccurrence<GridItem> flag = grid.days().get(2).timed().getLast();
    assertEquals(TODAY.atTime(LocalTime.of(9, 30)), flag.start());
    assertEquals(Optional.of(flag.start()), flag.end(), "it takes no time");
    assertEquals(List.of("Shop", "Fair", "Bread", "Late call"), strip(grid, 2));
    GridItem late = grid.days().get(2).allDay().getLast();
    assertTrue(late.isLate());
    assertEquals("2 days ago", late.time());
    // It is on the day it was due too.
    assertEquals(List.of("Late call"), hours(grid, 0));
    assertEquals(List.of("Later"), strip(grid, 3));
    assertEquals(List.of(), grid.days().get(2).deadlines());
  }

  @Test
  void aFlagIsBesideWhatOverlapsIt() {
    source.with(at("Call", TODAY, 9, 30), at("Lunch", TODAY, 12, 0));
    DayArrangement day =
        DayArrangement.of(
            grid(DayReminders.Rule.DEFAULT).days().get(2), new LayoutLimits(60, 20, 8), 4);

    List<Placement<GridItem>> placed = day.timed().placements();
    assertEquals(
        List.of("Walk 540-600 0/2", "Call 570-590 1/2", "Lunch 720-740 0/1"),
        placed.stream()
            .map(one ->
                one.part().key().title()
                    + " "
                    + one.from()
                    + "-"
                    + one.to()
                    + " "
                    + one.column()
                    + "/"
                    + one.columns())
            .toList());
  }

  @Test
  void theRuleSaysWhichAreShown() {
    source.with(
        SystemReminder.onDay("Done", TODAY, "Errands").withDone(Optional.of(TODAY)),
        SystemReminder.onDay("Old", TODAY.minusDays(20), "Errands"),
        SystemReminder.onDay("Older", TODAY.minusDays(31), "Errands"));
    assertEquals(List.of("Shop", "Old"), strip(grid(DayReminders.Rule.DEFAULT), 2));
    assertEquals(List.of("Shop", "Done"), strip(grid(new DayReminders.Rule(true, 0)), 2));
    assertEquals(
        List.of("Shop", "Done", "Old", "Older"), strip(grid(new DayReminders.Rule(true, 31)), 2));
  }

  @Test
  void itIsNoEntry() {
    source.with(at("Call", TODAY, 9, 30));
    TimeGridModel grid = grid(DayReminders.Rule.DEFAULT);
    GridItem flag = grid.days().get(2).timed().getLast().key();

    assertEquals(Optional.empty(), flag.entry());
    assertEquals(Optional.empty(), flag.event());
    assertEquals(2, grid.reasons().size());
    assertEquals(List.of(), grid.events());
    // A filter of the entries leaves it where it is.
    assertEquals(List.of("Call"), hours(grid.only(_ -> false), 2));
    assertFalse(flag.toString().contains("Call"));
    GridCursor cursor = GridCursor.on(TODAY, flag);
    assertEquals(Optional.empty(), cursor.row());
    assertEquals(Optional.empty(), cursor.reason());
    assertEquals(Optional.empty(), cursor.entry());
  }

  @Test
  void theKindsAreCountedApart() {
    source
        .with(SystemEvent.allDay("Fair", TODAY, TODAY, "Town", Optional.empty(), Optional.empty()))
        .with(at("Call", TODAY, 9, 30), at("Lunch", TODAY, 12, 0));
    TimeGridModel grid = grid(DayReminders.Rule.DEFAULT);
    assertEquals(
        "2 entries, 1 system event, 2 system reminders",
        SystemEventItems.count(grid.days().get(2).items(), MESSAGES));
    assertEquals("no entries", SystemEventItems.count(grid.days().get(5).items(), MESSAGES));
  }

  @Test
  void aScreenReaderHearsWhoseItIs() {
    source.with(at("Call", TODAY, 9, 30), at("Late", MONDAY, 18, 0), at("", TODAY, 10, 0));
    DayReminders.Rule rule = DayReminders.Rule.DEFAULT;
    List<GridItem> english =
        grid(rule, CalendarEntries.DEFAULTS, MESSAGES).days().get(2).items().toList();
    assertEquals(
        "Call, Wednesday 4 March 2026 9:30, reminder of the system, list “Errands”,"
            + " not in your files",
        described(english, "Call"));
    assertEquals(
        "Late, Monday 2 March 2026 18:00, overdue, reminder of the system, list “Errands”,"
            + " not in your files",
        described(english, "Late"));
    assertTrue(english.stream().anyMatch(item -> item.title().equals("Untitled system reminder")));
    List<GridItem> french =
        grid(rule, CalendarEntries.DEFAULTS, Messages.load(Language.FRENCH))
            .days()
            .get(2)
            .items()
            .toList();
    assertTrue(
        described(french, "Late")
            .endsWith(
                "en retard, rappel du système, liste «\u00a0Errands\u00a0», absent de vos"
                    + " fichiers"));
  }

  private static String described(List<GridItem> items, String title) {
    return items.stream()
        .filter(item -> item.title().equals(title))
        .findFirst()
        .orElseThrow()
        .description();
  }

  @Test
  void aTimeIsHiddenAsThatOfAnEntryAndALatenessIsNot() {
    source.with(at("Call", TODAY, 9, 30), at("Late", MONDAY, 18, 0));
    CalendarEntries look =
        SampleMonth.preferences("calendar.entries.show = []").calendar().entries();
    assertFalse(look.shows(Detail.TIME));
    GridDay day = grid(DayReminders.Rule.DEFAULT, look, MESSAGES).days().get(2);
    assertEquals("", day.timed().getLast().key().shownTime());
    assertEquals("2 days ago", day.allDay().getLast().shownTime().toLowerCase(Locale.ROOT));
  }
}
