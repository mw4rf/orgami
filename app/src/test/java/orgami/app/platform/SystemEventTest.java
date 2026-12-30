package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

  /** Until there is a native one, nothing is asked of the system. */
  @Test
  void aSystemWithoutCalendarSaysSo() throws Exception {
    assertEquals(State.NOT_AVAILABLE, SystemCalendar.NONE.open(true));
    assertEquals(List.of(), SystemCalendar.NONE.events(DAY, DAY));
  }
}
