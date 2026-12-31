package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Section {@code dates}: how dates and times are shown and typed. Nothing here changes how a date
 * is written in a file.
 *
 * @param format how the date of a day is shown
 * @param clock how the time of a day is shown
 * @param relative whether a day near today is named after it, such as tomorrow
 * @param pastDaysCounted up to how many days ago a past day is a number of days; before, it is a
 *     date
 * @param preferFuture whether a day or a month typed without its year is the next one from today
 *     on, instead of that of the present month or year
 * @param startOn the day that is proposed for an entry without a date
 * @param shortcuts the days that a button of the choice of a date gives, in this order
 */
public record DatePreferences(
    Format format,
    Clock clock,
    boolean relative,
    int pastDaysCounted,
    boolean preferFuture,
    StartOn startOn,
    List<Shortcut> shortcuts) {
  public static final DatePreferences DEFAULTS =
      new DatePreferences(Format.TEXT, Clock.HOURS_24, true, 30, true, StartOn.TODAY, List.of());

  public DatePreferences {
    shortcuts = List.copyOf(shortcuts);
  }

  /** How the date of a day is shown. */
  public enum Format implements PreferenceWord {
    /** With the name of the month. */
    TEXT("text"),
    /** Year, month and day, as in 2024-03-06. */
    ISO("iso"),
    /** In figures, the day first. */
    NUMERIC("numeric");

    private final String word;

    Format(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** How the time of a day is shown. */
  public enum Clock implements PreferenceWord {
    HOURS_24("24h"),
    HOURS_12("12h");

    private final String word;

    Clock(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The day that is proposed first. */
  public enum StartOn implements PreferenceWord {
    TODAY("today"),
    TOMORROW("tomorrow");

    private final String word;

    StartOn(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A day that is chosen with one button. */
  public enum Shortcut implements PreferenceWord {
    TODAY("today"),
    TOMORROW("tomorrow"),
    /** The next day that begins a weekend, today excepted. */
    WEEKEND("weekend"),
    /** The first day of the next week. */
    NEXT_WEEK("next-week"),
    /** The first day of the next month. */
    NEXT_MONTH("next-month");

    private final String word;

    Shortcut(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }

    /**
     * Returns the day that it stands for; none for the weekend if no day, or every day, is of it.
     *
     * @param weekStart the first day of a week
     * @param weekendDays the days of the weekend; one that follows a day that is not of it begins a
     *     weekend
     */
    public Optional<LocalDate> day(
        LocalDate today, DayOfWeek weekStart, List<DayOfWeek> weekendDays) {
      return switch (this) {
        case TODAY -> Optional.of(today);
        case TOMORROW -> Optional.of(today.plusDays(1));
        case WEEKEND ->
            weekendDays.stream()
                .filter(day -> !weekendDays.contains(day.minus(1)))
                .map(day -> today.with(TemporalAdjusters.next(day)))
                .min(Comparator.naturalOrder());
        case NEXT_WEEK -> Optional.of(today.with(TemporalAdjusters.next(weekStart)));
        case NEXT_MONTH -> Optional.of(today.with(TemporalAdjusters.firstDayOfNextMonth()));
      };
    }
  }
}
