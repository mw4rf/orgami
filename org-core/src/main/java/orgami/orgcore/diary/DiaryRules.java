package orgami.orgcore.diary;

import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.IsoFields;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import orgami.orgcore.diary.DiaryArgument.Constant;
import orgami.orgcore.diary.DiaryArgument.OneOf;
import orgami.orgcore.diary.DiaryArgument.Whole;

/**
 * The days of each form, computed as the functions of Emacs do ({@code diary-lib.el}, {@code
 * calendar.el}, {@code org-agenda.el}), also for numbers that make no date. Established by the
 * oracle: {@code agenda/diary-forms.org} under each order of the dates, and {@code
 * agenda/diary-refused.org}.
 */
final class DiaryRules {
  /** The number of 1970-01-01 when 1 January of year 1 is 1. */
  private static final long EPOCH = 719_163;

  /** What an anniversary without year is said to be. */
  private static final long UNKNOWN_YEARS = 100;

  /** The days of a form. */
  interface Days {
    /**
     * Returns the number that the text may show, for a day that has the entry: years or
     * repetitions, 0 for the forms that have none.
     */
    OptionalLong on(LocalDate day);

    /** Returns false only if no day of a year has the entry; it saves looking at each of them. */
    default boolean mayBeIn(int year) {
      return true;
    }

    /** Returns the same days, all of which are in these years. */
    default Days in(IntPredicate years) {
      Days days = this;
      return new Days() {
        @Override
        public OptionalLong on(LocalDate day) {
          return days.on(day);
        }

        @Override
        public boolean mayBeIn(int year) {
          return years.test(year);
        }
      };
    }
  }

  /** The three arguments of a date, in the order of the calendar. */
  private record Parts(DiaryArgument year, DiaryArgument month, DiaryArgument day) {
    /** Returns the date as a number of days; nothing if Emacs refuses it. */
    private OptionalLong absolute() {
      // There was no year zero; the years before it are left to Emacs.
      return year instanceof Whole(long y)
              && month instanceof Whole(long m)
              && day instanceof Whole(long d)
              && y > 0
          ? OptionalLong.of(DiaryRules.absolute(y, m, d))
          : OptionalLong.empty();
    }
  }

  private DiaryRules() {}

  static Optional<Days> of(DiaryExpression expression, DateOrder order) {
    List<DiaryArgument> all = expression.arguments();
    return switch (expression.form()) {
      case ORG_ANNIVERSARY -> anniversary(date(all, 0, DateOrder.YEAR_MONTH_DAY));
      case DIARY_ANNIVERSARY -> anniversary(date(all, 0, order));
      case DIARY_FLOAT -> weekday(all);
      case DIARY_BLOCK -> block(date(all, 0, order), date(all, 3, order));
      case DIARY_CYCLIC -> cycle(all.getFirst(), date(all, 1, order));
      case DIARY_DATE -> dates(date(all, 0, order));
      case ORG_CLASS -> lessons(all);
    };
  }

  /** Returns the date that starts at an argument; one that is left out is {@code nil}. */
  private static Parts date(List<DiaryArgument> all, int from, DateOrder order) {
    DiaryArgument first = argument(all, from);
    DiaryArgument second = argument(all, from + 1);
    DiaryArgument third = argument(all, from + 2);
    return switch (order) {
      case MONTH_DAY_YEAR -> new Parts(third, first, second);
      case DAY_MONTH_YEAR -> new Parts(third, second, first);
      case YEAR_MONTH_DAY -> new Parts(first, second, third);
    };
  }

  private static DiaryArgument argument(List<DiaryArgument> all, int index) {
    return index < all.size() ? all.get(index) : Constant.NIL;
  }

  /** 29 February is 1 March in the other years. */
  private static Optional<Days> anniversary(Parts date) {
    if (!(date.month() instanceof Whole(long month))
        || !(date.day() instanceof Whole(long day))
        || !(date.year() instanceof Whole || date.year() == Constant.NIL)) {
      return Optional.empty();
    }
    Days days =
        on -> {
          boolean moved = month == 2 && day == 29 && !on.isLeapYear();
          long years =
              date.year() instanceof Whole(long year) ? on.getYear() - year : UNKNOWN_YEARS;
          return numbered(
              years > 0
                  && on.getMonthValue() == (moved ? 3 : month)
                  && on.getDayOfMonth() == (moved ? 1 : day),
              years);
        };
    return Optional.of(days.in(in -> !(date.year() instanceof Whole(long year)) || in > year));
  }

  private static Optional<Days> block(Parts from, Parts to) {
    OptionalLong first = from.absolute();
    OptionalLong last = to.absolute();
    return first.isEmpty() || last.isEmpty()
        ? Optional.empty()
        : Optional.of(between(first.getAsLong(), last.getAsLong()));
  }

  private static Days between(long first, long last) {
    Days days = on -> isBetween(first, on, last);
    return days.in(year -> first <= lastDay(year) && lastDay(year - 1) < last);
  }

  private static Optional<Days> cycle(DiaryArgument length, Parts date) {
    OptionalLong start = date.absolute();
    if (!(length instanceof Whole(long days)) || days <= 0 || start.isEmpty()) {
      return Optional.empty();
    }
    long first = start.getAsLong();
    Days cycle =
        on -> {
          long passed = absolute(on) - first;
          return numbered(passed >= 0 && passed % days == 0, passed / days);
        };
    return Optional.of(
        cycle.in(year ->
            first <= lastDay(year)
                && Math.floorDiv(lastDay(year) - first, days)
                    > Math.floorDiv(Math.max(lastDay(year - 1) - first, -1), days)));
  }

