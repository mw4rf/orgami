package orgami.app.spike.timegrid.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GridGeometryTest {
  private final GridGeometry geometry = new GridGeometry(7, 50, 100, 48);

  @Test
  void timeAndPixelsConvertBothWays() {
    assertEquals(1152, geometry.height());
    assertEquals(0, geometry.yOf(0));
    assertEquals(456, geometry.yOf(9 * 60 + 30));
    assertEquals(geometry.height(), geometry.yOf(TimedEntry.DAY_MINUTES));
    for (int minute = 0; minute <= TimedEntry.DAY_MINUTES; minute++) {
      assertEquals(minute, geometry.minutesOf(geometry.yOf(minute)), 1e-9);
    }
  }

  @Test
  void dayUnderAPositionStaysInTheWeek() {
    assertEquals(0, geometry.dayAt(50));
    assertEquals(0, geometry.dayAt(149.9));
    assertEquals(1, geometry.dayAt(150));
    assertEquals(6, geometry.dayAt(749.9));
    assertEquals(0, geometry.dayAt(-1000));
    assertEquals(0, geometry.dayAt(10));
    assertEquals(6, geometry.dayAt(750));
    assertEquals(6, geometry.dayAt(1e9));
  }

  @Test
  void daysHaveAWholeNumberOfPixels() {
    GridGeometry fitting = GridGeometry.fitting(980, 7, 48, 60);

    assertEquals(133, fitting.dayWidth());
    assertTrue(fitting.width() <= 980);
    assertEquals(1, GridGeometry.fitting(10, 7, 48, 60).dayWidth());
  }

  @Test
  void entriesOfADayDoNotTouch() {
    TimedEntry first = new TimedEntry(1, "Entry 1", 0, 2, 540, 600);
    TimedEntry second = new TimedEntry(2, "Entry 2", 0, 2, 540, 600);
    List<Slot> slots = OverlapLayout.place(List.of(first, second), 15);

    Box left = geometry.boxOf(slots.get(0));
    Box right = geometry.boxOf(slots.get(1));

    assertEquals(new Box(250, 432, 46, 47), left);
    assertEquals(new Box(297, 432, 46, 47), right);
    assertTrue(right.x() + right.width() < geometry.xOf(3));
  }

  @Test
  void manyColumnsKeepAVisibleWidth() {
    TimedEntry entry = new TimedEntry(1, "Entry 1", 0, 0, 0, 60);

    assertEquals(1, geometry.boxOf(new Slot(entry, 0, 60, 499, 500)).width());
  }

  @Test
  void aBoxContainsItsTopLeftEdgesOnly() {
    Box box = new Box(10, 20, 30, 40);

    assertTrue(box.contains(10, 20));
    assertTrue(box.contains(39.9, 59.9));
    assertFalse(box.contains(40, 30));
    assertFalse(box.contains(20, 60));
    assertFalse(box.contains(9.9, 30));
  }

  @Test
  void refusesEmptyDimensions() {
    assertThrows(IllegalArgumentException.class, () -> new GridGeometry(0, 50, 100, 48));
    assertThrows(IllegalArgumentException.class, () -> new GridGeometry(7, 50, 0, 48));
    assertThrows(IllegalArgumentException.class, () -> new GridGeometry(7, 50, 100, Double.NaN));
  }
}
