package orgami.engine.preferences;

import java.time.DayOfWeek;

/**
 * Section {@code agenda}.
 *
 * @param deadlineWarningDays as {@code org-deadline-warning-days}: 0 disables warnings, also for a
 *     deadline that states its own period; a negative number stands for its absolute value, which
 *     then applies to every deadline
 * @param skipTimestampIfDone whether a done entry is left out at its plain timestamps
 * @param dayStartHour first hour shown, 0 to 23
 * @param dayEndHour last hour shown, after {@code dayStartHour}, at most 24
 * @param defaultEventMinutes displayed length of a time without range
 */
public record AgendaPreferences(
    int deadlineWarningDays,
    boolean skipScheduledIfDone,
    boolean skipDeadlineIfDone,
    boolean skipTimestampIfDone,
    DayOfWeek weekStart,
    Span defaultSpan,
    int dayStartHour,
    int dayEndHour,
    int defaultEventMinutes) {
  public static final AgendaPreferences DEFAULTS =
      new AgendaPreferences(14, false, false, false, DayOfWeek.MONDAY, NamedSpan.WEEK, 7, 20, 60);

  /** The period an agenda shows. */
  public sealed interface Span {}

  /** A period of the calendar. */
  public enum NamedSpan implements Span, PreferenceWord {
    DAY("day"),
    WEEK("week"),
    FORTNIGHT("fortnight"),
    MONTH("month"),
    YEAR("year");

    private final String word;

    NamedSpan(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A number of days, at least 1. */
  public record Days(int count) implements Span {}
}
