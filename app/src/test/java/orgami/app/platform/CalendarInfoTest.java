package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;

/** Calendars, and what M16 adds to an event of one. */
class CalendarInfoTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);

  @Test
  void itsDescriptionSaysItsKindAndOriginOnly() {
    Optional<String> text = Optional.of("Zqx");

    assertEquals(
        "CalendarInfo[kind=REMINDERS, origin=FILE]",
        new CalendarInfo("Zqx", text, text, Kind.REMINDERS, Origin.FILE).toString());
  }

  /** An event and its calendar have the same account whatever spaces the system gives. */
  @Test
  void anAccountIsTheSameInAnEventAndInItsCalendar() {
    for (Optional<String> given : List.of(Optional.of(" A "), Optional.of(" "))) {
      CalendarInfo calendar =
          new CalendarInfo("B", given, Optional.empty(), Kind.EVENTS, Origin.SYSTEM);

      assertEquals(given.map(String::strip).filter("A"::equals), calendar.account());
      assertEquals(calendar.account(), event().withAccount(given).account());
    }
  }

  @Test
  void anEventHasNotesAndAnAddress() {
    SystemEvent plain = event();
    SystemEvent full =
        plain
            .withAccount(Optional.of("Zqx"))
            .withNotes(Optional.of(" Zqx\n"))
            .withAddress(Optional.of("Zqx "));

    assertEquals(Optional.empty(), plain.account());
    assertEquals(Optional.empty(), plain.notes());
    assertEquals(Optional.empty(), plain.address());
    assertEquals(Optional.of("Zqx"), full.account());
    assertEquals(Optional.of("Zqx"), full.notes());
    assertEquals(Optional.of("Zqx"), full.address());
    assertEquals(plain.place(), full.place());
    assertEquals(
        plain,
        full.withAccount(Optional.empty())
            .withNotes(Optional.of(""))
            .withAddress(Optional.of(" ")));
    assertFalse(full.toString().contains("Zqx"));
  }

  @Test
  void aSystemWithoutCalendarHasNone() {
    assertEquals(List.of(), SystemCalendar.NONE.calendars());
  }

  private static SystemEvent event() {
    return SystemEvent.allDay("C", DAY, DAY, "B", Optional.empty(), Optional.of("D"));
  }
}
