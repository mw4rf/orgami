package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/** An item of {@code agenda.holiday}: a day of each year that has a name. */
public record Holiday(String name, Rule rule) {
  /** How its day is given. */
  public sealed interface Rule {}

  /** {@code date}: the same date each year. 29 February is a day of the leap years only. */
  public record OnDate(MonthDay date) implements Rule {}

  /**
   * {@code float}: a day of the week in a month.
   *
   * @param month 1 to 12
   * @param rank 1 to 5 from the start of the month, -1 to -5 from its end. A month without a fifth
   *     one has no such day
   */
  public record OnWeekday(int month, DayOfWeek weekday, int rank) implements Rule {}

  /**
   * {@code easter}: a day counted from Easter Sunday of the Gregorian calendar.
   *
   * @param days after it; negative before it
   */
  public record FromEaster(int days) implements Rule {}

  /** Returns its days in a period, whose last day counts, in order. */
  public List<LocalDate> between(LocalDate first, LocalDate last) {
    // A day counted from Easter may be in another year.
    return IntStream.rangeClosed(first.getYear() - 1, last.getYear() + 1)
        .mapToObj(this::in)
        .flatMap(Optional::stream)
        .filter(day -> !day.isBefore(first) && !day.isAfter(last))
        .toList();
  }

  private Optional<LocalDate> in(int year) {
    return switch (rule) {
      case OnDate(MonthDay date) ->
          date.isValidYear(year) ? Optional.of(date.atYear(year)) : Optional.empty();
      case OnWeekday(int month, DayOfWeek weekday, int rank) -> {
        YearMonth of = YearMonth.of(year, month);
        LocalDate day = of.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(rank, weekday));
        yield YearMonth.from(day).equals(of) ? Optional.of(day) : Optional.empty();
      }
      case FromEaster(int days) -> Optional.of(easter(year).plusDays(days));
    };
  }

  /** The anonymous Gregorian computus. */
  private static LocalDate easter(int year) {
    int golden = Math.floorMod(year, 19);
    int century = Math.floorDiv(year, 100);
    int rest = Math.floorMod(year, 100);
    int moon =
        Math.floorMod(
            19 * golden + century - century / 4 - (century - (century + 8) / 25 + 1) / 3 + 15, 30);
    int sunday = Math.floorMod(32 + 2 * (century % 4) + 2 * (rest / 4) - moon - rest % 4, 7);
    int late = (golden + 11 * moon + 22 * sunday) / 451;
    int number = moon + sunday - 7 * late + 114;
    return LocalDate.of(year, number / 31, number % 31 + 1);
  }
}
