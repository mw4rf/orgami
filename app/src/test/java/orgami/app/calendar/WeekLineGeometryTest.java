package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import orgami.app.calendar.WeekLineGeometry.Span;

/** The cases of {@link GridGeometryTest}, turned by a quarter. */
class WeekLineGeometryTest {
  private final WeekLineGeometry geometry = new WeekLineGeometry(700, 7, 56);

  @Test
  void theDaysShareTheHeightWithoutAGap() {
    WeekLineGeometry uneven = new WeekLineGeometry(440, 7, 56);
    double sum = 0;
    for (int day = 0; day < 7; day++) {
      sum += uneven.height(day);
      assertEquals(uneven.y(day + 1), uneven.y(day) + uneven.height(day));
      assertEquals(Math.rint(uneven.y(day)), uneven.y(day));
    }
    assertEquals(440, sum);
  }

  @Test
  void aDayHas24HoursOfTheSameWidth() {
    assertEquals(24 * 56, geometry.width());
    assertEquals(56, geometry.x(60));
    assertEquals(geometry.width(), geometry.x(1440));
    assertEquals(90, geometry.minuteAt(84));
    assertEquals(0, geometry.minuteAt(-5));
    assertEquals(1440, geometry.minuteAt(1e6));
  }

  @Test
  void aPlaceBelongsToTheDayBesideIt() {
    assertEquals(0, geometry.dayAt(-3));
    assertEquals(0, geometry.dayAt(99));
    assertEquals(1, geometry.dayAt(100));
    assertEquals(6, geometry.dayAt(5000));
  }

  @Test
  void rowsShareTheHeightAndAreInTheMiddleOfIt() {
    assertEquals(new Span(10, 40), WeekLineGeometry.rows(60, 40, 0, 1, 1));
    assertEquals(new Span(0, 20), WeekLineGeometry.rows(60, 40, 0, 1, 3));
    assertEquals(new Span(20, 40), WeekLineGeometry.rows(60, 40, 1, 2, 3));
    for (double room = 20; room < 90; room++) {
      Span first = WeekLineGeometry.rows(room, 40, 0, 1, 3);
      Span second = WeekLineGeometry.rows(room, 40, 1, 1, 3);
      Span third = WeekLineGeometry.rows(room, 40, 2, 1, 3);
      assertEquals(second.from(), first.from() + first.length());
      assertEquals(third.from(), second.from() + second.length());
      assertTrue(third.from() + third.length() <= Math.ceil(room));
    }
  }
}
