package orgami.app.model;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** When a clock that was forgotten really stopped, as the user types it. */
public sealed interface ClockEnd {
  /** A moment between the start of the clock and now. */
  record At(LocalDateTime time) implements ClockEnd {}

  /** Not a time. */
  record Unreadable() implements ClockEnd {}

  /** A time before the start of the clock, or one that is still to come. */
  record Outside() implements ClockEnd {}

  /** {@code 14:05}, {@code 14h05}, {@code 14h}, alone or after a date {@code 2024-02-29}. */
  Pattern TIME =
      Pattern.compile("(?:(\\d{4})-(\\d\\d)-(\\d\\d)\\s+)?(\\d{1,2})\\s*(?::|h)\\s*(\\d\\d)?");

  /**
   * Reads a time. Without a date it is the last moment that had this time of day: for a clock that
   * was started yesterday, 23:30 is that of yesterday.
   */
  static ClockEnd read(String text, LocalDateTime start, LocalDateTime now) {
    Matcher typed = TIME.matcher(text.strip());
    if (!typed.matches() || typed.group(5) == null && !text.contains("h")) {
      return new Unreadable();
    }
    LocalDateTime time;
    try {
      LocalTime clock =
          LocalTime.of(number(typed, 4), typed.group(5) == null ? 0 : number(typed, 5));
      if (typed.group(1) != null) {
        time = LocalDate.of(number(typed, 1), number(typed, 2), number(typed, 3)).atTime(clock);
      } else {
        time = now.toLocalDate().atTime(clock);
        if (time.isAfter(now)) {
          time = time.minusDays(1);
        }
      }
    } catch (DateTimeException e) {
      return new Unreadable();
    }
    return time.isBefore(start) || time.isAfter(now) ? new Outside() : new At(time);
  }

  private static int number(Matcher typed, int group) {
    return Integer.parseInt(typed.group(group));
  }
}
