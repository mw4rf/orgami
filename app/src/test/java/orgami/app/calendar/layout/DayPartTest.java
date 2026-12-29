package orgami.app.calendar.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DayPartTest {
  private static final int DEFAULT = 60;
  private static final LocalDate MONDAY = LocalDate.of(2026, 3, 2);
  private static final LocalDate TUESDAY = MONDAY.plusDays(1);
  private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);

  @Test
  void anEntryInsideItsDayIsOnePart() {
    var entry = TimedOccurrence.between("a", MONDAY.atTime(9, 5), MONDAY.atTime(10, 0));

    assertEquals(part(545, 600, false, false), on(MONDAY, entry));
    assertEquals(Optional.empty(), on(MONDAY.minusDays(1), entry));
    assertEquals(Optional.empty(), on(TUESDAY, entry));
  }

  @Test
  void anEntryAcrossMidnightIsCutIntoOnePartPerDay() {
    var entry = TimedOccurrence.between("a", MONDAY.atTime(22, 0), WEDNESDAY.atTime(1, 30));

    assertEquals(part(1320, 1440, false, true), on(MONDAY, entry));
    assertEquals(part(0, 1440, true, true), on(TUESDAY, entry));
    assertEquals(part(0, 90, true, false), on(WEDNESDAY, entry));
    assertEquals(Optional.empty(), on(WEDNESDAY.plusDays(1), entry));
  }

  @Test
  void anEntryThatEndsAtMidnightIsNotOnTheNextDay() {
    var entry = TimedOccurrence.between("a", MONDAY.atTime(22, 0), TUESDAY.atStartOfDay());

    assertEquals(part(1320, 1440, false, false), on(MONDAY, entry));
    assertEquals(Optional.empty(), on(TUESDAY, entry));
  }

  @Test
  void aWholeDayFromMidnightToMidnightIsOnePart() {
    var entry = TimedOccurrence.between("a", MONDAY.atStartOfDay(), TUESDAY.atStartOfDay());

    assertEquals(Optional.empty(), on(MONDAY.minusDays(1), entry));
    assertEquals(part(0, 1440, false, false), on(MONDAY, entry));
    assertEquals(Optional.empty(), on(TUESDAY, entry));
  }

  @Test
  void anEntryWithoutLengthIsOnItsDay() {
    var atMidnight = TimedOccurrence.between("a", TUESDAY.atStartOfDay(), TUESDAY.atStartOfDay());

    assertEquals(Optional.empty(), on(MONDAY, atMidnight));
    assertEquals(part(0, 0, false, false), on(TUESDAY, atMidnight));
  }

  @Test
  void aTimeWithoutRangeHasTheDefaultLength() {
    assertEquals(
        part(540, 600, false, false), on(MONDAY, TimedOccurrence.at("a", MONDAY.atTime(9, 0))));
  }

  @Test
  void theDefaultLengthIsCutAtMidnight() {
    var entry = TimedOccurrence.at("a", MONDAY.atTime(23, 50));

    assertEquals(part(1430, 1440, false, false), on(MONDAY, entry));
    assertEquals(Optional.empty(), on(TUESDAY, entry));
  }

  @Test
  void anEndBeforeTheStartCountsAsNoRange() {
    var entry = TimedOccurrence.between("a", MONDAY.atTime(10, 0), MONDAY.atTime(9, 0));

    assertEquals(part(600, 660, false, false), on(MONDAY, entry));
  }

  @Test
  void refusesFractionsOfAMinute() {
    LocalDateTime time = MONDAY.atTime(9, 0, 1);
    assertThrows(IllegalArgumentException.class, () -> TimedOccurrence.at("a", time));
    assertThrows(
        IllegalArgumentException.class,
        () -> TimedOccurrence.between("a", MONDAY.atStartOfDay(), time));
  }

  private static Optional<DayPart<String>> on(LocalDate day, TimedOccurrence<String> entry) {
    return DayPart.of(entry, day, DEFAULT);
  }

  private static Optional<DayPart<String>> part(
      int start, int end, boolean continuesBefore, boolean continuesAfter) {
    return Optional.of(new DayPart<>("a", start, end, continuesBefore, continuesAfter));
  }
}
