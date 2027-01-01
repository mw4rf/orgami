package orgami.app.journal;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import orgami.engine.preferences.NotePeriod;

/** How much of the journal a page shows: the levels that the row of the Journal offers. */
public enum JournalLevel {
  /** The note of one day, with the days of its week in the row. */
  DAY("day", "header.view.show-day"),
  /** A week with its days and its note, the weeks around it in the row. */
  WEEK("week", "header.view.show-week", NotePeriod.WEEK),
  /** A month with its weeks and its note. */
  MONTH("month", "header.view.show-month", NotePeriod.MONTH),
  /** A year with its months and its note. */
  YEAR("year", "header.view.show-year", NotePeriod.YEAR),
  /** The days one under another, with the months in the row. */
  ALL("all", "journal.level.all");

  private final String word;
  private final String messageKey;
  private final Optional<NotePeriod> period;

  JournalLevel(String word, String messageKey) {
    this(word, messageKey, null);
  }

  JournalLevel(String word, String messageKey, NotePeriod period) {
    this.word = word;
    this.messageKey = messageKey;
    this.period = Optional.ofNullable(period);
  }

  /** The kind of time that the page shows with its note; nothing for the days. */
  public Optional<NotePeriod> period() {
    return period;
  }

  /** Returns the level that shows a kind of time. */
  public static JournalLevel of(NotePeriod period) {
    return switch (period) {
      case WEEK -> WEEK;
      case MONTH -> MONTH;
      case YEAR -> YEAR;
    };
  }

  /**
   * Returns the day that Previous and Next go to: a week away for a day too, whose row has a week.
   * Not for the days one under another, which go by what they have.
   */
  public LocalDate step(LocalDate day, int count) {
    return switch (this) {
      case DAY, WEEK -> day.plusWeeks(count);
      case MONTH -> day.plusMonths(count);
      case YEAR -> day.plusYears(count);
      case ALL -> day;
    };
  }

  /** What the state of the window calls it. */
  public String word() {
    return word;
  }

  /** Returns the level that the state of the window calls so. */
  public static Optional<JournalLevel> of(String word) {
    return Arrays.stream(values()).filter(level -> level.word.equals(word)).findFirst();
  }

  /** The key of its name in the choice. */
  String messageKey() {
    return messageKey;
  }
}
