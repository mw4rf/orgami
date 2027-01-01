package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.platform.SystemCalendar.State;

class SystemEventTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  private static SystemEvent timed(LocalDateTime start, LocalDateTime end) {
    return SystemEvent.timed("Zqx", start, end, "Zqx", Optional.empty(), Optional.of("Zqx"));
  }

  @Test
  void theDaysThatItTouches() {
    SystemEvent evening = timed(DAY.atTime(22, 0), DAY.plusDays(1).atStartOfDay());
    SystemEvent night = timed(DAY.atTime(22, 0), DAY.plusDays(1).atTime(0, 1));
    SystemEvent moment = timed(DAY.atStartOfDay(), DAY.atStartOfDay());
    SystemEvent whole =
        SystemEvent.allDay("", DAY, DAY.plusDays(1), "", Optional.empty(), Optional.empty());

    assertEquals(DAY, evening.lastDay());
    assertEquals(DAY.plusDays(1), night.lastDay());
    assertEquals(DAY, moment.lastDay());
    assertTrue(moment.isOn(DAY));
    assertEquals(DAY.plusDays(1), whole.lastDay());
    assertFalse(whole.isOn(DAY.plusDays(2)));
  }

  @Test
  void whatTheSystemGivesIsMadeUsable() {
    SystemEvent event =
        SystemEvent.timed(
            " A \n",
            DAY.atTime(9, 0, 30),
            DAY.atTime(8, 0),
            "",
            Optional.empty(),
            Optional.of(" "));

    assertEquals("A", event.title());
    assertEquals(DAY.atTime(9, 0), event.start());
    assertEquals(event.start(), event.end());
    assertEquals(Optional.empty(), event.place());
  }

  @Test
  void itsTextIsNotInItsDescription() {
    assertFalse(timed(DAY.atTime(9, 0), DAY.atTime(10, 0)).toString().contains("Zqx"));
  }

  @Test
  void theCalendarsThatHaveIt() {
    SystemEvent item = timed(DAY.atTime(9, 0), DAY.atTime(10, 0));
    FoundIn other = new FoundIn("Zqx2", Optional.of(" Zqx3 "), Optional.of("#102030"));
    Optional<String> text = Optional.of("Zqx4");

    assertEquals(List.of(), item.also());
    assertEquals(Optional.of("Zqx3"), other.account());
    assertEquals(List.of(new FoundIn("Zqx", Optional.empty(), Optional.empty())), item.calendars());
    SystemEvent both = item.withAlso(List.of(other));
    assertEquals(List.of(other), both.also());
    assertEquals(List.of(item.calendars().getFirst(), other), both.calendars());
    assertNotEquals(item, both);
    assertEquals(item, both.withAlso(List.of()));
    // Each of the others carries it along.
    SystemEvent changed = both.withAccount(text).withNotes(text).withAddress(text);
    assertEquals(List.of(other), changed.also());
    assertEquals(new FoundIn("Zqx", text, Optional.empty()), changed.calendars().getFirst());
    assertFalse(changed.toString().contains("Zqx"));
    assertEquals("FoundIn[]", other.toString());
  }

  @Test
  void aSourceGivesNoOtherCalendar() {
    Optional<String> none = Optional.empty();

    assertEquals(List.of(), SystemEvent.allDay("A", DAY, DAY, "B", none, none).also());
    assertEquals(List.of(), SystemEvent.holiday("A", DAY, "B").also());
    assertEquals(
        List.of(),
        new SystemEvent("A", DAY.atStartOfDay(), DAY.atStartOfDay(), false, "B", none, none, false)
            .also());
    assertEquals(
        List.of(),
        new SystemEvent(
                "A",
                DAY.atStartOfDay(),
                DAY.atStartOfDay(),
                false,
                "B",
                none,
                none,
                false,
                none,
                none,
                none)
            .also());
  }

  /** Until there is a native one, nothing is asked of the system. */
  @Test
  void aSystemWithoutCalendarSaysSo() throws Exception {
    assertEquals(State.NOT_AVAILABLE, SystemCalendar.NONE.open(true));
    assertEquals(List.of(), SystemCalendar.NONE.events(DAY, DAY));
  }
}
