package orgami.engine.view;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.DateField;
import orgami.engine.query.Quantity;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;

/**
 * One criterion of {@code sort} in a view: {@code priority} (the highest first), {@code scheduled},
 * {@code deadline}, {@code closed} (the earliest first), {@code title}, {@code category}, {@code
 * keyword}, or the name of a property. A minus in front reverses it. What has no value comes last
 * in both directions. Sorting is stable: equal rows keep the order they had.
 */
final class SortOrder {
  private static final int MINUTES = 100 * 60;

  private final Function<EntryInfo, Optional<Comparable<Object>>> value;
  private final boolean descending;

  private SortOrder(Function<EntryInfo, Optional<Comparable<Object>>> value, boolean descending) {
    this.value = value;
    this.descending = descending;
  }

  /** Reads a criterion; nothing if it names neither a word nor a property that has a type. */
  static Optional<SortOrder> parse(String text, List<TypedProperty> properties) {
    boolean descending = text.startsWith("-");
    String name = descending ? text.substring(1) : text;
    return value(name, properties).map(value -> new SortOrder(value, descending));
  }

  private static Optional<Function<EntryInfo, Optional<Comparable<Object>>>> value(
      String name, List<TypedProperty> properties) {
    return switch (name) {
      case "priority" -> Optional.of(entry -> key(-entry.prioritySortValue()));
      case "scheduled" -> Optional.of(date(DateField.SCHEDULED));
      case "deadline" -> Optional.of(date(DateField.DEADLINE));
      case "closed" -> Optional.of(date(DateField.CLOSED));
      case "title" -> Optional.of(entry -> key(folded(entry.title())));
      case "category" -> Optional.of(entry -> key(folded(entry.category())));
      case "keyword" -> Optional.of(entry -> entry.keyword().flatMap(SortOrder::key));
      default ->
          PropertyDefinition.isTyped(properties, name)
              ? Optional.of(entry -> property(entry, name))
              : Optional.empty();
    };
  }

  /** The values of one criterion are all of one class, so that they compare with each other. */
  @SuppressWarnings("unchecked")
  private static Optional<Comparable<Object>> key(Object value) {
    return Optional.of((Comparable<Object>) value);
  }

  private static String folded(String text) {
    return text.toLowerCase(Locale.ROOT);
  }

  /** A date without time comes before the times of its day. */
  private static Function<EntryInfo, Optional<Comparable<Object>>> date(DateField field) {
    return entry -> field.stamps(entry).stream().findFirst().flatMap(SortOrder::instant);
  }

  private static Optional<Comparable<Object>> instant(OrgTimestamp stamp) {
    DateStamp first =
        switch (stamp) {
          case DateStamp date -> date;
          case DateRange range -> range.start();
          default -> null;
        };
    if (first == null) {
      return Optional.empty();
    }
    long time = first.start().map(ClockTime::toMinutes).orElse(-1) + 1L;
    return first
        .date()
        .toLocalDate()
        .map(LocalDate::toEpochDay)
        .flatMap(day -> key(day * (MINUTES + 1L) + time));
  }

  private static Optional<Comparable<Object>> property(EntryInfo entry, String name) {
    PropertyDefinition definition = PropertyDefinition.of(entry, name);
    return entry
        .property(name)
        .map(PropertyValue::text)
        .filter(text -> !text.isEmpty())
        .flatMap(definition::parse)
        .flatMap(value -> {
          if (value instanceof TypedValue.Date(LocalDate date)) {
            return key(date);
          }
          Optional<BigDecimal> quantity = Quantity.of(value);
          return quantity.isPresent() ? key(quantity.get()) : key(folded(value.format()));
        });
  }

  /** Returns rows in this order. */
  List<ViewResult.Row> sort(List<ViewResult.Row> rows) {
    record Keyed(ViewResult.Row row, Optional<Comparable<Object>> key) {}

    Comparator<Keyed> byValue = Comparator.comparing(keyed -> keyed.key().orElseThrow());
    List<Keyed> present = new ArrayList<>();
    List<ViewResult.Row> missing = new ArrayList<>();
    for (ViewResult.Row row : rows) {
      Optional<Comparable<Object>> key = value.apply(row.entry());
      if (key.isPresent()) {
        present.add(new Keyed(row, key));
      } else {
        missing.add(row);
      }
    }
    present.sort(descending ? byValue.reversed() : byValue);
    List<ViewResult.Row> sorted = new ArrayList<>(rows.size());
    present.forEach(keyed -> sorted.add(keyed.row()));
    sorted.addAll(missing);
    return Collections.unmodifiableList(sorted);
  }
}
