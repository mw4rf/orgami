package orgami.engine.report;

import java.math.BigDecimal;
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
    PropertyDefinition definition = new PropertyDefinition(type, List.of(), true);
    Collection<EntryInfo> once = new LinkedHashSet<>(entries);
    BigDecimal sum = BigDecimal.ZERO;
    int values = 0;
    List<EntryInfo> invalid = new ArrayList<>();
    for (EntryInfo entry : once) {
      Optional<String> text =
          entry.ownProperty(property).map(PropertyValue::text).filter(value -> !value.isEmpty());
      if (text.isEmpty()) {
        continue;
      }
      Optional<BigDecimal> number = definition.parse(text.get()).flatMap(Quantity::of);
      if (number.isPresent()) {
        sum = sum.add(number.get());
        values++;
      } else {
        invalid.add(entry);
      }
    }
    return new Total(type, once.size(), values, sum, invalid);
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

  /** Returns the sum as a value of the property is written: {@code 7.5}, {@code 26:30}. */
  public String format() {
    if (type != Type.DURATION) {
      return new TypedValue.Decimal(sum).format();
    }
    BigDecimal[] minutes = sum.divideAndRemainder(MINUTE);
    BigDecimal[] hours = minutes[0].divideAndRemainder(MINUTE);
    String text = hours[0].toPlainString() + ":" + twoDigits(hours[1]);
    return minutes[1].signum() == 0 ? text : text + ":" + twoDigits(minutes[1]);
  }

  private static String twoDigits(BigDecimal number) {
    int value = number.intValueExact();
    return value < 10 ? "0" + value : Integer.toString(value);
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Total[entries=" + entries + ", values=" + values + ", invalid=" + invalid.size() + "]";
  }
}
