package orgami.app.journal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.engine.journal.JournalPeriod;

/** What the weeks, the months and the years of the journal are called. Immutable. */
public final class PeriodWords {
  private final Messages messages;
  private final DateWords dates;

  public PeriodWords(Messages messages, LocalDate today) {
    this.messages = messages;
    this.dates = new DateWords(messages, today);
  }

  /** Returns its name without what {@link #details} adds: a week, a month or a year. */
  String name(JournalPeriod period) {
    return switch (period.kind()) {
      case WEEK -> messages.text("months.week", number(period));
      case MONTH -> dates.monthName(period.first());
      case YEAR -> year(period);
    };
  }

  /** Returns shorter forms of the name, the longest first; the first one is the name. */
  List<String> names(JournalPeriod period) {
    return switch (period.kind()) {
      case WEEK -> List.of(name(period), messages.text("journal.week.number", number(period)));
      case MONTH ->
          List.of(name(period), dates.shorterMonths(YearMonth.from(period.first())).getLast());
      case YEAR -> List.of(name(period));
    };
  }

  /**
   * Returns what goes with the name, the longest form first: the dates of a week, the year of a
   * month, nothing for a year.
   */
  List<String> details(JournalPeriod period) {
    return switch (period.kind()) {
      case WEEK ->
          dates.ranges(period.first(), period.last()).stream()
              .map(text -> Character.toUpperCase(text.charAt(0)) + text.substring(1))
              .toList();
      case MONTH -> List.of(year(period));
      case YEAR -> List.of();
    };
  }

  /** Returns all of it, for a screen reader or where nothing else says which year it is. */
  public String full(JournalPeriod period) {
    return switch (period.kind()) {
      case WEEK ->
          Stream.of(name(period), dates.ranges(period.first(), period.last()).getFirst())
              .collect(Collectors.joining(", "));
      case MONTH -> dates.month(YearMonth.from(period.first()));
      case YEAR -> year(period);
    };
  }

  /** The number that its note has too. */
  static String number(JournalPeriod week) {
    return Integer.toString(week.isoWeek().number());
  }

  /** Not a quantity: no separator in it. */
  static String year(JournalPeriod period) {
    return Integer.toString(period.first().getYear());
  }
}
