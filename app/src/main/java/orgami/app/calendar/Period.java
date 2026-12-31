package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.CalendarPreferences;

/**
 * The days that a calendar shows as a whole.
 *
 * @param first the first of them, without those that a month shows of its neighbours
 * @param days how many there are if the kind is {@link Kind#THREE_DAYS}, whatever its name says
 */
public record Period(Kind kind, LocalDate first, int days) {
  /** How much a calendar shows. */
  public enum Kind {
    DAY,
    /** Some days, as many as the preferences say: three if they say nothing. */
    THREE_DAYS,
    WEEK,
    MONTH,
    YEAR,
    /** The days one under the other, without an end: a period is only how far a step goes. */
    LIST;

    /** Returns the word for it where it is remembered. */
    public String word() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Returns how the calendar shows a span of the preferences: the shortest period that holds as
     * many days, as it has not all those of Org.
     *
     * @param days how many {@link #THREE_DAYS} are
     */
    public static Kind of(AgendaPreferences.Span span, int days) {
      return switch (span) {
        case NamedSpan.DAY -> DAY;
        case NamedSpan.WEEK -> WEEK;
        case NamedSpan.FORTNIGHT, NamedSpan.MONTH -> MONTH;
        case NamedSpan.YEAR -> YEAR;
        case AgendaPreferences.Days(int count) ->
            count == 1
                ? DAY
                : count <= days ? THREE_DAYS : count <= 7 ? WEEK : count <= 31 ? MONTH : YEAR;
      };
    }

    /** Returns the kind of a view of the preferences. */
    public static Kind of(CalendarPreferences.View view) {
      return switch (view) {
        case DAY -> DAY;
        case DAYS -> THREE_DAYS;
        case WEEK -> WEEK;
        case MONTH -> MONTH;
        case YEAR -> YEAR;
        case LIST -> LIST;
      };
    }

    public static Optional<Kind> of(String word) {
      return Arrays.stream(values()).filter(kind -> kind.word().equals(word)).findFirst();
    }
  }

  /**
   * Returns the period of a day; some days begin with it.
   *
   * @param days how many {@link Kind#THREE_DAYS} are
   */
  public static Period of(Kind kind, LocalDate day, DayOfWeek weekStart, int days) {
    return new Period(
        kind,
        switch (kind) {
          case DAY, THREE_DAYS, LIST -> day;
          case WEEK -> day.with(TemporalAdjusters.previousOrSame(weekStart));
          case MONTH -> day.withDayOfMonth(1);
          case YEAR -> day.withDayOfYear(1);
        },
        days);
  }

  /** Returns the first day of the period that comes so many periods later. */
  private LocalDate later(int periods) {
    return switch (kind) {
      case DAY -> first.plusDays(periods);
      case THREE_DAYS -> first.plusDays((long) days * periods);
      case WEEK, LIST -> first.plusWeeks(periods);
      case MONTH -> first.plusMonths(periods);
      case YEAR -> first.plusYears(periods);
    };
  }

  /** Returns the period that comes so many periods later, or before. */
  public Period plus(int periods) {
    return new Period(kind, later(periods), days);
  }

  public LocalDate last() {
    return later(1).minusDays(1);
  }

  public boolean contains(LocalDate day) {
    return !day.isBefore(first) && !day.isAfter(last());
  }

  /** Returns the day of this period that has the place of a day in another one of its kind. */
  public LocalDate like(LocalDate day, Period other) {
    return switch (kind) {
      case DAY, THREE_DAYS, WEEK, LIST ->
          first.plusDays(day.toEpochDay() - other.first.toEpochDay());
      case MONTH -> in(YearMonth.from(first), day);
      case YEAR -> in(YearMonth.of(first.getYear(), day.getMonth()), day);
    };
  }

  private static LocalDate in(YearMonth month, LocalDate day) {
    return month.atDay(Math.min(day.getDayOfMonth(), month.lengthOfMonth()));
  }

  /** Returns the title of the period. */
  public String title(Messages messages, LocalDate today) {
    DateWords words = new DateWords(messages, today);
    return switch (kind) {
      case DAY -> words.title(first);
      case THREE_DAYS ->
          messages.text(
              "calendar.window.days",
              first.getYear() == last().getYear()
                  // The year is said once.
                  ? messages.text("date.short", first.getDayOfMonth(), month(messages, first))
                  : longDate(messages, first),
              longDate(messages, last()));
      case WEEK -> {
        LocalDate middle = middle();
        yield messages.text(
            "calendar.window.week",
            MonthGridModel.weekNumber(first),
            messages.text("month." + middle.getMonthValue()),
            Integer.toString(middle.getYear()));
      }
      case MONTH, LIST -> words.month(YearMonth.from(first));
      case YEAR -> Integer.toString(first.getYear());
    };
  }

  /** Returns shorter forms of the title, the longest first, for a place without room for it. */
  public List<String> shorterTitles(Messages messages, LocalDate today) {
    return switch (kind) {
      case DAY -> new DateWords(messages, today).shorterTitles(first);
      case WEEK -> {
        LocalDate middle = middle();
        String number = messages.text("months.week", MonthGridModel.weekNumber(first));
        yield List.of(
            messages.text(
                "calendar.window.week",
                MonthGridModel.weekNumber(first),
                month(messages, middle),
                Integer.toString(middle.getYear())),
            number);
      }
      case MONTH, LIST -> {
        String name = month(messages, first);
        yield List.of(
            messages.text(
                "date.month",
                Character.toUpperCase(name.charAt(0)) + name.substring(1),
                Integer.toString(first.getYear())));
      }
      case THREE_DAYS ->
          List.of(
              messages.text(
                  "calendar.window.days",
                  messages.text("date.short", first.getDayOfMonth(), month(messages, first)),
                  messages.text("date.short", last().getDayOfMonth(), month(messages, last()))));
      case YEAR -> List.of();
    };
  }

  /** A week is in the month that has most of it, as it is in the year. */
  private LocalDate middle() {
    return first.with(TemporalAdjusters.nextOrSame(DayOfWeek.THURSDAY));
  }

  private static String longDate(Messages messages, LocalDate day) {
    return messages.text(
        "date.short-year",
        day.getDayOfMonth(),
        month(messages, day),
        Integer.toString(day.getYear()));
  }

  private static String month(Messages messages, LocalDate day) {
    return messages.text("month.short." + day.getMonthValue());
  }
}
