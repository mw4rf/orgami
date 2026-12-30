package orgami.engine.query;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.properties.PropertyDefinition;
import orgami.engine.properties.TypedValue;

/** Says in which groups an entry is: one, except for tags. */
@FunctionalInterface
public interface Grouping {
  /** Returns the groups of an entry, one at least, each once. */
  List<GroupKey> keys(EntryInfo entry);

  Grouping NONE = entry -> new GroupKey.Everything().alone();
  Grouping CATEGORY = entry -> new GroupKey.Named(entry.category()).alone();
  Grouping KEYWORD = entry -> keyOf(entry.keyword().map(GroupKey.Named::new));

  /** An entry is in the group of each of its tags, inherited ones included. */
  Grouping TAG =
      entry -> {
        List<GroupKey> tags =
            entry.tags().stream().distinct().<GroupKey>map(GroupKey.Named::new).toList();
        return tags.isEmpty() ? new GroupKey.Missing().alone() : tags;
      };

  Grouping PARENT = entry -> keyOf(entry.parent().map(GroupKey.Under::new));
  Grouping FILE = entry -> new GroupKey.InFile(entry.file().path()).alone();

  /**
   * Groups by the first day of the first of these dates that an entry has.
   *
   * @param computed chooses the day of a date that an expression of the diary gives
   */
  static Grouping day(List<DateField> fields, ComputedDays computed) {
    List<DateField> order = List.copyOf(fields);
    return entry -> {
      for (DateField field : order) {
        Optional<Days> days = field.days(entry, computed);
        if (days.isPresent()) {
          return new GroupKey.Day(days.get().first()).alone();
        }
      }
      return new GroupKey.Missing().alone();
    };
  }

  /** Groups by the month of the first day of a date. */
  static Grouping month(DateField field, ComputedDays computed) {
    return month(List.of(field), computed);
  }

  /** Groups by the month of the day of {@link #day}. */
  static Grouping month(List<DateField> fields, ComputedDays computed) {
    Grouping day = day(fields, computed);
    return entry -> day.keys(entry).stream().map(GroupKey::byMonth).toList();
  }

  /**
   * Groups by the month of a property that holds a date. An entry whose value is no date is in the
   * group of that value.
   */
  static Grouping month(String property) {
    PropertyDefinition definition = new PropertyDefinition(Type.DATE, List.of(), true);
    return entry ->
        keyOf(
            valueOf(entry, property)
                .map(text ->
                    definition.parse(text).orElse(null) instanceof TypedValue.Date(LocalDate day)
                        ? monthOf(day)
                        : new GroupKey.Named(text)));
  }

  /**
   * Groups by the value of a property, inherited if the preferences say so. A value that does not
   * match the type is a group of its own.
   */
  static Grouping value(String property) {
    return entry ->
        keyOf(
            valueOf(entry, property)
                .map(text ->
                    PropertyDefinition.of(entry, property)
                        .parse(text)
                        .<GroupKey>map(GroupKey.Value::new)
                        .orElseGet(() -> new GroupKey.Named(text))));
  }

  private static Optional<String> valueOf(EntryInfo entry, String property) {
    return entry.property(property).map(PropertyValue::text).filter(text -> !text.isEmpty());
  }

  private static GroupKey monthOf(LocalDate day) {
    return new GroupKey.Month(YearMonth.from(day));
  }

  private static List<GroupKey> keyOf(Optional<? extends GroupKey> key) {
    return key.isPresent() ? List.of(key.get()) : new GroupKey.Missing().alone();
  }

  /**
   * Sorts things into groups.
   *
   * @return the groups in {@link GroupKey#ORDER}, each with its things in the order given
   */
  static <T> Map<GroupKey, List<T>> group(
      Iterable<T> things, Function<? super T, List<GroupKey>> keys) {
    Map<GroupKey, List<T>> groups = new TreeMap<>(GroupKey.ORDER);
    for (T thing : things) {
      for (GroupKey key : keys.apply(thing)) {
        groups.computeIfAbsent(key, _ -> new ArrayList<>()).add(thing);
      }
    }
    groups.replaceAll((_, group) -> Collections.unmodifiableList(group));
    return Collections.unmodifiableMap(groups);
  }
}
