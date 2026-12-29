package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Where a drag and a key take a time. */
class SlotTest {
  private static final LocalDate DAY = LocalDate.of(2026, 3, 2);
  private static final long ONE_STAMP = 30 * 60 - 1;

  /** Reads {@code 10:05} or {@code 10:05-11:00}; hours of 24 and more are on the next day. */
  private static Slot slot(String times) {
    String[] parts = times.split("-");
    return new Slot(
        time(parts[0]), parts.length == 1 ? Optional.empty() : Optional.of(time(parts[1])));
  }

  private static LocalDateTime time(String text) {
    String[] parts = text.split(":");
    return DAY.atStartOfDay()
        .plusMinutes(Integer.parseInt(parts[0]) * 60L + Integer.parseInt(parts[1]));
  }

  @ParameterizedTest
  @CsvSource({
    // What snaps is the time that results: never 10:20.
    "10:05, 15, 10:15",
    "10:05, 8, 10:15",
    "10:05, -8, 10:00",
    "10:05, 7, 10:05",
    "10:05, -7, 10:05",
    "10:05-11:00, 60, 11:00-11:55",
    "10:05, -10, 10:00",
    "9:00-10:30, 40, 9:45-11:15",
    // It stays in the day of the pointer.
    "1:00-2:00, -300, 0:00-1:00",
    "22:00-23:00, 300, 23:45-24:45",
    "22:00-26:00, 300, 23:45-27:45",
    // Org reads no hour after 29.
    "9:00-23:00, 840, 15:45-29:45",
  })
  void theTimeThatResultsSnaps(String from, double minutes, String to) {
    assertEquals(slot(to), slot(from).moved(DAY, 0, minutes, Slot.STEP, ONE_STAMP));
  }

  @Test
  void withTheFinerStepItSnapsToFiveMinutes() {
    assertEquals(slot("10:20"), slot("10:05").moved(DAY, 0, 14, Slot.FINE_STEP, ONE_STAMP));
    assertEquals(slot("10:05"), slot("10:05").moved(DAY, 0, 2, Slot.FINE_STEP, ONE_STAMP));
  }

  @Test
  void anotherDayKeepsTheTime() {
    Slot from = slot("23:50-24:20");

    assertEquals(from.plusDays(3), from.moved(DAY, 3, 5, Slot.STEP, ONE_STAMP));
    assertEquals(from.plusDays(-2), from.moved(DAY, -2, -7, Slot.STEP, ONE_STAMP));
  }

  /** What is held is the part after midnight: it is the end that stays in the day. */
  @Test
  void theSecondPartOfANightStaysUnderThePointer() {
    LocalDate next = DAY.plusDays(1);
    Slot night = slot("22:00-30:30");

    assertEquals(slot("24:15-32:45"), night.moved(next, 0, 135, Slot.STEP, Integer.MAX_VALUE));
    assertEquals(slot("15:45-24:15"), night.moved(next, 0, -900, Slot.STEP, Integer.MAX_VALUE));
    assertEquals(slot("39:30-48:00"), night.moved(next, 0, 1400, Slot.STEP, Integer.MAX_VALUE));
  }

  @ParameterizedTest
  @CsvSource({
    "10:00-12:30, 14, 10:00-12:45",
    "10:05-11:05, 20, 10:05-11:30",
    // Never shorter than a step, and on a step.
    "10:05-11:05, -300, 10:05-10:30",
    "10:00-11:00, -300, 10:00-10:15",
    // The end does not leave its day.
    "22:00-23:00, 500, 22:00-24:00",
    "10:00-11:00, 5, 10:00-11:00",
  })
  void theEndSnapsToo(String from, double minutes, String to) {
    Slot slot = slot(from);

    assertEquals(slot(to), slot.withEnd(slot.shownEnd(60), DAY, minutes, Slot.STEP, ONE_STAMP));
  }

  @Test
  void anEndMakesARangeOfATime() {
    Slot slot = slot("9:00");

    assertEquals(
        slot("9:00-10:30"), slot.withEnd(slot.shownEnd(60), DAY, 30, Slot.STEP, ONE_STAMP));
    assertEquals(slot, slot.withEnd(slot.shownEnd(60), DAY, 3, Slot.STEP, ONE_STAMP));
    assertEquals(time("24:00"), slot("23:30").shownEnd(60));
  }

