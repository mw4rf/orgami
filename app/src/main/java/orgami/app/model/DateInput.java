package orgami.app.model;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import orgami.app.i18n.Messages;
import orgami.app.write.DateDraft;
import orgami.app.write.DateDraft.Shift;
import orgami.app.write.DateDraft.Times;
import orgami.engine.operations.When;
import orgami.engine.query.DateExpression;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/**
 * Reads what the user types for a date and a time, in the manner of the date prompt of Org
 * (plan/UI.md §6): {@code +3d}, {@code fri}, {@code 15}, {@code 14:00-15:30}, {@code 2026-12-02}.
 * Dates that a query has too are read by {@link DateExpression}. Names of days and months are those
 * of the interface and the English ones, from three letters on. A date without year or month is the
 * next one from today on, unless the preferences say otherwise. It reads no clock.
 */
public final class DateInput {
  /** What was typed. */
  public sealed interface Reading {}

  /**
   * It is understood.
   *
   * @param day nothing if no day was typed
   * @param times nothing if no time was typed
   */
  public record Typed(Optional<LocalDate> day, Optional<Times> times) implements Reading {}

  /**
   * It is not.
   *
   * @param word the part in question
   */
  public record Rejected(Problem problem, String word) implements Reading {
    /** What the user types never reaches a log. */
    @Override
    public String toString() {
      return "Rejected[" + problem + "]";
    }
  }

  /** Why a text is not a date and a time. */
  public enum Problem {
    UNKNOWN,
    NO_SUCH_DAY,
    /** A week, a month or a year. */
    SEVERAL_DAYS,
    /** A name that several start with. */
    AMBIGUOUS,
    INVALID_TIME,
    SEVERAL_TIMES;

    public String key() {
      return "popover.date.problem." + name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  private static final String CLOCK = "(\\d{1,2})(?::(\\d\\d)|h(\\d\\d)?|(?::(\\d\\d))?(am|pm))";
  private static final Pattern TIME = Pattern.compile(CLOCK);
  private static final Pattern TIMES =
      Pattern.compile(
          "(?<start>"
              + CLOCK
              + ")(?:-(?<end>"
              + CLOCK
              + ")|\\+(?<hours>\\d{1,2})(?::(?<minutes>\\d\\d))?)?");

  /** What was meant as a time, whether it is one or not. */
  private static final Pattern LIKE_TIME = Pattern.compile("\\d+(?::|h|[ap]m).*");

  private static final Pattern FROM_SHOWN = Pattern.compile("(\\+\\+|--)(\\d{1,4})([dwmy]?)");
  private static final Pattern DAYS = Pattern.compile("[+-]\\d{1,4}");
  private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})-(\\d{1,2})");
  private static final Pattern DOTTED = Pattern.compile("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})?");
  private static final Pattern DAY_NUMBER = Pattern.compile("\\d{1,2}");
  private static final Pattern YEAR = Pattern.compile("\\d{4}");
  private static final Pattern MARKS = Pattern.compile("\\p{M}+");

  /** The space before the half of the day, with which the interface shows a time. */
  private static final Pattern BEFORE_HALF = Pattern.compile("(?<=\\d)\\s+(?=[ap]m\\b)");

  private static final int NAME_LETTERS = 3;

  private final Messages messages;
  private final LocalDate today;
  private final LocalDate shown;

  /**
   * @param shown the date to change, from which {@code ++2d} counts; today if there is none
   */
  public DateInput(Messages messages, LocalDate today, LocalDate shown) {
    this.messages = messages;
    this.today = today;
    this.shown = shown;
  }

  /** Reads a text; nothing typed is understood as neither a day nor a time. */
  public Reading read(String text) {
    // A range is shown with the dash of the language, and may be copied from there.
    String plain = plain(text).replaceAll("\\s*–\\s*", "-");
    List<String> days = new ArrayList<>();
    Optional<Times> times = Optional.empty();
    for (String word : plain.isEmpty() ? new String[0] : plain.split("\\s+")) {
      if (!LIKE_TIME.matcher(word).matches()) {
        days.add(word);
        continue;
      }
      if (times.isPresent()) {
        return new Rejected(Problem.SEVERAL_TIMES, word);
      }
      times = times(word);
      if (times.isEmpty()) {
        return new Rejected(Problem.INVALID_TIME, word);
      }
    }
    if (days.isEmpty()) {
      return new Typed(Optional.empty(), times);
    }
    return switch (day(days)) {
      case Typed(Optional<LocalDate> day, _) -> new Typed(day, times);
      case Rejected rejected -> rejected;
    };
  }

