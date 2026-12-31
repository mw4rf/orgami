package orgami.engine.preferences;

import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * Hours of each day in which nothing is told. They may pass midnight, as in {@code 22:00-07:00}.
 *
 * @param from the first minute of them
 * @param to the first minute after them; never the same as {@code from}
 */
public record QuietHours(LocalTime from, LocalTime to) {
  public QuietHours {
    if (from.equals(to)) {
      throw new IllegalArgumentException("no hours, or all of them");
    }
  }

  /** Reads a text that {@link TextRule#HOURS} accepts. */
  static QuietHours parse(String text) {
    String[] ends = text.split("-");
    return new QuietHours(LocalTime.parse(ends[0]), LocalTime.parse(ends[1]));
  }

  public boolean contains(LocalDateTime moment) {
    LocalTime time = moment.toLocalTime();
    return from.isBefore(to)
        ? !time.isBefore(from) && time.isBefore(to)
        : !time.isBefore(from) || time.isBefore(to);
  }
}