  @Test
  void theEndAfterMidnightStaysInItsDayAndUnder24Hours() {
    Slot one = slot("22:00-26:00");
    LocalDate next = DAY.plusDays(1);

    assertEquals(slot("22:00-29:45"), one.withEnd(time("26:00"), next, 900, Slot.STEP, ONE_STAMP));
    assertEquals(slot("22:00-24:00"), one.withEnd(time("26:00"), next, -900, Slot.STEP, ONE_STAMP));
    assertEquals(
        slot("22:00-45:45"), one.withEnd(time("26:00"), next, 1300, Slot.STEP, Integer.MAX_VALUE));
  }

  @ParameterizedTest
  @CsvSource({
    "10:05-12:00, 30, 10:30-12:00",
    "10:05-12:00, 600, 11:45-12:00",
    "10:05-12:00, -900, 0:00-12:00",
    "23:00-26:00, 600, 23:45-26:00",
    "0:05-0:10, 60, 0:05-0:10",
    "10:05-12:00, 6, 10:05-12:00",
  })
  void theStartSnapsAndKeepsTheEnd(String from, double minutes, String to) {
    assertEquals(slot(to), slot(from).withStart(minutes, Slot.STEP));
  }

  @ParameterizedTest
  @CsvSource({
    "10:05, 1, 10:15",
    "10:05, -1, 10:00",
    "10:15-10:35, 1, 10:30-10:50",
    "0:00, -1, 0:00",
    "23:45, 1, 23:45",
    "15:45-29:45, 1, 15:45-29:45",
  })
  void aKeyGoesToTheNextStep(String from, int direction, String to) {
    assertEquals(slot(to), slot(from).stepped(direction, ONE_STAMP));
  }

  @ParameterizedTest
  @CsvSource({
    "10:05-11:05, 1, 10:05-11:15",
    "10:05-11:05, -1, 10:05-11:00",
    "10:05-10:15, -1, 10:05-10:15",
    "9:00, 1, 9:00-10:15",
    "22:00-29:45, 1, 22:00-29:45",
    "22:00-23:45, 1, 22:00-24:00",
  })
  void aKeyMovesTheEnd(String from, int direction, String to) {
    Slot slot = slot(from);

    assertEquals(slot(to), slot.endStepped(slot.shownEnd(60), direction, ONE_STAMP));
  }

  /** Whatever the distance, a range keeps its length, and what changed is on a step. */
  @Test
  void anyMoveKeepsTheLengthAndStaysOnItsDay() {
    Random random = new Random(20260302);
    for (int i = 0; i < 20_000; i++) {
      int start = random.nextInt(24 * 60);
      int length = 1 + random.nextInt(24 * 60 - 1);
      LocalDateTime from = DAY.atStartOfDay().plusMinutes(start);
      Slot slot = new Slot(from, Optional.of(from.plusMinutes(length)));
      double distance = random.nextInt(-2000, 2000);
      int step = random.nextBoolean() ? Slot.STEP : Slot.FINE_STEP;

      Slot moved = slot.moved(DAY, 2, distance, step, Integer.MAX_VALUE);

      assertTrue(moved.isAsLongAs(slot));
      assertEquals(DAY.plusDays(2), moved.start().toLocalDate());
      if (!moved.equals(slot.plusDays(2))) {
        assertEquals(0, moved.start().getMinute() % step);
      }
      Slot resized =
          slot.withEnd(
              slot.end().get(), slot.end().get().toLocalDate(), distance, step, Integer.MAX_VALUE);
      long now = ChronoUnit.MINUTES.between(from, resized.end().get());
      assertTrue(resized.equals(slot) || now >= step && now < 24 * 60, () -> slot + " " + resized);
    }
  }

  @ParameterizedTest
  @CsvSource({
    // The step under the pointer at first is always in it.
    "600, 600, 15, 10:00-10:15",
    "607, 612, 15, 10:00-10:15",
    "607, 660, 15, 10:00-11:00",
    "607, 667, 15, 10:00-11:00",
    "607, 668, 15, 10:00-11:15",
    "607, 540, 15, 9:00-10:15",
    "607, 640, 5, 10:05-10:40",
    // It does not leave the day.
    "600, 1440, 15, 10:00-24:00",
    "1440, 1440, 15, 23:45-24:00",
    "20, 0, 15, 0:00-0:30",
  })
  void aRangeIsDrawnInWholeSteps(double from, double to, int step, String range) {
    Slot drawn = Slot.drawn(DAY, from, to, step);
    assertEquals(slot(range), drawn);
    assertEquals(Optional.empty(), drawn.when().defect());
  }

  @Test
  void aTimeIsTheStartOfItsStep() {
    assertEquals(slot("9:15"), Slot.at(DAY, 9 * 60 + 29, Slot.STEP));
    assertEquals(Optional.empty(), Slot.at(DAY, 9 * 60, Slot.STEP).when().end());
  }
}
