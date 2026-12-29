package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GridGeometryTest {
  private final GridGeometry geometry = new GridGeometry(60, 760, 7, 56);

  @Test
  void theDaysShareTheWidthWithoutAGap() {
    GridGeometry uneven = new GridGeometry(60, 500, 7, 56);
    double sum = 0;
    for (int day = 0; day < 7; day++) {
      sum += uneven.width(day);
      assertEquals(uneven.x(day + 1), uneven.x(day) + uneven.width(day));
      assertEquals(Math.rint(uneven.x(day)), uneven.x(day));
    }
    assertEquals(440, sum);
  }

  @Test
  void aDayHas24HoursOfTheSameHeight() {
    assertEquals(24 * 56, geometry.height());
    assertEquals(56, geometry.y(60));
    assertEquals(geometry.height(), geometry.y(1440));
    assertEquals(90, geometry.minuteAt(84));
    assertEquals(0, geometry.minuteAt(-5));
    assertEquals(1440, geometry.minuteAt(1e6));
  }

  @Test
  void aPlaceBelongsToTheDayUnderIt() {
    assertEquals(0, geometry.dayAt(0));
    assertEquals(0, geometry.dayAt(159));
    assertEquals(1, geometry.dayAt(160));
    assertEquals(6, geometry.dayAt(5000));
  }
}
