package orgami.app.spike.timegrid.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.spike.timegrid.layout.EntryDrag.MOVE;
import static orgami.app.spike.timegrid.layout.EntryDrag.RESIZE_END;
import static orgami.app.spike.timegrid.layout.EntryDrag.RESIZE_START;

import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class EntryDragTest {
  @ParameterizedTest
  @CsvSource({
    "0, 0",
    "7.4, 0",
    "7.5, 15",
    "15, 15",
    "22.4, 15",
    "22.5, 30",
    "-7.5, 0",
    "-7.6, -15",
    "-22.6, -30"
  })
  void snapsToTheNearestStep(double minutes, int expected) {
    assertEquals(expected, EntryDrag.snap(minutes, 15));
  }

  @Test
  void refusesAnEmptyStep() {
    assertThrows(IllegalArgumentException.class, () -> EntryDrag.snap(10, 0));
  }

  @ParameterizedTest
  @CsvSource({
    // day delta, minutes, expected day, start, end; the entry is on day 3 from 10:05 to 11:00
    "0, 3, 3, 605, 660",
    "0, 16, 3, 620, 675",
    "0, -16, 3, 590, 645",
    "1, 0, 4, 605, 660",
    "-2, 30, 1, 635, 690",
    // the bounds of the week and of the day
    "9, 0, 6, 605, 660",
    "-9, 0, 0, 605, 660",
    "0, 5000, 3, 1385, 1440",
    "0, -5000, 3, 0, 55",
    "1, 5000, 4, 1385, 1440",
  })
  void moves(int days, double minutes, int day, int start, int end) {
    assertDrag(MOVE, 605, 660, days, minutes, day, start, end);
  }

  @ParameterizedTest
  @CsvSource({
    "0, 605, 660",
    "15, 605, 675",
    "-15, 605, 645",
    "-40, 605, 620",
    "-5000, 605, 620",
    "5000, 605, 1440",
  })
  void resizesTheEnd(double minutes, int start, int end) {
    // The day under the pointer does not matter.
    assertDrag(RESIZE_END, 605, 660, 2, minutes, 3, start, end);
  }

  @ParameterizedTest
  @CsvSource({
    "0, 605, 660",
    "15, 620, 660",
    "-15, 590, 660",
    "5000, 645, 660",
    "-5000, 0, 660",
  })
  void resizesTheStart(double minutes, int start, int end) {
    assertDrag(RESIZE_START, 605, 660, -2, minutes, 3, start, end);
  }

  @Test
  void aShortEntryIsNotLengthenedByShorteningIt() {
    assertDrag(RESIZE_END, 600, 605, 0, -30, 3, 600, 605);
    assertDrag(RESIZE_START, 600, 605, 0, 30, 3, 600, 605);
    assertDrag(RESIZE_END, 600, 600, 0, -30, 3, 600, 600);
    assertDrag(RESIZE_END, 600, 600, 0, 30, 3, 600, 630);
  }

  @Test
  void entriesAtMidnight() {
    assertDrag(MOVE, 1380, 1440, 0, 15, 3, 1380, 1440);
    assertDrag(MOVE, 1380, 1440, 0, -15, 3, 1365, 1425);
    assertDrag(MOVE, 1440, 1440, 0, 15, 3, 1440, 1440);
    assertDrag(MOVE, 0, 1440, 1, 60, 4, 0, 1440);
    assertDrag(RESIZE_END, 1440, 1440, 0, 15, 3, 1440, 1440);
    assertDrag(RESIZE_START, 0, 0, 0, -15, 3, 0, 0);
  }

  @Test
  void randomDragsStayInTheWeekAndKeepWhatTheyMust() {
    Random random = new Random(7);
    for (int run = 0; run < 20_000; run++) {
      int start = random.nextInt(1441);
      TimedEntry entry = entry(start, start + random.nextInt(1441 - start));
      int days = random.nextInt(-9, 10);
      double minutes = random.nextDouble(-2000, 2000);

      // The constructor of TimedEntry checks the bounds of the day.
      TimedEntry moved = MOVE.apply(entry, days, minutes, 15, 7);
      assertEquals(entry.length(), moved.length());
      assertTrue(moved.day() >= 0 && moved.day() < 7);

      TimedEntry end = RESIZE_END.apply(entry, days, minutes, 15, 7);
      assertEquals(entry.at(3, entry.start(), end.end()), end);
      assertTrue(end.length() >= Math.min(15, entry.length()));

      TimedEntry begin = RESIZE_START.apply(entry, days, minutes, 15, 7);
      assertEquals(entry.at(3, begin.start(), entry.end()), begin);
      assertTrue(begin.length() >= Math.min(15, entry.length()));
    }
  }

  private static void assertDrag(
      EntryDrag drag, int from, int to, int days, double minutes, int day, int start, int end) {
    TimedEntry entry = entry(from, to);

    assertEquals(entry.at(day, start, end), drag.apply(entry, days, minutes, 15, 7));
  }

  private static TimedEntry entry(int start, int end) {
    return new TimedEntry(1, "Entry 1", 0, 3, start, end);
  }
}
