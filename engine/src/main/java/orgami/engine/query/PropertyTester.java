package orgami.engine.query;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.engine.preferences.DurationPreferences;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.Query.ValueTest;

/**
 * Compares the text of a property with the value of a query as the type of the property says.
 *
 * <p>Numbers, durations and dates compare by value: {@code 1:30} equals {@code 90min}. The value of
 * a query on a date is a date or a range of the language, {@code Due<today}. Every other type
 * compares by its text, letter case included, and has no order. A text of the file that does not
 * match its type equals nothing, and comes neither before nor after anything.
 */
final class PropertyTester {
  private PropertyTester() {}

  /** Returns what is wrong with a test for a type. */
  static Optional<QueryError.Kind> problem(Type type, ValueTest test) {
    if (test.comparison() == Comparison.CONTAINS) {
      return Optional.empty();
    }
    if (!hasOrder(type)) {
      return test.comparison().isOrder()
          ? Optional.of(QueryError.Kind.PROPERTY_WITHOUT_ORDER)
          : Optional.empty();
    }
    if (test.value().isEmpty() && !test.comparison().isOrder()) {
      return Optional.empty();
    }
    boolean valid =
        type == Type.DATE
            ? dates(test).isPresent()
            : quantity(
                    type == Type.DURATION ? type : Type.DECIMAL,
                    test.value(),
                    DurationPreferences.DEFAULTS)
                .isPresent();
    return valid ? Optional.empty() : Optional.of(QueryError.Kind.INVALID_PROPERTY_VALUE);
  }

  /** Returns the test of the texts of the file. One that {@link #problem} rejects never holds. */
  static Predicate<String> of(
      Type type,
      ValueTest test,
      LocalDate today,
      DayOfWeek weekStart,
      DurationPreferences durations) {
    if (test.comparison() == Comparison.CONTAINS) {
      return value -> TextSearch.contains(value, 0, value.length(), test.value());
    }
    if (problem(type, test).isPresent()) {
      return value -> false;
    }
    if (!hasOrder(type) || test.value().isEmpty()) {
      boolean equal = test.comparison() == Comparison.EQUAL;
      return value -> value.equals(test.value()) == equal;
    }
    if (type == Type.DATE) {
      return onDates(test, today, weekStart);
    }
    // A query may compare whole numbers with a decimal one.
    TypedValue expected =
        quantity(type == Type.DURATION ? type : Type.DECIMAL, test.value(), durations)
            .orElseThrow();
    return value ->
        quantity(type, value, durations)
            .map(found -> test.comparison().accepts(Quantity.compare(found, expected)))
            .orElse(test.comparison() == Comparison.NOT_EQUAL);
  }

  private static Predicate<String> onDates(ValueTest test, LocalDate today, DayOfWeek weekStart) {
    Optional<Days> days = dates(test).orElseThrow().days(today, weekStart);
    boolean negated = test.comparison() == Comparison.NOT_EQUAL;
    return value ->
        quantity(Type.DATE, value, DurationPreferences.DEFAULTS)
                .map(found -> Days.of(((TypedValue.Date) found).date()))
                .filter(found -> days.filter(found::overlaps).isPresent())
                .isPresent()
            != negated;
  }

  private static boolean hasOrder(Type type) {
    return type.isSummable() || type == Type.DATE;
  }

  private static Optional<TypedValue> quantity(
      Type type, String text, DurationPreferences durations) {
    return PropertyDefinition.of(type, durations).parse(text);
  }

  private static Optional<DateTest> dates(ValueTest test) {
    String prefix = test.comparison().isOrder() ? test.comparison().symbol() : "";
    boolean range = !prefix.isEmpty() && test.value().contains(QueryWords.RANGE);
    boolean nested = test.value().startsWith("<") || test.value().startsWith(">");
    return range || nested
        ? Optional.empty()
        : DateTest.parse(prefix + test.value()).filter(t -> !(t instanceof DateTest.Presence));
  }
}
