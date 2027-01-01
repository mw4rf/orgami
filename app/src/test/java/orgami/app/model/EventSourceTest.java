package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.testing.FakeEventSource;

class EventSourceTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  private static final SystemEvent EVENT =
      SystemEvent.allDay("A", DAY, DAY, "B", Optional.empty(), Optional.empty());

  @Test
  void aSourceOfEventsHasNothingElse() {
    EventSource source = (_, _) -> List.of(EVENT);

    assertEquals(List.of(EVENT), source.between(DAY, DAY));
    assertEquals(List.of(), source.reminders(DAY, DAY));
    assertEquals(List.of(), source.allReminders());
    assertEquals(List.of(), source.calendars());
  }

  /** What the tests of the pages rest on. */
  @Test
  void theFakeGivesWhatIsOnTheDays() {
    SystemReminder before = SystemReminder.onDay("A", DAY.minusDays(1), "B");
    SystemReminder first = SystemReminder.at("A", DAY.atTime(9, 0), "B");
    SystemReminder last = SystemReminder.onDay("A", DAY.plusDays(1), "B");
    SystemReminder undated = SystemReminder.undated("A", "B");
    CalendarInfo calendar =
        new CalendarInfo("B", Optional.empty(), Optional.empty(), Kind.REMINDERS, Origin.FILE);
    FakeEventSource source =
        new FakeEventSource().with(EVENT).with(before, first, last, undated).with(calendar);

    assertEquals(List.of(EVENT), source.between(DAY, DAY.plusDays(1)));
    assertEquals(List.of(), source.between(DAY.plusDays(1), DAY.plusDays(1)));
    assertEquals(List.of(first, last), source.reminders(DAY, DAY.plusDays(1)));
    assertEquals(List.of(before, first, last, undated), source.allReminders());
    assertEquals(List.of(calendar), source.calendars());

    source.clear();
    assertEquals(List.of(), source.allReminders());
  }
}
