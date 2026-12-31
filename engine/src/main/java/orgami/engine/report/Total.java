package orgami.engine.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.ToLongFunction;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.Quantity;

/**
 * A property, or the clocked time, added up over entries. Immutable.
 *
 * <p>Only values written in the entries themselves count: one inherited from a parent would count
 * again for each of its children. Every entry is in one of {@code values}, {@code invalid} and
 * {@link #missing}, so that nothing is left out in silence.
 *
 * @param type a type that adds up
 * @param entries how many different entries there are
 * @param values how many have a valid value
 * @param sum of the valid values, durations in seconds; zero without any
 * @param invalid the entries whose value does not match the type, which the sum leaves out
 */
public record Total(Type type, int entries, int values, BigDecimal sum, List<EntryInfo> invalid) {
  private static final BigDecimal MINUTE = BigDecimal.valueOf(60);

  public Total {
    if (!type.isSummable()) {
      throw new IllegalArgumentException("a type that does not add up: " + type);
    }
    invalid = List.copyOf(invalid);
  }

  /**
   * Adds up a property.
   *
   * @param entries one that comes several times counts once
   */
  public static Total of(String property, Type type, Collection<EntryInfo> entries) {
    Collection<EntryInfo> once = new LinkedHashSet<>(entries);
    List<TypedValue> values = new ArrayList<>();
    List<EntryInfo> invalid = new ArrayList<>();
    for (EntryInfo entry : once) {
      Optional<String> text =
          entry.ownProperty(property).map(PropertyValue::text).filter(value -> !value.isEmpty());
      if (text.isEmpty()) {
        continue;
      }
      PropertyDefinition.of(type, entry.file().settings().durations())
          .parse(text.get())
          .ifPresentOrElse(values::add, () -> invalid.add(entry));
    }
    Total valid = ofValues(type, once.size(), values);
    return new Total(type, valid.entries(), valid.values(), valid.sum(), invalid);
  }

  /**
   * Adds up the values of what is no entry, such as the days of a journal.
   *
   * @param holders how many there are, those without a value included
   * @param values those that match the type; a holder whose text does not is one without value
   *     here, for the caller to count
   * @throws IllegalArgumentException if a value is of a type that does not add up
   */
  public static Total ofValues(Type type, int holders, Collection<TypedValue> values) {
    BigDecimal sum =
        values.stream()
            .map(value ->
                Quantity.of(value)
                    .orElseThrow(
                        () -> new IllegalArgumentException("a value that does not add up")))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    return new Total(type, holders, values.size(), sum, List.of());
  }

  /**
   * Adds up a time that is not in a property, such as the clocked one. An entry without any counts
   * as one without value.
   *
   * @param minutes of one entry, without those of the entries that it contains
   * @param entries one that comes several times counts once
   */
  public static Total ofMinutes(ToLongFunction<EntryInfo> minutes, Collection<EntryInfo> entries) {
    Collection<EntryInfo> once = new LinkedHashSet<>(entries);
    long sum = 0;
    int values = 0;
    for (EntryInfo entry : once) {
      long own = minutes.applyAsLong(entry);
      sum += own;
      values += own > 0 ? 1 : 0;
    }
    return new Total(
        Type.DURATION, once.size(), values, BigDecimal.valueOf(sum).multiply(MINUTE), List.of());
  }

  /** Returns how many entries have no value, or an empty one. */
  public int missing() {
    return entries - values - invalid.size();
  }

  /**
   * Returns the mean of the valid values: a duration to the nearest minute, as durations are
   * written, and a number with two decimals at most. Nothing without any value.
   */
  public Optional<TypedValue> mean() {
    if (values == 0) {
      return Optional.empty();
    }
    BigDecimal count = BigDecimal.valueOf(values);
    return Optional.of(
        type == Type.DURATION
            ? new TypedValue.Duration(
                sum.divide(count.multiply(MINUTE), 0, RoundingMode.HALF_UP)
                    .multiply(MINUTE)
                    .longValueExact())
            : new TypedValue.Decimal(sum.divide(count, 2, RoundingMode.HALF_UP)));
  }

  /** Returns the sum as a value of the property is written: {@code 7.5}, {@code 26:30}. */
  public String format() {
    return format(DurationStyle.HOURS);
  }

  /** Returns the same, but for a duration in the form that the preferences want. */
  public String format(DurationStyle style) {
    return type == Type.DURATION ? style.format(sum) : new TypedValue.Decimal(sum).format();
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Total[entries=" + entries + ", values=" + values + ", invalid=" + invalid.size() + "]";
  }
}