  private static Optional<Days> dates(Parts date) {
    Optional<LongPredicate> year = values(date.year());
    Optional<LongPredicate> month = values(date.month());
    Optional<LongPredicate> day = values(date.day());
    if (year.isEmpty() || month.isEmpty() || day.isEmpty()) {
      return Optional.empty();
    }
    Predicate<LocalDate> inYear =
        on -> month.get().test(on.getMonthValue()) && day.get().test(on.getDayOfMonth());
    Days days = on -> plain(year.get().test(on.getYear()) && inYear.test(on));
    boolean inLeapYear = hasDay(2024, inYear);
    boolean inOtherYear = hasDay(2023, inYear);
    return Optional.of(
        days.in(on -> year.get().test(on) && (Year.isLeap(on) ? inLeapYear : inOtherYear)));
  }

  private static boolean hasDay(int year, Predicate<LocalDate> days) {
    LocalDate first = LocalDate.of(year, 1, 1);
    return first.datesUntil(first.plusYears(1)).anyMatch(days);
  }

  /** Any number for {@code t}, none for {@code nil}. */
  private static Optional<LongPredicate> values(DiaryArgument argument) {
    return switch (argument) {
      case Whole(long value) -> Optional.of(number -> number == value);
      case OneOf(List<Long> values) -> Optional.of(values::contains);
      case Constant.TRUE -> Optional.of(_ -> true);
      case Constant.NIL -> Optional.of(_ -> false);
      case Constant.TEXT -> Optional.empty();
    };
  }

  /**
   * A day of the week, counted from a day of a month forward or, below zero, backward. The day of
   * the month from which a given day is counted is one of seven, of one month or of two.
   */
  private static Optional<Days> weekday(List<DiaryArgument> all) {
    Optional<LongPredicate> months = values(all.get(0));
    DiaryArgument from = argument(all, 3);
    if (months.isEmpty()
        || !(all.get(1) instanceof Whole(long weekday))
        || !(all.get(2) instanceof Whole(long rank))
        || !(from instanceof Whole || from == Constant.NIL)) {
      return Optional.empty();
    }
    return Optional.of(on -> {
      if (dayOfWeek(on) != weekday) {
        return OptionalLong.empty();
      }
      LocalDate last = on.plusDays(rank > 0 ? 7 * (1 - rank) : rank < 0 ? 7 * -rank - 1 : 13);
      LocalDate first = last.minusDays(6);
      boolean fromFirst = months.get().test(first.getMonthValue());
      boolean fromLast = months.get().test(last.getMonthValue());
      boolean here =
          first.getMonthValue() == last.getMonthValue()
              ? fromFirst
                  && first.getDayOfMonth() <= base(from, rank, first)
                  && base(from, rank, first) <= last.getDayOfMonth()
              : fromFirst && first.getDayOfMonth() <= base(from, rank, first)
                  || fromLast && base(from, rank, last) <= last.getDayOfMonth();
      return plain(here);
    });
  }

  /** Returns the day of a month from which one counts: the first or the last if none is given. */
  private static long base(DiaryArgument from, long rank, LocalDate month) {
    return from instanceof Whole(long day) ? day : rank > 0 ? 1 : month.lengthOfMonth();
  }

  private static Optional<Days> lessons(List<DiaryArgument> all) {
    OptionalLong first = date(all, 0, DateOrder.YEAR_MONTH_DAY).absolute();
    OptionalLong last = date(all, 3, DateOrder.YEAR_MONTH_DAY).absolute();
    List<DiaryArgument> without = all.subList(7, all.size());
    // Other values name holidays of Emacs, which orgami does not know.
    if (first.isEmpty()
        || last.isEmpty()
        || !(all.get(6) instanceof Whole(long weekday))
        || !without.stream().allMatch(Whole.class::isInstance)) {
      return Optional.empty();
    }
    Days period = between(first.getAsLong(), last.getAsLong());
    Days days =
        on ->
            dayOfWeek(on) == weekday
                    && !without.contains(new Whole(on.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)))
                ? period.on(on)
                : OptionalLong.empty();
    return Optional.of(days.in(period::mayBeIn));
  }

  private static OptionalLong isBetween(long first, LocalDate day, long last) {
    long number = absolute(day);
    return plain(first <= number && number <= last);
  }

  private static OptionalLong plain(boolean here) {
    return numbered(here, 0);
  }

  private static OptionalLong numbered(boolean here, long number) {
    return here ? OptionalLong.of(number) : OptionalLong.empty();
  }

  /** Returns 0 for Sunday. */
  private static int dayOfWeek(LocalDate day) {
    return day.getDayOfWeek().getValue() % 7;
  }

  private static long absolute(LocalDate day) {
    return day.toEpochDay() + EPOCH;
  }

  private static long lastDay(int year) {
    return absolute(LocalDate.of(year, 12, 31));
  }

  /**
   * {@code calendar-absolute-from-gregorian}, for a year from 1 on: a month or a day that does not
   * exist gives another date, and not always the one that it would overflow to.
   */
  private static long absolute(long year, long month, long day) {
    long before = year - 1;
    long number = day + 31 * (month - 1);
    if (month > 2) {
      boolean leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0);
      number += (leap ? 1 : 0) - (23 + 4 * month) / 10;
    }
    return number + 365 * before + before / 4 - before / 100 + before / 400;
  }
}
