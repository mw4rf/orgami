package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.util.Set;

/**
 * Section {@code agenda}.
 *
 * @param deadlineWarningDays as {@code org-deadline-warning-days}: how many days before a deadline
 *     its warnings start, unless the deadline states its own period. 0 disables warnings, also for
 *     a deadline that states a period; a negative number stands for its absolute value, which then
 *     applies to every deadline. Whatever the number, today has the deadlines of today and the
 *     overdue ones (oracle {@code agenda/deadlines.org.warning-*.agenda})
 * @param skipTimestampIfDone whether a done entry is left out at its plain timestamps
 * @param dayStartHour first hour shown, 0 to 23
 * @param dayEndHour last hour shown, after {@code dayStartHour}, at most 24
 * @param defaultEventMinutes displayed length of a time without range
 * @param logMode the records listed with the dates, as {@code org-agenda-log-mode-items} when log
 *     mode is on; none when it is off, as Org starts
 * @param colorBy what gives an entry its colour in the calendar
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
    int defaultEventMinutes,
    Set<LogRecordKind> logMode,
    ColorBy colorBy) {
  public static final AgendaPreferences DEFAULTS =
      new AgendaPreferences(
          14,
          false,
          false,
          false,
          DayOfWeek.MONDAY,
          NamedSpan.WEEK,
          7,
          20,
          60,
          Set.of(),
          ColorBy.CATEGORY);

  public AgendaPreferences {
    logMode = Set.copyOf(logMode);
  }

  /** Returns these preferences with other records listed. */
  public AgendaPreferences withLogMode(Set<LogRecordKind> kinds) {
    return new AgendaPreferences(
        deadlineWarningDays,
        skipScheduledIfDone,
        skipDeadlineIfDone,
        skipTimestampIfDone,
        weekStart,
        defaultSpan,
        dayStartHour,
        dayEndHour,
        defaultEventMinutes,
        kinds,
        colorBy);
  }

  /** What gives an entry its colour in the calendar. */
  public enum ColorBy implements PreferenceWord {
    CATEGORY("category"),
    KEYWORD("keyword"),
    TAG("tag");

    private final String word;

    ColorBy(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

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
