package orgami.engine.query;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import orgami.engine.index.EntryInfo;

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

  /** Groups by the first day of the first of these dates that an entry has. */
  static Grouping day(List<DateField> fields) {
    List<DateField> order = List.copyOf(fields);
    return entry -> {
      for (DateField field : order) {
        Optional<Days> days = field.days(entry);
        if (days.isPresent()) {
          return new GroupKey.Day(days.get().first()).alone();
        }
      }
      return new GroupKey.Missing().alone();
    };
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
