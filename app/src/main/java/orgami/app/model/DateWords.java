package orgami.app.model;

import static java.util.Comparator.comparingDouble;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.orgcore.timestamp.ClockTime;

/**
 * Says dates in the language of the interface, relative to a day. Immutable. It uses neither the
 * default locale nor {@code DateTimeFormatter}, whose French names are not in the runtime image.
 */
public final class DateWords {
  /** Up to there, a past day is a number of days; before, its date says more. */
  private static final int COUNTED_DAYS = 30;

  private final Messages messages;
  private final LocalDate today;

  public DateWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.today = today;
  }

  /** Returns a short text: today, tomorrow, a day of the coming week, 3 days ago, 16 Apr 2027. */
  public String relative(LocalDate day) {
    long days = ChronoUnit.DAYS.between(today, day);
    if (days == 0 || days == 1 || days == -1) {
      return messages.text(
          days == 0 ? "date.today" : days == 1 ? "date.tomorrow" : "date.yesterday");
    }
    if (days > 0 && days < 7) {
      return capital(messages.text("day." + day.getDayOfWeek().getValue()));
    }
    if (days < 0 && days >= -COUNTED_DAYS) {
      return messages.count("date.days-ago", -days);
    }
    return date(day);
  }

  /** Returns a day of the month, with its year if it is not the present one. */
  public String date(LocalDate day) {
    return day.getYear() == today.getYear()
        ? messages.text("date.short", day.getDayOfMonth(), shortMonth(day))
        : messages.text("date.short-year", day.getDayOfMonth(), shortMonth(day), year(day));
  }

  /** Returns the title of a day: its name and date, after today, tomorrow or yesterday. */
  public String title(LocalDate day) {
    String full = full(day);
    long days = ChronoUnit.DAYS.between(today, day);
    return Math.abs(days) <= 1 ? messages.text("date.title", relative(day), full) : capital(full);
  }

  /** Returns shorter forms of the title of a day, the longest first. All of them have its date. */
  public List<String> shorterTitles(LocalDate day) {
    String date = messages.text("date.short-year", day.getDayOfMonth(), shortMonth(day), year(day));
    String name = messages.text("calendar.day." + day.getDayOfWeek().getValue());
    return List.of(
        capital(full(day)), capital(messages.text("calendar.day.heading", name, date)), date);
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
    String number =
        day.getDayOfMonth() == 1
            ? messages.text("date.first")
            : Integer.toString(day.getDayOfMonth());
    return messages.text(
        "date.full",
        messages.text("day." + day.getDayOfWeek().getValue()),
        number,
        messages.text("month." + day.getMonthValue()),
        year(day));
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

  /** Returns a time, or a range of times. */
  public String time(ClockTime start, Optional<ClockTime> end) {
    return end.map(last -> messages.text("time.range", time(start), time(last)))
        .orElseGet(() -> time(start));
  }

  private String time(ClockTime time) {
    String minute = Integer.toString(time.minute());
    return messages.text("time.clock", time.hour(), time.minute() < 10 ? "0" + minute : minute);
  }

  private String shortMonth(LocalDate day) {
    return messages.text("month.short." + day.getMonthValue());
  }

  /** Not a quantity: no separator in it. */
  private static String year(LocalDate day) {
    return Integer.toString(day.getYear());
  }

  private static String capital(String text) {
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }
}