  /** Returns by how much a text moves the date that is shown, as {@code ++2d} does. */
  public static Optional<Shift> shift(String text) {
    List<Matcher> moves =
        Pattern.compile("\\s+")
            .splitAsStream(plain(text))
            .map(FROM_SHOWN::matcher)
            .filter(Matcher::matches)
            .toList();
    if (moves.size() != 1) {
      return Optional.empty();
    }
    Matcher move = moves.getFirst();
    int amount = Integer.parseInt(move.group(2));
    return Optional.of(
        new Shift(
            move.group(1).equals("--") ? -amount : amount,
            switch (move.group(3)) {
              case "w" -> ChronoUnit.WEEKS;
              case "m" -> ChronoUnit.MONTHS;
              case "y" -> ChronoUnit.YEARS;
              default -> ChronoUnit.DAYS;
            }));
  }

  /** Reads a time of a field of its own, {@code 9:30}, {@code 14h} or {@code 2pm}. */
  public static Optional<ClockTime> time(String text) {
    Matcher time = TIME.matcher(plain(text));
    return time.matches() ? clock(time, 1) : Optional.empty();
  }

  private static String plain(String text) {
    String letters =
        MARKS
            .matcher(
                Normalizer.normalize(text.strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFD))
            .replaceAll("");
    return BEFORE_HALF.matcher(letters).replaceAll("");
  }

  // --- Times -----------------------------------------------------------------

  private static Optional<Times> times(String word) {
    Matcher range = TIMES.matcher(word);
    if (!range.matches()) {
      return Optional.empty();
    }
    Optional<ClockTime> start = time(range.group("start"));
    if (start.isEmpty()) {
      return Optional.empty();
    }
    Optional<ClockTime> end = Optional.empty();
    if (range.group("end") != null) {
      end = time(range.group("end"));
      if (end.isEmpty()) {
        return Optional.empty();
      }
    } else if (range.group("hours") != null) {
      // Oracle schedule-typed-duration: 23:00+2 ends at 25:00.
      String minutes = range.group("minutes");
      int last =
          start.get().toMinutes()
              + 60 * Integer.parseInt(range.group("hours"))
              + (minutes == null ? 0 : Integer.parseInt(minutes));
      if (last / 60 > 99) {
        return Optional.empty();
      }
      end = Optional.of(new ClockTime(last / 60, last % 60));
    }
    // The day does not matter here.
    boolean fits = new When(new OrgDate(2000, 1, 1), start, end).defect().isEmpty();
    return fits ? Optional.of(new Times(start.get(), end)) : Optional.empty();
  }

  private static Optional<ClockTime> clock(Matcher time, int first) {
    int hour = Integer.parseInt(time.group(first));
    int minute = 0;
    for (int group = first + 1; group <= first + 3; group++) {
      if (time.group(group) != null) {
        minute = Integer.parseInt(time.group(group));
      }
    }
    String half = time.group(first + 4);
    if (half != null) {
      if (hour < 1 || hour > 12) {
        return Optional.empty();
      }
      hour = hour % 12 + (half.equals("pm") ? 12 : 0);
    }
    return minute < 60 ? Optional.of(new ClockTime(hour, minute)) : Optional.empty();
  }

  // --- Days ------------------------------------------------------------------

  private Reading day(List<String> words) {
    return switch (words.size()) {
      case 1 -> day(words.getFirst());
      case 2 -> dayOfMonth(words.get(0), words.get(1), Optional.empty());
      case 3 ->
          YEAR.matcher(words.get(2)).matches()
              ? dayOfMonth(words.get(0), words.get(1), Optional.of(Integer.valueOf(words.get(2))))
              : rejected(Problem.UNKNOWN, String.join(" ", words));
      default -> rejected(Problem.UNKNOWN, String.join(" ", words));
    };
  }

