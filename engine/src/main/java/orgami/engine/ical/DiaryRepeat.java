package orgami.engine.ical;

import java.time.LocalDate;
import java.time.Month;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryArgument;
import orgami.orgcore.diary.DiaryArgument.Constant;
import orgami.orgcore.diary.DiaryArgument.OneOf;
import orgami.orgcore.diary.DiaryArgument.Whole;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.diary.DiaryRule;

/**
 * The days of an expression of the diary as a rule of a calendar, for the expressions whose days
 * are exactly those of a rule. Emacs writes the rules of this shape too ({@code
 * diary-icalendar.el}; oracle {@code agenda/diary-forms.org.*.ical}), but also some that have other
 * days than its agenda: for 29 February, for the fifth weekday of a month, and for the year of
 * birth of an anniversary, which the agenda leaves out. Here the agenda is right.
 *
 * @param first the first day, which is one of the rule
 * @param rule without its end; nothing if there is one day only
 * @param last the last day, if there is one
 */
record DiaryRepeat(LocalDate first, Optional<String> rule, Optional<LocalDate> last) {
  private static final List<String> WEEKDAYS = List.of("SU", "MO", "TU", "WE", "TH", "FR", "SA");
  private static final int MONTHS = 12;
  private static final int LONGEST_MONTH = 31;

  /** Every month has as many of each day of the week. */
  private static final int SURE_WEEKS = 4;

  private record Parts(DiaryArgument year, DiaryArgument month, DiaryArgument day) {}

  /**
   * Returns the rule of an expression; nothing if there is none, or no day.
   *
   * @param days those of the expression in this order of the dates
   * @param nextDay whether its time is after midnight, so that the event is on the day after each
   *     of the days: a rule that names days or months would then be wrong
   */
  static Optional<DiaryRepeat> of(
      DiaryExpression expression,
      DateOrder order,
      DiaryRule days,
      LocalDate today,
      boolean nextDay) {
    List<DiaryArgument> all = expression.arguments();
    // As Emacs does for what has no start (diary-icalendar-recurring-start-year).
    LocalDate recent = LocalDate.of(Math.max(1, today.getYear() - 1), 1, 1);
    return switch (expression.form()) {
      case ORG_ANNIVERSARY ->
          anniversary(date(all, DateOrder.YEAR_MONTH_DAY), days, recent, nextDay);
      case DIARY_ANNIVERSARY -> anniversary(date(all, order), days, recent, nextDay);
      case DIARY_FLOAT -> nextDay ? Optional.empty() : weekday(all, days, recent);
      case DIARY_BLOCK -> bounded(days, "FREQ=DAILY");
      case DIARY_CYCLIC ->
          all.getFirst() instanceof Whole(long length)
              ? endless(days, LocalDate.MIN, "FREQ=DAILY" + interval(length))
              : Optional.empty();
      case DIARY_DATE -> nextDay ? Optional.empty() : dates(date(all, order), days, recent);
      case ORG_CLASS ->
          // The arguments after the day of the week are weeks without lesson.
          all.size() > 7 ? Optional.empty() : bounded(days, "FREQ=WEEKLY");
    };
  }

  private static Optional<DiaryRepeat> endless(DiaryRule days, LocalDate from, String rule) {
    return days.next(from)
        .map(first -> new DiaryRepeat(first, Optional.of(rule), Optional.empty()));
  }

  private static Optional<DiaryRepeat> bounded(DiaryRule days, String rule) {
    Optional<LocalDate> last = days.previous(LocalDate.MAX);
    return days.next(LocalDate.MIN)
        .map(first ->
            last.get().equals(first)
                ? new DiaryRepeat(first, Optional.empty(), Optional.empty())
                : new DiaryRepeat(first, Optional.of(rule), last));
  }

  private static Optional<DiaryRepeat> anniversary(
      Parts date, DiaryRule days, LocalDate recent, boolean nextDay) {
    boolean everyYear =
        date.month() instanceof Whole(long month)
            && date.day() instanceof Whole(long day)
            && month >= 1
            && month <= MONTHS
            && day >= 1
            && day <= Month.of((int) month).minLength()
            // The day after it is not the same one each year.
            && !(nextDay && month == 2 && day == 28);
    if (!everyYear) {
      return Optional.empty();
    }
    boolean hasStart = date.year() instanceof Whole(long year) && year > 0;
    return endless(days, hasStart ? LocalDate.MIN : recent, "FREQ=YEARLY");
  }

  private static Optional<DiaryRepeat> weekday(
      List<DiaryArgument> all, DiaryRule days, LocalDate recent) {
    boolean simple =
        all.get(1) instanceof Whole(long weekday)
            && all.get(2) instanceof Whole(long rank)
            && weekday >= 0
            && weekday < WEEKDAYS.size()
            && rank != 0
            && Math.abs(rank) <= SURE_WEEKS
            && (all.size() == 3 || all.get(3) == Constant.NIL);
    if (!simple) {
      return Optional.empty();
    }
    long rank = ((Whole) all.get(2)).value();
    String weekday = WEEKDAYS.get((int) ((Whole) all.get(1)).value());
    return endless(
        days, recent, "FREQ=MONTHLY;BYDAY=" + rank + weekday + part("BYMONTH", all.get(0), MONTHS));
  }

  private static Optional<DiaryRepeat> dates(Parts date, DiaryRule days, LocalDate recent) {
    String rule =
        date.day() == Constant.TRUE
            ? "FREQ=DAILY"
            : "FREQ=MONTHLY" + part("BYMONTHDAY", date.day(), LONGEST_MONTH);
    rule += part("BYMONTH", date.month(), MONTHS);
    return date.year() == Constant.TRUE
        ? endless(days, recent, rule)
        : date.year() instanceof Whole ? bounded(days, rule) : Optional.empty();
  }

  /** Writes the values of an argument that has some; the others are never the number of a day. */
  private static String part(String name, DiaryArgument argument, int most) {
    LongStream values =
        switch (argument) {
          case Whole(long value) -> LongStream.of(value);
          case OneOf(List<Long> list) -> list.stream().mapToLong(Long::longValue);
          case Constant _ -> LongStream.empty();
        };
    String written =
        values
            .filter(value -> value >= 1 && value <= most)
            .distinct()
            .sorted()
            .mapToObj(Long::toString)
            .collect(Collectors.joining(","));
    return written.isEmpty() ? "" : ";" + name + "=" + written;
  }

  private static String interval(long length) {
    return length == 1 ? "" : ";INTERVAL=" + length;
  }

  /** Returns the date at the start of the arguments; one that is left out is {@code nil}. */
  private static Parts date(List<DiaryArgument> all, DateOrder order) {
    DiaryArgument first = all.get(0);
    DiaryArgument second = all.get(1);
    DiaryArgument third = all.size() > 2 ? all.get(2) : Constant.NIL;
    return switch (order) {
      case MONTH_DAY_YEAR -> new Parts(third, first, second);
      case DAY_MONTH_YEAR -> new Parts(third, second, first);
      case YEAR_MONTH_DAY -> new Parts(first, second, third);
    };
  }

  /** Describes the days only. */
  @Override
  public String toString() {
    return "DiaryRepeat[first=" + first + ", last=" + last + "]";
  }
}
