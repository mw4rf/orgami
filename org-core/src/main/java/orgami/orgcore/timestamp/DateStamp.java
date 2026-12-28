package orgami.orgcore.timestamp;

import java.util.Optional;

/**
 * One date, with what follows it between the brackets.
 *
 * @param dayName the day name as written, in any language, never checked against the date
 * @param end the end of a time range within the day; it may be before {@code start}
 * @param rest what Org ignores after the date, words separated by one space; usually empty
 */
public record DateStamp(
    boolean active,
    OrgDate date,
    Optional<String> dayName,
    Optional<ClockTime> start,
    Optional<ClockTime> end,
    Optional<Repeater> repeater,
    Optional<Delay> delay,
    String rest)
    implements OrgTimestamp {

  /**
   * @throws IllegalArgumentException if there is an end without a start, or if the day name or the
   *     rest cannot be written in a timestamp
   */
  public DateStamp {
    if (end.isPresent() && start.isEmpty()) {
      throw new IllegalArgumentException("end time without a start time");
    }
    if (dayName.isPresent() && !TimestampParser.isDayName(dayName.get())) {
      throw new IllegalArgumentException("not a day name");
    }
    if (!TimestampParser.fitsInBrackets(rest)) {
      throw new IllegalArgumentException("text that would end the timestamp");
    }
  }

  @Override
  public String format() {
    StringBuilder out = new StringBuilder(32);
    out.append(active ? '<' : '[');
    date.appendTo(out);
    dayName.ifPresent(name -> out.append(' ').append(name));
    start.ifPresent(time -> time.appendTo(out.append(' ')));
    end.ifPresent(time -> time.appendTo(out.append('-')));
    repeater.ifPresent(cookie -> cookie.appendTo(out.append(' ')));
    delay.ifPresent(cookie -> cookie.appendTo(out.append(' ')));
    if (!rest.isEmpty()) {
      out.append(' ').append(rest);
    }
    return out.append(active ? '>' : ']').toString();
  }

  /** Describes the shape only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DateStamp[active=" + active + ", timed=" + start.isPresent() + "]";
  }
}
