package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/** A period longer than a day that may have a note of its own. */
public enum NotePeriod implements PreferenceWord {
  /** Of ISO 8601, from Monday to Sunday, wherever the calendar begins its weeks. */
  WEEK("weekly"),
  MONTH("monthly"),
  YEAR("yearly");

  private final String word;

  NotePeriod(String word) {
    this.word = word;
  }

  /** Returns the name of its section below {@code notes}. */
  @Override
  public String word() {
    return word;
  }

  /** Returns the first day of the period that a day is in. */
  public LocalDate start(LocalDate day) {
    return switch (this) {
      case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
      case MONTH -> day.withDayOfMonth(1);
      case YEAR -> day.withDayOfYear(1);
    };
  }
}
