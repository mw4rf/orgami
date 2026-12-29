package orgami.engine.query;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A day or a period of the calendar, as a query names it. */
public sealed interface DateExpression {
  /** Returns the days it stands for. */
  Days days(LocalDate today, DayOfWeek weekStart);

  /** Returns its spelling in a query. */
  String print();

  /** A unit of time and the letter that writes it. */
  enum Unit {
    DAY('d'),
    WEEK('w'),
    MONTH('m'),
    YEAR('y');

    private final char letter;

    Unit(char letter) {
      this.letter = letter;
    }

    private static Unit of(char letter) {
      for (Unit unit : values()) {
        if (unit.letter == letter) {
          return unit;
        }
      }
      throw new IllegalArgumentException("no unit " + letter);
    }

    private LocalDate add(LocalDate date, int amount) {
      return switch (this) {
        case DAY -> date.plusDays(amount);
        case WEEK -> date.plusWeeks(amount);
        case MONTH -> date.plusMonths(amount);
        case YEAR -> date.plusYears(amount);
      };
    }
  }

  /** {@code 2026-12-02}, a year from 0 to 9999. */
  record Day(LocalDate date) implements DateExpression {
    public Day {
      checkYear(date.getYear());
    }

    @Override
    public Days days(LocalDate today, DayOfWeek weekStart) {
      return Days.of(date);
    }

    @Override
    public String print() {
      return date.toString();
    }
  }

  /** {@code 2026-12}. */
  record Month(YearMonth month) implements DateExpression {
    public Month {
      checkYear(month.getYear());
    }

    @Override
    public Days days(LocalDate today, DayOfWeek weekStart) {
      return new Days(month.atDay(1), month.atEndOfMonth());
    }

    @Override
    public String print() {
      return month.toString();
    }
  }

  /** {@code 2026}. */
  record WholeYear(int year) implements DateExpression {
    public WholeYear {
      checkYear(year);
    }

    @Override
    public Days days(LocalDate today, DayOfWeek weekStart) {
      return new Days(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
    }

    @Override
    public String print() {
      return String.format(Locale.ROOT, "%04d", year);
    }
  }

  /**
   * One day counted from today: {@code today}, {@code +7d}, {@code -2w}. A month or a year that has
   * no such day gives its last one.
   *
   * @param amount at most four digits
   */
  record Relative(int amount, Unit unit) implements DateExpression {
    static final Relative TODAY = new Relative(0, Unit.DAY);

    public Relative {
      if (Math.abs(amount) > 9999) {
        throw new IllegalArgumentException("more than four digits");
      }
    }

    @Override
    public Days days(LocalDate today, DayOfWeek weekStart) {
      return Days.of(unit.add(today, amount));
    }

    @Override
    public String print() {
      return equals(TODAY) ? "today" : (amount < 0 ? "" : "+") + amount + unit.letter;
    }
  }

  /**
   * The period that today is in, the one before or the one after: {@code this-week}, {@code
   * last-month}, {@code next-year}.
   *
   * @param unit not a day
   */
  record Period(Which which, Unit unit) implements DateExpression {
    /** Which one, counted from the current one. */
    public enum Which {
      LAST,
      THIS,
      NEXT
    }

    public Period {
      if (unit == Unit.DAY) {
        throw new IllegalArgumentException("a day is no period");
      }
    }

    @Override
    public Days days(LocalDate today, DayOfWeek weekStart) {
      LocalDate inside = unit.add(today, which.ordinal() - 1);
      return switch (unit) {
        case WEEK -> {
          LocalDate first = inside.with(TemporalAdjusters.previousOrSame(weekStart));
          yield new Days(first, first.plusDays(6));
        }
        case MONTH -> {
          YearMonth month = YearMonth.from(inside);
          yield new Days(month.atDay(1), month.atEndOfMonth());
        }
        case YEAR -> {
          Year year = Year.from(inside);
          yield new Days(year.atDay(1), year.atDay(year.length()));
        }
        case DAY -> throw new IllegalStateException("a day is no period");
      };
    }

    @Override
    public String print() {
      return (which + "-" + unit).toLowerCase(Locale.ROOT);
    }
  }

  private static void checkYear(int year) {
    if (year < 0 || year > 9999) {
      throw new IllegalArgumentException("a year has four digits");
    }
  }

  /** Reads a day or a period; nothing if the text is neither, or not in the calendar. */
  static Optional<DateExpression> parse(String text) {
    Matcher relative = DatePatterns.RELATIVE.matcher(text);
    if (relative.matches()) {
      int amount = Integer.parseInt(relative.group(1));
      return Optional.of(new Relative(amount, Unit.of(relative.group(2).charAt(0))));
    }
    Matcher period = DatePatterns.PERIOD.matcher(text);
    if (period.matches()) {
      return Optional.of(
          new Period(
              Period.Which.valueOf(period.group(1).toUpperCase(Locale.ROOT)),
              Unit.valueOf(period.group(2).toUpperCase(Locale.ROOT))));
    }
    Matcher date = DatePatterns.DATE.matcher(text);
    if (date.matches()) {
      return calendar(
          Integer.parseInt(date.group(1)), number(date.group(2)), number(date.group(3)));
    }
    return switch (text) {
      case "today" -> Optional.of(Relative.TODAY);
      case "tomorrow" -> Optional.of(new Relative(1, Unit.DAY));
      case "yesterday" -> Optional.of(new Relative(-1, Unit.DAY));
      default -> Optional.empty();
    };
  }

  private static Optional<Integer> number(String digits) {
    return Optional.ofNullable(digits).map(Integer::valueOf);
  }

  private static Optional<DateExpression> calendar(
      int year, Optional<Integer> month, Optional<Integer> day) {
    if (month.isEmpty()) {
      return Optional.of(new WholeYear(year));
    }
    if (month.get() < 1 || month.get() > 12) {
      return Optional.empty();
    }
    YearMonth yearMonth = YearMonth.of(year, month.get());
    if (day.isEmpty()) {
      return Optional.of(new Month(yearMonth));
    }
    return yearMonth.isValidDay(day.get())
        ? Optional.of(new Day(yearMonth.atDay(day.get())))
        : Optional.empty();
  }
}

/** An interface has no private constant. */
final class DatePatterns {
  static final Pattern RELATIVE = Pattern.compile("([+-][0-9]{1,4})([dwmy])");
  static final Pattern PERIOD = Pattern.compile("(this|last|next)-(week|month|year)");
  static final Pattern DATE = Pattern.compile("([0-9]{4})(?:-([0-9]{2})(?:-([0-9]{2}))?)?");

  private DatePatterns() {}
}
