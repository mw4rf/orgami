package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class QuietHoursTest {
  @ParameterizedTest
  @CsvSource({
    "22:00-07:00, 21:59, false", "22:00-07:00, 22:00, true", "22:00-07:00, 23:59, true",
    "22:00-07:00, 00:00, true", "22:00-07:00, 06:59, true", "22:00-07:00, 07:00, false",
    "12:00-14:00, 11:59, false", "12:00-14:00, 12:00, true", "12:00-14:00, 13:59, true",
    "12:00-14:00, 14:00, false"
  })
  void theyMayPassMidnight(String hours, String time, boolean quiet) {
    assertEquals(
        quiet, QuietHours.parse(hours).contains(LocalDateTime.parse("2026-12-31T" + time)));
  }
}
