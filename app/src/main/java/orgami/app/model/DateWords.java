package orgami.app.model;

import static java.util.Comparator.comparingDouble;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.DatePreferences;
import orgami.orgcore.timestamp.ClockTime;

/**
 * Says dates in the language of the interface, relative to a day, as the preferences ask for when
 * it is made ({@link Messages#dates}). Immutable. It uses neither the default locale nor {@code
 * DateTimeFormatter}, whose French names are not in the runtime image.
 */
public final class DateWords {
  /** A date in figures, with a word after it. */
  private static final Pattern WRITTEN =
      Pattern.compile("(\\d{4})[-_./]?(\\d{2})[-_./]?(\\d{2})(?:\\s+(\\S+))?");

  private final Messages messages;
  private final LocalDate today;
  private final DatePreferences asked;

  public DateWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.today = today;
    this.asked = messages.dates();
  }

  /**
   * Returns the names of the days and months in the language of the interface, as they stand within
   * a sentence, for the templates of notes.
   */
  public static DateNames names(Messages messages) {
    return new DateNames(names(messages, "day.", 7), names(messages, "month.", 12));
  }

  private static List<String> names(Messages messages, String key, int count) {
    return IntStream.rangeClosed(1, count).mapToObj(one -> messages.text(key + one)).toList();
  }

  /**
   * Returns a short text: today, tomorrow, a day of the coming week, 3 days ago, 16 Apr 2027. It is
   * always the date if the preferences want no days named after today.
   */
  public String relative(LocalDate day) {
    if (!asked.relative()) {
      return date(day);
    }
    long days = ChronoUnit.DAYS.between(today, day);
    if (days == 0 || days == 1 || days == -1) {
      return messages.text(
          days == 0 ? "date.today" : days == 1 ? "date.tomorrow" : "date.yesterday");
    }
    if (days > 0 && days < 7) {
      return capital(messages.text("day." + day.getDayOfWeek().getValue()));
    }
    if (days < 0 && days >= -asked.pastDaysCounted()) {
      return messages.count("date.days-ago", -days);
    }
    return date(day);
  }

  /** Returns a day of the month, with its year if it is not the present one. */
  public String date(LocalDate day) {
    return day.getYear() == today.getYear() ? dayAndMonth(day) : dayMonthAndYear(day);
  }

  /** Returns a day without its year, unless the preferences want dates that always have it. */
  public String dayAndMonth(LocalDate day) {
    return switch (asked.format()) {
      case TEXT -> messages.text("date.short", day.getDayOfMonth(), shortMonth(day));
      case ISO -> day.toString();
      case NUMERIC ->
          messages.text(
              "date.numeric.short", twoDigits(day.getDayOfMonth()), twoDigits(day.getMonthValue()));
    };
  }

  /** Returns a day with its year, without its name. */
  public String dayMonthAndYear(LocalDate day) {
    return switch (asked.format()) {
      case TEXT -> inText(day);
      case ISO -> day.toString();
      case NUMERIC ->
          messages.text(
              "date.numeric",
              twoDigits(day.getDayOfMonth()),
              twoDigits(day.getMonthValue()),
              year(day));
    };
  }

  private String inText(LocalDate day) {
    return messages.text("date.short-year", day.getDayOfMonth(), shortMonth(day), year(day));
  }

  /**
   * Returns the days from one to another as a part of a sentence, such as {@code 30 November to 6
   * December 2026}, then a shorter form. What both have in common is said once.
   */
  public List<String> ranges(LocalDate first, LocalDate last) {
    if (asked.format() != DatePreferences.Format.TEXT) {
      return List.of(
          messages.text("date.from-to", dayMonthAndYear(first), dayMonthAndYear(last)),
          messages.text("calendar.window.days", dayAndMonth(first), dayAndMonth(last)));
    }
    return Stream.of("month.", "month.short.")
        .map(months -> {
          String month = messages.text(months + first.getMonthValue());
          String start =
              first.getYear() != last.getYear()
                  ? messages.text("date.short-year", number(first), month, year(first))
                  : first.getMonth() != last.getMonth()
                      ? messages.text("date.short", number(first), month)
                      : number(first);
          return messages.text(
              "date.from-to",
              start,
              messages.text(
                  "date.short-year",
                  number(last),
                  messages.text(months + last.getMonthValue()),
                  year(last)));
        })
        .toList();
  }

  /** Names the note of a day: with the month in full, and the year if it is not the present one. */
  public String journal(LocalDate day) {
    if (asked.format() != DatePreferences.Format.TEXT) {
      return messages.text("date.journal.figures", date(day));
    }
    String month = messages.text("month." + day.getMonthValue());
    return day.getYear() == today.getYear()
        ? messages.text("date.journal", number(day), month)
        : messages.text("date.journal-year", number(day), month, year(day));
  }

  /** Returns the title of a day: its name and date, after today, tomorrow or yesterday. */
  public String title(LocalDate day) {
    String full = full(day);
    long days = ChronoUnit.DAYS.between(today, day);
    return asked.relative() && Math.abs(days) <= 1
        ? messages.text("date.title", relative(day), full)
        : capital(full);
  }

  /** Returns shorter forms of the title of a day, the longest first. All of them have its date. */
  public List<String> shorterTitles(LocalDate day) {
    return forms(day, full(day), dayMonthAndYear(day));
  }

  /**
   * Returns the title of a day and its shorter forms, the longest first, for days that are read one
   * under another. Each of them loses the same at each step: the year if it is known without it,
   * then the length of the name of the day, that of the month, then the day of the week. {@code
   * Today} is never lost.
   */
  public List<String> headings(LocalDate day) {
    boolean near = asked.relative() && Math.abs(ChronoUnit.DAYS.between(today, day)) <= 1;
    boolean known = near || day.getYear() == today.getYear();
    String date = known ? dayAndMonth(day) : dayMonthAndYear(day);
    String weekday = messages.text("day." + day.getDayOfWeek().getValue());
    String shorter = messages.text("calendar.day." + day.getDayOfWeek().getValue());
    String month =
        asked.format() == DatePreferences.Format.TEXT
            ? messages.text(
                "date.short", number(day), messages.text("month." + day.getMonthValue()))
            : date;
    String longer = known ? month : date;
    return Stream.of(
            full(day),
            known ? messages.text("calendar.day.heading", weekday, month) : full(day),
            messages.text("calendar.day.heading", shorter, longer),
            messages.text("calendar.day.heading", shorter, date),
            date)
        .map(form -> near ? messages.text("date.title", relative(day), form) : capital(form))
        .distinct()
        .toList();
  }

  private List<String> forms(LocalDate day, String full, String date) {
    String name = messages.text("calendar.day." + day.getDayOfWeek().getValue());
    return List.of(capital(full), capital(messages.text("calendar.day.heading", name, date)), date);
  }

  /**
   * Returns the title of a day that takes the most room in the language.
   *
   * @param width how wide a text is
   */
  public static String widestTitle(Messages messages, ToDoubleFunction<String> width) {
    // Two figures, in a month that has all the days of the week after the 20th.
    LocalDate start = LocalDate.of(2026, 1, 20);
    int month =
        IntStream.rangeClosed(1, 12)
            .boxed()
            .max(comparingDouble(one -> width.applyAsDouble(messages.text("month." + one))))
            .orElseThrow();
    LocalDate day =
        Stream.iterate(start.withMonth(month), one -> one.plusDays(1))
            .limit(7)
            .max(
                comparingDouble(one ->
                    width.applyAsDouble(messages.text("day." + one.getDayOfWeek().getValue()))))
            .orElseThrow();
    return IntStream.rangeClosed(-1, 1)
        .mapToObj(days -> new DateWords(messages, day.plusDays(days)).title(day))
        .max(comparingDouble(width))
        .orElseThrow();
  }

  /** Returns the name and the date of a day. */
  public String full(LocalDate day) {
    return asked.format() == DatePreferences.Format.TEXT
        ? fullText(day)
        : messages.text(
            "date.full.figures",
            messages.text("day." + day.getDayOfWeek().getValue()),
            dayMonthAndYear(day));
  }

  /** Returns a date with the whole name of its month, without the day of the week. */
  public String inFull(LocalDate day) {
    return asked.format() == DatePreferences.Format.TEXT
        ? messages.text(
            "date.short-year",
            number(day),
            messages.text("month." + day.getMonthValue()),
            year(day))
        : dayMonthAndYear(day);
  }

  private String fullText(LocalDate day) {
    return messages.text(
        "date.full",
        messages.text("day." + day.getDayOfWeek().getValue()),
        number(day),
        messages.text("month." + day.getMonthValue()),
        year(day));
  }

  /**
   * Whether a text is the date of a day and says nothing else: as Org writes it or as a file is
   * named, with or without the name of the day, or in the words of the interface, whether or not
   * the preferences want them.
   */
  public boolean isOnlyDate(String text, LocalDate day) {
    String said = text.strip().replaceAll("^[<\\[]|[>\\]]$", "").strip();
    if (Stream.of(shorterTitles(day), forms(day, fullText(day), inText(day)))
        .flatMap(List::stream)
        .anyMatch(said::equalsIgnoreCase)) {
      return true;
    }
    Matcher written = WRITTEN.matcher(said);
    if (!written.matches()
        || !day.toString()
            .equals(String.join("-", written.group(1), written.group(2), written.group(3)))) {
      return false;
    }
    String name = written.group(4);
    DayOfWeek which = day.getDayOfWeek();
    return name == null
        || Stream.of(
                messages.text("day." + which.getValue()),
                messages.text("calendar.day." + which.getValue()),
                which.name(),
                which.name().substring(0, 3))
            .anyMatch(name::equalsIgnoreCase);
  }

  /** Returns the name of a month alone, as a title. */
  public String monthName(LocalDate day) {
    return capital(messages.text("month." + day.getMonthValue()));
  }

  public String month(YearMonth month) {
    return capital(
        messages.text(
            "date.month", messages.text("month." + month.getMonthValue()), year(month.atDay(1))));
  }

  /** Returns shorter forms of it, the longest first; the last one has no year. */
  public List<String> shorterMonths(YearMonth month) {
    LocalDate first = month.atDay(1);
    String name = shortMonth(first);
    return List.of(capital(messages.text("date.month", name, year(first))), capital(name));
  }

  /** Returns the shortest form of a month that has its year, in two figures. */
  public String shortestMonthWithYear(YearMonth month) {
    LocalDate first = month.atDay(1);
    return capital(
        messages.text("date.month.shortest", shortMonth(first), twoDigits(first.getYear() % 100)));
  }

  /** Returns the name of a day of the week alone, as a title. */
  public String dayName(LocalDate day) {
    return capital(messages.text("day." + day.getDayOfWeek().getValue()));
  }

  /** Returns its short name, without the full stop of some abbreviations. */
  public String shortDayName(LocalDate day) {
    return capital(messages.text("calendar.day." + day.getDayOfWeek().getValue()).replace(".", ""));
  }

  /** Returns a time, or a range of times. */
  public String time(ClockTime start, Optional<ClockTime> end) {
    return end.map(last -> messages.text("time.range", time(start), time(last)))
        .orElseGet(() -> time(start));
  }

  /** Returns a time of day to the second. */
  public String exact(LocalTime time) {
    return time(time.getHour(), twoDigits(time.getMinute()) + ":" + twoDigits(time.getSecond()));
  }

  private String time(ClockTime time) {
    return time(time.hour(), twoDigits(time.minute()));
  }

  private String time(int hour, String minute) {
    // An hour after midnight is still one of the day before: 25:00 has no other name.
    if (asked.clock() == DatePreferences.Clock.HOURS_24 || hour >= 24) {
      return messages.text("time.clock", hour, minute);
    }
    return messages.text(
        hour < 12 ? "time.clock.am" : "time.clock.pm", hour % 12 == 0 ? 12 : hour % 12, minute);
  }

  private static String twoDigits(int number) {
    return number < 10 ? "0" + number : Integer.toString(number);
  }

  private String shortMonth(LocalDate day) {
    return messages.text("month.short." + day.getMonthValue());
  }

  private String number(LocalDate day) {
    return day.getDayOfMonth() == 1
        ? messages.text("date.first")
        : Integer.toString(day.getDayOfMonth());
  }

  /** Not a quantity: no separator in it. */
  private static String year(LocalDate day) {
    return Integer.toString(day.getYear());
  }

  private static String capital(String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }
}
