package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;

import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.app.calendar.DayArrangement.Stop;
import orgami.app.calendar.layout.LayoutLimits;

class DayArrangementTest {
  private static final LayoutLimits TWO_COLUMNS = new LayoutLimits(60, 20, 2);

  private static GridDay day(String text) {
    return SampleGrid.model(text, MONDAY, 1).days().getFirst();
  }

  private static String entry(String title, String planning, String time) {
    return "* " + title + "\n" + planning + stamp(MONDAY, time) + "\n";
  }

  private static String text(Stop stop) {
    return stop.place()
        + " "
        + stop.at()
        + (stop.more() ? " +" + stop.items().size() : " " + stop.first().row().plainTitle());
  }

  @Test
  void aLaneIsCutToItsLinesAndCountsTheRest() {
    String five =
        entry("a", "SCHEDULED: ", "")
            + entry("b", "SCHEDULED: ", "")
            + entry("c", "SCHEDULED: ", "")
            + entry("d", "SCHEDULED: ", "")
            + entry("e", "SCHEDULED: ", "");

    DayArrangement cut = DayArrangement.of(day(five), TWO_COLUMNS, 4);
    assertEquals(3, cut.allDay().shown().size());
    assertEquals(2, cut.allDay().hidden().size());
    assertEquals(4, cut.allDay().lines());

    DayArrangement whole = DayArrangement.of(day(five), TWO_COLUMNS, 5);
    assertEquals(5, whole.allDay().shown().size());
    assertEquals(5, whole.allDay().lines());
    assertEquals(0, whole.deadlines().lines());
  }

  @Test
  void theKeyboardGoesThroughTheLanesThenTheHours() {
    String text =
        entry("late", "", "15:00-16:00")
            + entry("due", "DEADLINE: ", "")
            + entry("whole", "SCHEDULED: ", "")
            + entry("a", "", "09:00-10:00")
            + entry("b", "", "09:00-10:00")
            + entry("c", "", "09:30-10:00")
            + entry("d", "", "09:30-10:00");

    assertEquals(
        List.of(
            "ALL_DAY 0 whole",
            "DEADLINES 0 due",
            "HOURS 540 a",
            "HOURS 540 b",
            "HOURS 570 +2",
            "HOURS 900 late"),
        DayArrangement.of(day(text), TWO_COLUMNS, 4).stops().stream()
            .map(DayArrangementTest::text)
            .toList());
  }

  @Test
  void oneLaneHasTheDeadlinesAfterTheWholeDays() {
    String text =
        entry("due", "DEADLINE: ", "17:00")
            + entry("whole", "SCHEDULED: ", "")
            + entry("last", "DEADLINE: ", "18:00")
            + entry("a", "", "09:00-10:00");

    assertEquals(
        List.of("ALL_DAY 0 whole", "DEADLINES 1 due", "DEADLINES 2 last", "HOURS 540 a"),
        DayArrangement.inOneLane(day(text), TWO_COLUMNS, 3).stops().stream()
            .map(DayArrangementTest::text)
            .toList());
    assertEquals(
        List.of("ALL_DAY 0 whole", "DEADLINES 1 +2", "HOURS 540 a"),
        DayArrangement.inOneLane(day(text), TWO_COLUMNS, 2).stops().stream()
            .map(DayArrangementTest::text)
            .toList());
  }

  @Test
  void whatIsHiddenIsFoundBehindItsMark() {
    GridDay day =
        day(
            entry("a", "", "09:00-10:00")
                + entry("b", "", "09:00-10:00")
                + entry("c", "", "09:30"));
    DayArrangement arrangement = DayArrangement.of(day, TWO_COLUMNS, 4);

    Stop stop = arrangement.stopOf(day.timed().get(2).key()).orElseThrow();

    assertTrue(stop.more());
    assertEquals(570, stop.at());
  }

  @Test
  void theNextDayIsEnteredAtTheSameHeight() {
    DayArrangement one =
        DayArrangement.of(
            day(entry("a", "", "14:00-15:00") + entry("w", "SCHEDULED: ", "")), TWO_COLUMNS, 4);
    DayArrangement other =
        DayArrangement.of(
            day(
                entry("early", "", "08:00-09:00")
                    + entry("near", "", "13:30-14:00")
                    + entry("due", "DEADLINE: ", "")),
            TWO_COLUMNS,
            4);

    assertEquals("HOURS 810 near", text(other.beside(one.stops().get(1)).orElseThrow()));
    // Without a lane of whole days there, that of the deadlines is the nearest.
    assertEquals("DEADLINES 0 due", text(other.beside(one.stops().get(0)).orElseThrow()));
    assertTrue(
        DayArrangement.of(day("* none\n"), TWO_COLUMNS, 4).beside(one.stops().get(0)).isEmpty());
  }
}
