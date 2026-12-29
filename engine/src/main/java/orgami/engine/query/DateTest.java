package orgami.engine.query;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;

/** What a query asks of a date. A period of several days matches as soon as one of them does. */
public sealed interface DateTest {
  /** Returns its spelling in a query. */
  String print();

  /** Whether there is a timestamp, even one that has no day in the calendar. */
  enum Presence implements DateTest {
    ANY,
    NONE;

    @Override
    public String print() {
      return this == ANY ? QueryWords.ANY : QueryWords.NONE;
    }
  }

  /** A day or a period: {@code today}, {@code 2026-12}. */
  record On(DateExpression date) implements DateTest {
    @Override
    public String print() {
      return date.print();
    }
  }

  /** From the start of one date to the end of another, one of which may be missing. */
  record Between(Optional<DateExpression> from, Optional<DateExpression> to) implements DateTest {
    public Between {
      if (from.isEmpty() && to.isEmpty()) {
        throw new IllegalArgumentException("a range without a limit");
      }
    }

    @Override
    public String print() {
      return from.map(DateExpression::print).orElse("")
          + QueryWords.RANGE
          + to.map(DateExpression::print).orElse("");
    }
  }

  /** Before the first day: {@code <today}. */
  record Before(DateExpression date) implements DateTest {
    @Override
    public String print() {
      return "<" + date.print();
    }
  }

  /** After the last day: {@code >today}. */
  record After(DateExpression date) implements DateTest {
    @Override
    public String print() {
      return ">" + date.print();
    }
  }

  /**
   * Returns the days that match; nothing for {@link Presence}, which asks for none, and for a range
   * that ends before it starts.
   */
  default Optional<Days> days(LocalDate today, DayOfWeek weekStart) {
    Function<DateExpression, Days> resolve = date -> date.days(today, weekStart);
    return switch (this) {
      case Presence _ -> Optional.empty();
      case On(DateExpression date) -> Optional.of(resolve.apply(date));
      case Before(DateExpression date) ->
          Optional.of(new Days(LocalDate.MIN, resolve.apply(date).first().minusDays(1)));
      case After(DateExpression date) ->
          Optional.of(new Days(resolve.apply(date).last().plusDays(1), LocalDate.MAX));
      case Between(Optional<DateExpression> from, Optional<DateExpression> to) -> {
        LocalDate first = from.map(resolve).map(Days::first).orElse(LocalDate.MIN);
        LocalDate last = to.map(resolve).map(Days::last).orElse(LocalDate.MAX);
        yield last.isBefore(first) ? Optional.empty() : Optional.of(new Days(first, last));
      }
    };
  }

  /**
   * Reads a test. {@code <=x} is read as {@code ..x} and {@code >=x} as {@code x..}, which mean the
   * same.
   */
  static Optional<DateTest> parse(String text) {
    if (text.equals(QueryWords.ANY)) {
      return Optional.of(Presence.ANY);
    }
    if (text.equals(QueryWords.NONE)) {
      return Optional.of(Presence.NONE);
    }
    if (text.startsWith("<=")) {
      return DateExpression.parse(text.substring(2))
          .map(to -> new Between(Optional.empty(), Optional.of(to)));
    }
    if (text.startsWith(">=")) {
      return DateExpression.parse(text.substring(2))
          .map(from -> new Between(Optional.of(from), Optional.empty()));
    }
    if (text.startsWith("<")) {
      return DateExpression.parse(text.substring(1)).map(Before::new);
    }
    if (text.startsWith(">")) {
      return DateExpression.parse(text.substring(1)).map(After::new);
    }
    int dots = text.indexOf(QueryWords.RANGE);
    if (dots < 0) {
      return DateExpression.parse(text).map(On::new);
    }
    String start = text.substring(0, dots);
    String end = text.substring(dots + QueryWords.RANGE.length());
    Optional<DateExpression> from = DateExpression.parse(start);
    Optional<DateExpression> to = DateExpression.parse(end);
    boolean valid =
        (start.isEmpty() || from.isPresent())
            && (end.isEmpty() || to.isPresent())
            && (from.isPresent() || to.isPresent());
    return valid ? Optional.of(new Between(from, to)) : Optional.empty();
  }
}
