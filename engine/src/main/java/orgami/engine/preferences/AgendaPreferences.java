package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;
import orgami.orgcore.diary.DateOrder;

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
 * @param dimBlocked what lists and the calendar do with tasks that have to wait, if {@link
 *     TodoPreferences} makes some wait
 * @param diaryDateStyle as {@code calendar-date-style}
 * @param habit how habits are listed and their graphs made
 * @param holidays shown on their days; orgami knows none of its own (DEC-026)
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
    ColorBy colorBy,
    DimBlocked dimBlocked,
    DiaryDateStyle diaryDateStyle,
    HabitPreferences habit,
    List<Holiday> holidays) {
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
          ColorBy.CATEGORY,
          DimBlocked.DIM,
          DiaryDateStyle.AMERICAN,
          HabitPreferences.DEFAULTS,
          List.of());

  public AgendaPreferences {
    logMode = Set.copyOf(logMode);
    holidays = List.copyOf(holidays);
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
        colorBy,
        dimBlocked,
        diaryDateStyle,
        habit,
        holidays);
  }

  /** Returns these preferences with habits listed otherwise. */
  public AgendaPreferences withHabit(HabitPreferences habit) {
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
        logMode,
        colorBy,
        dimBlocked,
        diaryDateStyle,
        habit,
        holidays);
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

  /** What happens to tasks that have to wait, as {@code org-agenda-dim-blocked-tasks}. */
  public enum DimBlocked {
    /** They look like the others: {@code false}. */
    NO,
    /** They are pale: {@code true}. */
    DIM,
    /** Those that wait for another entry are left out, the others are pale: {@code "hide"}. */
    HIDE;

    /** The word of the preferences for {@link #HIDE}. */
    public static final String HIDE_WORD = "hide";
  }

  /** The order of day, month and year in the {@code diary-} expressions. */
  public enum DiaryDateStyle implements PreferenceWord {
    AMERICAN("american", DateOrder.MONTH_DAY_YEAR),
    EUROPEAN("european", DateOrder.DAY_MONTH_YEAR),
    ISO("iso", DateOrder.YEAR_MONTH_DAY);

    private final String word;
    private final DateOrder order;

    DiaryDateStyle(String word, DateOrder order) {
      this.word = word;
      this.order = order;
    }

    @Override
    public String word() {
      return word;
    }

    public DateOrder order() {
      return order;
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
