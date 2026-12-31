package orgami.app.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.engine.report.DurationStyle;
import orgami.orgcore.timestamp.ClockTime;

/** Says when a clock was started, and for how long it runs. Immutable. */
public final class ClockWords {
  private final Messages messages;
  private final DateWords words;

  public ClockWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.words = new DateWords(messages, today);
  }

  /** Returns a day and a time, such as {@code Yesterday 23:30}. */
  public String when(LocalDateTime time) {
    return messages.text("date.with-time", words.relative(time.toLocalDate()), time(time));
  }

  /** Returns a time of day. */
  public String time(LocalDateTime time) {
    return words.time(new ClockTime(time.getHour(), time.getMinute()), Optional.empty());
  }

  /**
   * Returns a duration in the form that the preferences want, {@code 26:05} if they say nothing.
   */
  public static String duration(Messages messages, DurationStyle style, long minutes) {
    return DurationWords.of(messages, style, BigDecimal.valueOf(60 * minutes));
  }

  /** Returns a duration for a screen reader, which would read the short one as a time of day. */
  public static String spoken(Messages messages, long minutes) {
    String rest = messages.count("clock.minutes", minutes % 60);
    return minutes < 60
        ? rest
        : messages.text(
            "clock.hours-and-minutes", messages.count("clock.hours", minutes / 60), rest);
  }
}
