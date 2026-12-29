package orgami.app.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.engine.query.DateExpression;
import orgami.engine.query.DateField;
import orgami.engine.query.DateTest;
import orgami.engine.query.Days;
import orgami.engine.view.ViewPeriod;

/**
 * The period of a block, as its title shows it. Immutable.
 *
 * @param text which date it is about, and the days
 * @param dates the days as a query writes them
 * @param days the same in the calendar; nothing for a range that ends before it starts
 */
public record PeriodMark(String text, String dates, Optional<Days> days) {
  /** The periods that the menu offers for every block, as a query writes them. */
  public static final List<String> PRESETS =
      List.of("this-week", "last-week", "this-month", "last-month");

  static PeriodMark of(ViewPeriod period, Messages messages, LocalDate today, DayOfWeek weekStart) {
    String dates = period.dates().print();
    Optional<Days> days = period.dates().days(today, weekStart);
    String field = period.field().map(DateField::name).orElse("clocked").toLowerCase(Locale.ROOT);
    String text =
        PRESETS.contains(dates)
            ? name(dates, messages)
            : days.map(some -> text(some, messages, today)).orElse(dates);
    return new PeriodMark(
        messages.text("period.of", messages.text("period.field." + field), text), dates, days);
  }

  /** Returns the name of one of {@link #PRESETS}. */
  public static String name(String preset, Messages messages) {
    return messages.text("period." + preset);
  }

  private static String text(Days days, Messages messages, LocalDate today) {
    DateWords words = new DateWords(messages, today);
    if (days.first().equals(LocalDate.MIN)) {
      return messages.text("period.until", words.date(days.last()));
    }
    if (days.last().equals(LocalDate.MAX)) {
      return messages.text("period.from", words.date(days.first()));
    }
    if (days.first().equals(days.last())) {
      return words.date(days.first());
    }
    YearMonth month = YearMonth.from(days.first());
    return days.first().equals(month.atDay(1)) && days.last().equals(month.atEndOfMonth())
        ? words.month(month)
        : messages.text("period.range", words.date(days.first()), words.date(days.last()));
  }

  /** Returns a range of days as a query writes it. */
  public static String range(LocalDate first, LocalDate last) {
    return new DateTest.Between(
            Optional.of(new DateExpression.Day(first)), Optional.of(new DateExpression.Day(last)))
        .print();
  }
}
