package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClockEndTest {
  private static final LocalDateTime START = LocalDateTime.of(2024, 2, 28, 22, 0);
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  private static ClockEnd read(String text) {
    return ClockEnd.read(text, START, NOW);
  }

  private static ClockEnd at(int day, int hour, int minute) {
    return new ClockEnd.At(LocalDateTime.of(2024, 2, day, hour, minute));
  }

  @Test
  void aTimeAloneIsTheLastOne() {
    assertEquals(at(29, 9, 30), read(" 9:30 "));
    assertEquals(at(29, 14, 5), read("14h05"));
    assertEquals(at(29, 14, 0), read("14h"));
    assertEquals(at(28, 23, 30), read("23:30"));
    assertEquals(at(28, 22, 0), read("22:00"));
  }

  @Test
  void aDateMayComeFirst() {
    assertEquals(at(28, 22, 1), read("2024-02-28 22:01"));
    assertEquals(new ClockEnd.Outside(), read("2024-02-28 21:59"));
    assertEquals(new ClockEnd.Outside(), read("2024-02-29 14:06"));
  }

  @Test
  void whatIsBetweenNowAndTheStartIsOutside() {
    // The last 21:59 is that of yesterday, before the start.
    assertEquals(new ClockEnd.Outside(), read("21:59"));
  }

  @Test
  void otherTextIsNoTime() {
    for (String text :
        List.of("", "soon", "14", "14:", "24:00", "12:60", "2024-02-30 10:00", "9:30 x")) {
      assertEquals(new ClockEnd.Unreadable(), read(text), text);
    }
  }
}
