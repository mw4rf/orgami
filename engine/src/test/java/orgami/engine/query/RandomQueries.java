package orgami.engine.query;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.stream.Stream;

/** Queries of any shape, with the values that are hard to write: words of the language, quotes. */
final class RandomQueries {
  private static final List<String> VALUES =
      List.of(
          "word",
          "and",
          "or",
          "not",
          "done",
          "project",
          "stuck",
          "blocked",
          "any",
          "none",
          "active",
          "Done",
          "two words",
          "tag:x",
          "https://example.org/a",
          "10:30",
          "a:b",
          ":",
          "\"",
          "\\",
          "\\\"",
          "end\\",
          "(",
          ")",
          "a(b)",
          "été",
          "a\u00a0b",
          "\n",
          " ",
          "=",
          "==",
          "<x",
          ">",
          "~",
          "!",
          "a=b",
          "a/b/",
          "*",
          "today",
          "..",
          "😀");

  private final Random random;

  RandomQueries(long seed) {
    this.random = new Random(seed);
  }

  Query next(int depth) {
    int kind = depth == 0 ? 3 + random.nextInt(11) : random.nextInt(14);
    return switch (kind) {
      case 0 -> new Query.And(parts(depth));
      case 1 -> new Query.Or(parts(depth));
      case 2 -> new Query.Not(next(depth - 1));
      case 3 -> new Query.State(any(Query.State.Status.values()));
      case 4 -> new Query.Keyword(value());
      case 5 -> new Query.Tag(value());
      case 6 -> new Query.Category(value());
      case 7 ->
          new Query.Priority(
              any(Stream.of(Comparison.values()).filter(c -> c != Comparison.CONTAINS).toList()),
              any(List.of("A", "Z", "0", "9", "10", "64")));
      case 8 ->
          // No property is declared: a text has no order.
          new Query.Property(
              value(),
              random.nextInt(4) == 0
                  ? Optional.empty()
                  : Optional.of(
                      new Query.ValueTest(
                          any(List.of(Comparison.EQUAL, Comparison.NOT_EQUAL, Comparison.CONTAINS)),
                          random.nextInt(6) == 0 ? "" : value())));
      case 9 -> new Query.Dated(any(DateField.values()), dateTest());
      case 10 -> new Query.InFile(value());
      case 11 -> any(Query.Condition.values());
      case 12 ->
          new Query.Level(
              any(Stream.of(Comparison.values()).filter(c -> c != Comparison.CONTAINS).toList()),
              1 + random.nextInt(12));
      default -> new Query.Text(value());
    };
  }

  private List<Query> parts(int depth) {
    return Stream.generate(() -> next(depth - 1)).limit(2 + random.nextInt(3)).toList();
  }

  private DateTest dateTest() {
    return switch (random.nextInt(7)) {
      case 0 -> any(DateTest.Presence.values());
      case 1 -> new DateTest.On(date());
      case 2 -> new DateTest.Before(date());
      case 3 -> new DateTest.After(date());
      case 4 -> new DateTest.Between(Optional.of(date()), Optional.empty());
      case 5 -> new DateTest.Between(Optional.empty(), Optional.of(date()));
      default -> new DateTest.Between(Optional.of(date()), Optional.of(date()));
    };
  }

  private DateExpression date() {
    LocalDate day = LocalDate.of(random.nextInt(10_000), 1, 1).plusDays(random.nextInt(360));
    return switch (random.nextInt(5)) {
      case 0 -> new DateExpression.Day(day);
      case 1 -> new DateExpression.Month(YearMonth.from(day));
      case 2 -> new DateExpression.WholeYear(day.getYear());
      case 3 ->
          new DateExpression.Relative(
              random.nextInt(4) - 2 + random.nextInt(3) * 1000, any(DateExpression.Unit.values()));
      default ->
          new DateExpression.Period(
              any(DateExpression.Period.Which.values()),
              any(
                  List.of(
                      DateExpression.Unit.WEEK,
                      DateExpression.Unit.MONTH,
                      DateExpression.Unit.YEAR)));
    };
  }

  /** Text made of the pieces of the language, right or wrong. */
  String text() {
    List<String> pieces =
        List.of(
            " ",
            " ",
            " ",
            "(",
            ")",
            "\"",
            "\\",
            ":",
            "..",
            "=",
            "<",
            "<=",
            ">",
            "~",
            "!",
            "+7d",
            "-1w",
            "today",
            "2026",
            "2026-13",
            "2026-02-30",
            "this-week",
            "and",
            "or",
            "not",
            "done",
            "project",
            "stuck",
            "blocked",
            "level:",
            "todo:",
            "tag:",
            "cat:",
            "prio:",
            "prop:",
            "file:",
            "sched:",
            "dead:",
            "closed:",
            "date:",
            "A",
            "x",
            "Effort",
            "any",
            "none",
            "é",
            "\n",
            "\ud83d");
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(14); i > 0; i--) {
      text.append(random.nextInt(20) == 0 ? (char) random.nextInt(0x10000) : any(pieces));
    }
    return text.toString();
  }

  private String value() {
    String value = any(VALUES);
    return random.nextInt(5) == 0 ? value + any(VALUES) : value;
  }

  private <T> T any(List<T> values) {
    return values.get(random.nextInt(values.size()));
  }

  @SafeVarargs
  private <T> T any(T... values) {
    return values[random.nextInt(values.length)];
  }
}