  private Reading day(String word) {
    Matcher fromShown = FROM_SHOWN.matcher(word);
    if (fromShown.matches()) {
      String unit = fromShown.group(3).isEmpty() ? "d" : fromShown.group(3);
      return expression(word.charAt(0) + fromShown.group(2) + unit, word, shown);
    }
    if (word.equals(".") || word.equals(plain(messages.text("date.today")))) {
      return day(today);
    }
    if (word.equals(plain(messages.text("date.tomorrow")))) {
      return day(today.plusDays(1));
    }
    if (word.equals(plain(messages.text("date.yesterday")))) {
      return day(today.minusDays(1));
    }
    Matcher monthDay = MONTH_DAY.matcher(word);
    if (monthDay.matches()) {
      return next(number(monthDay, 1), number(monthDay, 2), Optional.empty(), word);
    }
    Matcher dotted = DOTTED.matcher(word);
    if (dotted.matches()) {
      return next(
          number(dotted, 2),
          number(dotted, 1),
          Optional.ofNullable(dotted.group(3)).map(Integer::valueOf),
          word);
    }
    if (DAY_NUMBER.matcher(word).matches()) {
      int day = Integer.parseInt(word);
      // Oracle schedule-typed-past-day, for a month and a day: without the preference, that of this
      // month.
      boolean next = messages.dates().preferFuture() && day < today.getDayOfMonth();
      LocalDate month = next ? today.plusMonths(1) : today;
      return on(month.getYear(), month.getMonthValue(), day, word);
    }
    if (DAYS.matcher(word).matches()) {
      return expression(word + "d", word, today);
    }
    if (word.chars().allMatch(Character::isLetter)) {
      List<Integer> found = named(word, 7, i -> "day." + i, i -> DayOfWeek.of(i).name());
      if (found.size() == 1) {
        return day(today.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(found.getFirst()))));
      }
      if (found.size() > 1) {
        return rejected(Problem.AMBIGUOUS, word);
      }
    }
    return expression(word, word, today);
  }

  private Reading expression(String expression, String word, LocalDate from) {
    Optional<DateExpression> read;
    try {
      read = DateExpression.parse(expression);
      if (read.isEmpty()) {
        boolean like = word.matches("\\d{4}-\\d\\d(-\\d\\d)?");
        return rejected(like ? Problem.NO_SUCH_DAY : Problem.UNKNOWN, word);
      }
      return switch (read.get()) {
        case DateExpression.Day(LocalDate day) -> day(day);
        case DateExpression.Relative relative ->
            inYears(relative.days(from, DayOfWeek.MONDAY).first(), word);
        case DateExpression.Month _, DateExpression.WholeYear _, DateExpression.Period _ ->
            rejected(Problem.SEVERAL_DAYS, word);
      };
    } catch (DateTimeException e) {
      return rejected(Problem.NO_SUCH_DAY, word);
    }
  }

  /** Reads {@code 15 mar} and {@code mar 15}. */
  private Reading dayOfMonth(String one, String other, Optional<Integer> year) {
    String text = one + " " + other;
    boolean dayFirst = DAY_NUMBER.matcher(one).matches();
    String number = dayFirst ? one : other;
    String name = dayFirst ? other : one;
    // May be written with a dot, as an abbreviation.
    String letters = name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
    if (!DAY_NUMBER.matcher(number).matches() || !letters.chars().allMatch(Character::isLetter)) {
      return rejected(Problem.UNKNOWN, text);
    }
    List<Integer> months = named(letters, 12, i -> "month." + i, i -> Month.of(i).name());
    return switch (months.size()) {
      case 0 -> rejected(Problem.UNKNOWN, text);
      case 1 -> next(months.getFirst(), Integer.parseInt(number), year, text);
      default -> rejected(Problem.AMBIGUOUS, name);
    };
  }

  /** The names of the interface come first: {@code mar} is a day in French, a month in English. */
  private List<Integer> named(
      String word, int count, IntFunction<String> key, IntFunction<String> english) {
    if (word.length() < NAME_LETTERS) {
      return List.of();
    }
    List<Integer> own = starting(word, count, i -> plain(messages.text(key.apply(i))));
    return own.isEmpty()
        ? starting(word, count, i -> english.apply(i).toLowerCase(Locale.ROOT))
        : own;
  }

  private static List<Integer> starting(String word, int count, IntFunction<String> name) {
    return IntStream.rangeClosed(1, count)
        .filter(i -> name.apply(i).startsWith(word))
        .boxed()
        .toList();
  }

  /**
   * Without a year, the next such day from today on, or that of this year if the preferences do not
   * want the next one.
   */
  private Reading next(int month, int day, Optional<Integer> year, String word) {
    if (year.isPresent()) {
      return on(year.get(), month, day, word);
    }
    boolean past =
        month < today.getMonthValue()
            || month == today.getMonthValue() && day < today.getDayOfMonth();
    int years = past && messages.dates().preferFuture() ? 1 : 0;
    return on(today.getYear() + years, month, day, word);
  }

  private static Reading on(int year, int month, int day, String word) {
    try {
      return inYears(LocalDate.of(year, month, day), word);
    } catch (DateTimeException e) {
      return rejected(Problem.NO_SUCH_DAY, word);
    }
  }

  private static Reading inYears(LocalDate day, String word) {
    return DateDraft.isWritable(day) ? day(day) : rejected(Problem.NO_SUCH_DAY, word);
  }

  private static Reading day(LocalDate day) {
    return new Typed(Optional.of(day), Optional.empty());
  }

  private static Reading rejected(Problem problem, String word) {
    return new Rejected(problem, word);
  }

  private static int number(Matcher matcher, int group) {
    return Integer.parseInt(matcher.group(group));
  }
}
