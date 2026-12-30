package orgami.engine.ical;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How long an event is: days of the calendar, whatever a change of clock does to them, then an
 * exact time.
 */
record Length(long days, long seconds) {
  static final Length NONE = new Length(0, 0);
  static final Length DAY = new Length(1, 0);
  private static final long SECONDS_OF_DAY = 86_400;

  private static final Pattern WRITTEN =
      Pattern.compile(
          "\\+?P(?:(\\d{1,6})W)?(?:(\\d{1,6})D)?(?:T(?:(\\d{1,7})H)?(?:(\\d{1,7})M)?(?:(\\d{1,9})S)?)?");

  /** Reads a duration (RFC 5545 §3.3.6). An event does not end before it starts. */
  static Optional<Length> of(String written) {
    Matcher matcher = WRITTEN.matcher(CalendarLine.upper(written));
    return matcher.matches()
        ? Optional.of(
            new Length(
                7 * number(matcher, 1) + number(matcher, 2),
                3600 * number(matcher, 3) + 60 * number(matcher, 4) + number(matcher, 5)))
        : Optional.empty();
  }

  private static long number(Matcher matcher, int group) {
    return matcher.group(group) == null ? 0 : Long.parseLong(matcher.group(group));
  }

  /** Returns what is between two times: the same exact time for each repeat. */
  static Length between(Moment start, Moment end) {
    if (start.wholeDay() || end.wholeDay()) {
      return new Length(
          Math.max(
              0, ChronoUnit.DAYS.between(start.time().toLocalDate(), end.time().toLocalDate())),
          0);
    }
    return new Length(
        0,
        Math.max(
            0,
            ChronoUnit.SECONDS.between(
                start.clock().at(start.time()),
                (start.zone().isEmpty() ? start.clock() : end.clock()).at(end.time()))));
  }

  /** Returns when what starts then ends, by the clock of a zone. */
  Instant after(OffsetDateTime start, Zone zone) {
    OffsetDateTime day = days == 0 ? start : zone.at(start.toLocalDateTime().plusDays(days));
    return day.toInstant().plusSeconds(seconds);
  }

  /** Returns a number of days that is not less. */
  long inDays() {
    return days + seconds / SECONDS_OF_DAY + 1;
  }
}
