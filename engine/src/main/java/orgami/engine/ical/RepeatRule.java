package orgami.engine.ical;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The days on which an event is repeated (RFC 5545 §3.3.10), for the usual rules. Any other rule is
 * refused as a whole: none is followed in part.
 *
 * @param until the last time at which the event may start
 * @param count how many times it takes place, the first one included
 * @param days empty if the rule does not say
 * @param monthDays from 1 to 31, or from -31 to -1, counted from the end of the month
 */
record RepeatRule(
    Frequency frequency,
    int interval,
    Optional<Moment> until,
    Optional<Integer> count,
    List<Weekday> days,
    Set<Integer> monthDays,
    Set<Integer> months,
    DayOfWeek weekStart) {
  enum Frequency {
    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY
  }

  /**
   * @param ordinal which one of the month or of the year, from the end if it is negative; 0 for all
   */
  record Weekday(int ordinal, DayOfWeek day) {}

  /** How many days are looked at to find the last one of a rule that has a count. */
  private static final int MOST_DAYS = 100_000;

  private static final int LAST_YEAR = 9999;
  private static final Set<String> KNOWN =
      Set.of("FREQ", "INTERVAL", "UNTIL", "COUNT", "BYDAY", "BYMONTHDAY", "BYMONTH", "WKST");
  private static final Pattern WEEKDAY = Pattern.compile("([+-]?\\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)");
  private static final Pattern NUMBER = Pattern.compile("[+-]?\\d{1,5}");

  RepeatRule {
    days = List.copyOf(days);
    monthDays = Set.copyOf(monthDays);
    months = Set.copyOf(months);
  }

  /** Returns the rule; nothing if a part of it is not understood. */
  static Optional<RepeatRule> of(String written) {
    Map<String, String> parts = new HashMap<>();
    for (String part : CalendarLine.upper(written).split(";")) {
      int equals = part.indexOf('=');
      if (part.isBlank()) {
        continue;
      }
      if (equals < 0
          || !KNOWN.contains(part.substring(0, equals))
          || parts.put(part.substring(0, equals), part.substring(equals + 1)) != null) {
        return Optional.empty();
      }
    }
    Optional<Frequency> frequency =
        Optional.ofNullable(parts.get("FREQ"))
            .flatMap(word ->
                List.of(Frequency.values()).stream()
                    .filter(one -> one.name().equals(word))
                    .findFirst());
    Optional<List<Integer>> interval = numbers(parts, "INTERVAL", 1, 99_999);
    Optional<List<Integer>> count = numbers(parts, "COUNT", 1, 99_999);
    Optional<List<Integer>> monthDays = numbers(parts, "BYMONTHDAY", -31, 31);
    Optional<List<Integer>> months = numbers(parts, "BYMONTH", 1, 12);
    Optional<List<Weekday>> days = weekdays(parts.get("BYDAY"));
    Optional<List<Weekday>> weekStart = weekdays(parts.get("WKST"));
    Optional<Moment> until =
        Optional.ofNullable(parts.get("UNTIL")).flatMap(text -> Moment.of(text, Optional.empty()));
    if (frequency.isEmpty()
        || interval.filter(list -> list.size() <= 1).isEmpty()
        || count.filter(list -> list.size() <= 1).isEmpty()
        || monthDays.filter(list -> !list.contains(0)).isEmpty()
        || months.isEmpty()
        || days.isEmpty()
        || weekStart.filter(list -> list.size() <= 1).isEmpty()
        || until.isPresent() != parts.containsKey("UNTIL")) {
      return Optional.empty();
    }
    boolean ordinals = days.get().stream().anyMatch(day -> day.ordinal() != 0);
    boolean withinMonth = frequency.get().compareTo(Frequency.MONTHLY) < 0;
    if (ordinals && withinMonth
        || frequency.get() == Frequency.WEEKLY && !monthDays.get().isEmpty()) {
      // They have no meaning there.
      return Optional.empty();
    }
    return Optional.of(
        new RepeatRule(
            frequency.get(),
            interval.get().stream().findFirst().orElse(1),
            until,
            count.get().stream().findFirst(),
            days.get(),
            new HashSet<>(monthDays.get()),
            new HashSet<>(months.get()),
            weekStart.get().stream().findFirst().map(Weekday::day).orElse(DayOfWeek.MONDAY)));
  }

  /** Returns the numbers of a part, none if it is not there; nothing if one is wrong. */
  private static Optional<List<Integer>> numbers(
      Map<String, String> parts, String key, int least, int most) {
    List<Integer> numbers = new ArrayList<>();
    if (parts.containsKey(key)) {
      for (String word : parts.get(key).split(",", -1)) {
        if (!NUMBER.matcher(word).matches()) {
          return Optional.empty();
        }
        int number = Integer.parseInt(word);
        if (number < least || number > most) {
          return Optional.empty();
        }
        numbers.add(number);
      }
    }
    return Optional.of(numbers);
  }

  private static Optional<List<Weekday>> weekdays(String written) {
    List<Weekday> days = new ArrayList<>();
    if (written != null) {
      for (String word : written.split(",", -1)) {
        Matcher matcher = WEEKDAY.matcher(word);
        if (!matcher.matches()) {
          return Optional.empty();
        }
        int ordinal = matcher.group(1) == null ? 0 : Integer.parseInt(matcher.group(1));
        if (matcher.group(1) != null && (ordinal == 0 || Math.abs(ordinal) > 53)) {
          return Optional.empty();
        }
        days.add(new Weekday(ordinal, day(matcher.group(2))));
      }
    }
    return Optional.of(days);
  }

  private static DayOfWeek day(String word) {
    return DayOfWeek.of(List.of("MO", "TU", "WE", "TH", "FR", "SA", "SU").indexOf(word) + 1);
  }

  /** Whether a start, on the clock of the event, is not too late. */
  boolean isInTime(LocalDateTime start, Moment first, Zone local) {
    return until
        .map(last ->
            last.wholeDay() || first.wholeDay()
                ? !start.toLocalDate().isAfter(last.time().toLocalDate())
                : !start.isAfter(last.on(first, local)))
        .orElse(true);
  }

  /**
   * Returns the last day of a rule that has a count, {@link LocalDate#MAX} without any; nothing if
   * it is too far to be looked for.
   */
  Optional<LocalDate> last(LocalDate start) {
    if (count.isEmpty()) {
      return Optional.of(LocalDate.MAX);
    }
    int left = count.get() - 1;
    LocalDate last = start;
    int looked = 0;
    Predicate<LocalDate> matcher = matcher(start);
    for (long step = 0; left > 0; step++) {
      LocalDate first = period(start, step);
      if (first.getYear() > LAST_YEAR) {
        // It never takes place as often.
        return Optional.of(LocalDate.MAX);
      }
      LocalDate end = end(first);
      for (LocalDate day = first; day.isBefore(end) && left > 0; day = next(day)) {
        if (++looked > MOST_DAYS) {
          return Optional.empty();
        }
        if (day.isAfter(start) && matcher.test(day)) {
          last = day;
          left--;
        }
      }
    }
    return Optional.of(last);
  }

  /**
   * Returns the days of the rule after the first day of the event, in order.
   *
   * @param start the first day of the event
   * @param from the first of the days wanted
   * @param to the last one
   */
  List<LocalDate> between(LocalDate start, LocalDate from, LocalDate to) {
    List<LocalDate> found = new ArrayList<>();
    Predicate<LocalDate> matcher = matcher(start);
    long passed =
        switch (frequency) {
          case DAILY -> ChronoUnit.DAYS.between(start, from);
          case WEEKLY -> ChronoUnit.WEEKS.between(start, from);
          case MONTHLY -> ChronoUnit.MONTHS.between(start, from);
          case YEARLY -> ChronoUnit.YEARS.between(start, from);
        };
    for (long step = Math.max(0, passed / interval - 1); ; step++) {
      LocalDate first = period(start, step);
      if (first.isAfter(to)) {
        return found;
      }
      LocalDate end = end(first);
      for (LocalDate day = first; day.isBefore(end); day = next(day)) {
        if (day.isAfter(start) && !day.isBefore(from) && !day.isAfter(to) && matcher.test(day)) {
          found.add(day);
        }
      }
    }
  }

  /** Returns the next day that is worth looking at: a month that the rule leaves out is not. */
  private LocalDate next(LocalDate day) {
    return months.isEmpty() || months.contains(day.getMonthValue())
        ? day.plusDays(1)
        : day.with(TemporalAdjusters.firstDayOfNextMonth());
  }

  /** Whether the first day is one of the rule itself. */
  boolean has(LocalDate start) {
    return matcher(start).test(start);
  }

  /** Whether nothing says when the last time is. */
  boolean isEndless() {
    return until.isEmpty() && count.isEmpty();
  }

  /** Returns the first day of a day, a week, a month or a year of the rule. */
  private LocalDate period(LocalDate start, long step) {
    long units = step * interval;
    return switch (frequency) {
      case DAILY -> start.plusDays(units);
      case WEEKLY -> start.with(TemporalAdjusters.previousOrSame(weekStart)).plusWeeks(units);
      case MONTHLY -> start.withDayOfMonth(1).plusMonths(units);
      case YEARLY -> start.withDayOfYear(1).plusYears(units);
    };
  }

  /** Returns the day after a day, a week, a month or a year. */
  private LocalDate end(LocalDate first) {
    return switch (frequency) {
      case DAILY -> first.plusDays(1);
      case WEEKLY -> first.plusWeeks(1);
      case MONTHLY -> first.plusMonths(1);
      case YEARLY -> first.plusYears(1);
    };
  }

  /** What the rule leaves open is as on the first day. */
  private Predicate<LocalDate> matcher(LocalDate start) {
    Predicate<LocalDate> matcher = _ -> true;
    if (!months.isEmpty()) {
      matcher = matcher.and(day -> months.contains(day.getMonthValue()));
    } else if (frequency == Frequency.YEARLY && days.isEmpty() && monthDays.isEmpty()) {
      matcher = matcher.and(day -> day.getMonth() == start.getMonth());
    }
    if (!monthDays.isEmpty()) {
      matcher =
          matcher.and(day ->
              monthDays.contains(day.getDayOfMonth())
                  || monthDays.contains(day.getDayOfMonth() - day.lengthOfMonth() - 1));
    }
    if (!days.isEmpty()) {
      return matcher.and(day -> days.stream().anyMatch(one -> isOn(one, day)));
    }
    if (!monthDays.isEmpty() || frequency == Frequency.DAILY) {
      return matcher;
    }
    return matcher.and(
        frequency == Frequency.WEEKLY
            ? day -> day.getDayOfWeek() == start.getDayOfWeek()
            : day -> day.getDayOfMonth() == start.getDayOfMonth());
  }

  private boolean isOn(Weekday weekday, LocalDate day) {
    if (day.getDayOfWeek() != weekday.day()) {
      return false;
    }
    if (weekday.ordinal() == 0) {
      return true;
    }
    boolean ofYear = frequency == Frequency.YEARLY && months.isEmpty();
    int place = ofYear ? day.getDayOfYear() : day.getDayOfMonth();
    int length = ofYear ? Year.of(day.getYear()).length() : YearMonth.from(day).lengthOfMonth();
    return weekday.ordinal() > 0
        ? (place - 1) / 7 + 1 == weekday.ordinal()
        : (length - place) / 7 + 1 == -weekday.ordinal();
  }
}
