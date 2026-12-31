package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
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
 * @param scheduledPastDays as {@code org-scheduled-past-days}: on how many days after its scheduled
 *     date an open entry is still listed for it; its repeats are listed no longer either
 * @param deadlinePastDays as {@code org-deadline-past-days}: on how many days after a deadline
 *     today still has it, if the entry is open
 * @param futureRepeats as {@code org-agenda-show-future-repeats}
 * @param scheduledBesideDeadline as {@code org-agenda-skip-scheduled-if-deadline-is-shown}
 * @param warningIfScheduled as {@code org-agenda-skip-deadline-prewarning-if-scheduled}
 * @param untimedLast as {@code org-agenda-sort-notime-is-late}: whether what has no time comes
 *     after what has one, in a day
 * @param timeInHeadline as {@code org-agenda-search-headline-for-time}: whether a time in the title
 *     counts for a date without one. A line of the diary has its time in its text, which then does
 *     not count either
 * @param inactiveTimestamps as {@code org-agenda-include-inactive-timestamps}: whether a day has
 *     the entries with an inactive timestamp of that day
 * @param dayStartHour first hour shown, 0 to 23
 * @param dayEndHour last hour shown, after {@code dayStartHour}, at most 24
 * @param defaultEventMinutes displayed length of a time without range
 * @param logMode the records listed with the dates, as {@code org-agenda-log-mode-items} when log
 *     mode is on; none when it is off, as Org starts
 * @param underWayMinutes how long an entry without an end is under way, in the agenda of a day
 * @param colorBy what gives an entry its colour in the calendar
 * @param categoryColors the colour of a category, not checked here; the others have one that is
 *     chosen for them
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
    int scheduledPastDays,
    int deadlinePastDays,
    FutureRepeats futureRepeats,
    ScheduledBesideDeadline scheduledBesideDeadline,
    WarningIfScheduled warningIfScheduled,
    boolean untimedLast,
    boolean timeInHeadline,
    boolean inactiveTimestamps,
    DayOfWeek weekStart,
    Span defaultSpan,
    int dayStartHour,
    int dayEndHour,
    int defaultEventMinutes,
    int underWayMinutes,
    Set<LogRecordKind> logMode,
    ColorBy colorBy,
    Map<String, String> categoryColors,
    DimBlocked dimBlocked,
    DiaryDateStyle diaryDateStyle,
    HabitPreferences habit,
    List<Holiday> holidays) {
  /** The most days after a date that the preferences can ask for; Org has it as its default. */
  public static final int MOST_PAST_DAYS = 10_000;

  public static final AgendaPreferences DEFAULTS =
      new AgendaPreferences(
          14,
          false,
          false,
          false,
          MOST_PAST_DAYS,
          MOST_PAST_DAYS,
          FutureRepeats.ALL,
          ScheduledBesideDeadline.SHOWN,
          NamedWarning.FULL,
          true,
          true,
          false,
          DayOfWeek.MONDAY,
          NamedSpan.WEEK,
          7,
          20,
          60,
          30,
          Set.of(),
          ColorBy.CATEGORY,
          Map.of(),
          DimBlocked.DIM,
          DiaryDateStyle.AMERICAN,
          HabitPreferences.DEFAULTS,
          List.of());

  public AgendaPreferences {
    logMode = Set.copyOf(logMode);
    categoryColors = Copies.ordered(categoryColors);
    holidays = List.copyOf(holidays);
  }

  /** Returns these preferences with other records listed. */
  public AgendaPreferences withLogMode(Set<LogRecordKind> kinds) {
    return with(futureRepeats, scheduledBesideDeadline, kinds, habit, inactiveTimestamps);
  }

  /** Returns these preferences with habits listed otherwise. */
  public AgendaPreferences withHabit(HabitPreferences habit) {
    return with(futureRepeats, scheduledBesideDeadline, logMode, habit, inactiveTimestamps);
  }

  /** Returns these preferences with other repeats after today. */
  public AgendaPreferences withFutureRepeats(FutureRepeats repeats) {
    return with(repeats, scheduledBesideDeadline, logMode, habit, inactiveTimestamps);
  }

  /** Returns these preferences with scheduled dates beside deadlines listed otherwise. */
  public AgendaPreferences withScheduledBesideDeadline(ScheduledBesideDeadline scheduled) {
    return with(futureRepeats, scheduled, logMode, habit, inactiveTimestamps);
  }

  /** Returns these preferences with inactive timestamps listed or not. */
  public AgendaPreferences withInactiveTimestamps(boolean inactive) {
    return with(futureRepeats, scheduledBesideDeadline, logMode, habit, inactive);
  }

  private AgendaPreferences with(
      FutureRepeats futureRepeats,
      ScheduledBesideDeadline scheduledBesideDeadline,
      Set<LogRecordKind> logMode,
      HabitPreferences habit,
      boolean inactiveTimestamps) {
    return new AgendaPreferences(
        deadlineWarningDays,
        skipScheduledIfDone,
        skipDeadlineIfDone,
        skipTimestampIfDone,
        scheduledPastDays,
        deadlinePastDays,
        futureRepeats,
        scheduledBesideDeadline,
        warningIfScheduled,
        untimedLast,
        timeInHeadline,
        inactiveTimestamps,
        weekStart,
        defaultSpan,
        dayStartHour,
        dayEndHour,
        defaultEventMinutes,
        underWayMinutes,
        logMode,
        colorBy,
        categoryColors,
        dimBlocked,
        diaryDateStyle,
        habit,
        holidays);
  }

  /** Which repeats after today are listed. The date itself always is. */
  public enum FutureRepeats {
    /** Each of them: {@code true}. */
    ALL,
    /** The first one, unless the date itself is still to come: {@code "next"}. */
    NEXT,
    /** None: {@code false}. */
    NONE;

    /** The word of the preferences for {@link #NEXT}. */
    public static final String NEXT_WORD = "next";
  }

  /**
   * Whether an entry is listed for its scheduled date on a day that has its deadline too, as a
   * warning or not. A habit always is.
   */
  public enum ScheduledBesideDeadline {
    /** It is there twice: {@code false}. */
    SHOWN,
    /** It is there for its deadline only: {@code true}. */
    HIDDEN,
    /** The same, but only once the scheduled date is before today: {@code "not-today"}. */
    HIDDEN_IF_PAST;

    /** The word of the preferences for {@link #HIDDEN_IF_PAST}. */
    public static final String HIDDEN_IF_PAST_WORD = "not-today";
  }

  /** The warnings of the deadline of an entry that is scheduled too. */
  public sealed interface WarningIfScheduled {}

  /** Warnings that no number of days says. */
  public enum NamedWarning implements WarningIfScheduled {
    /** As for any deadline: {@code false}. */
    FULL,
    /** None: {@code true}. */
    NONE,
    /** Not before the scheduled date, nor earlier than the preferences say. */
    FROM_SCHEDULED;

    /** The word of the preferences for {@link #FROM_SCHEDULED}. */
    public static final String FROM_SCHEDULED_WORD = "pre-scheduled";
  }

  /** Warnings in the last days before the deadline only; at least 0. */
  public record LastDays(int count) implements WarningIfScheduled {}

  /** What gives an entry its colour in the calendar. */
  public enum ColorBy implements PreferenceWord {
    CATEGORY("category"),
    KEYWORD("keyword"),
    TAG("tag"),
    PRIORITY("priority"),
    FILE("file"),
    /** Every entry has the same colour. */
    NONE("none");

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
