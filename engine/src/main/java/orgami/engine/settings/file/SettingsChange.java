package orgami.engine.settings.file;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;

/**
 * A key of the preferences that an import changes.
 *
 * @param key made of keys alone. An array of tables, such as {@code view}, is one key, whatever
 *     differs in it. So is a table that has nothing in it.
 */
public record SettingsChange(PreferencePath key, Kind kind) {
  /** How it changes. */
  public enum Kind {
    ADDED,
    REMOVED,
    CHANGED
  }

  /**
   * Returns what differs between what two texts say, and not between how they are written: first
   * what the new one has, in its order, then what it has no longer.
   */
  static List<SettingsChange> between(PreferencesDocument before, PreferencesDocument after) {
    List<SettingsChange> changes = new ArrayList<>();
    List<SettingsChange> removed = new ArrayList<>();
    compare(new PreferencePath(List.of()), root(before), root(after), changes, removed);
    changes.addAll(removed);
    return List.copyOf(changes);
  }

  private static Map<?, ?> root(PreferencesDocument document) {
    return (Map<?, ?>) document.value(new PreferencePath(List.of())).orElseThrow();
  }

  private static void compare(
      PreferencePath above,
      Map<?, ?> before,
      Map<?, ?> after,
      List<SettingsChange> changes,
      List<SettingsChange> removed) {
    after.forEach((key, value) -> {
      PreferencePath path = above.key((String) key);
      Object former = before.get(key);
      if (former == null) {
        add(path, value, Kind.ADDED, changes);
      } else if (former instanceof Map<?, ?> table && value instanceof Map<?, ?> newTable) {
        compare(path, table, newTable, changes, removed);
      } else if (!former.equals(value)) {
        changes.add(new SettingsChange(path, Kind.CHANGED));
      }
    });
    before.forEach((key, value) -> {
      if (!after.containsKey(key)) {
        add(above.key((String) key), value, Kind.REMOVED, removed);
      }
    });
  }

  private static void add(
      PreferencePath path, Object value, Kind kind, List<SettingsChange> changes) {
    if (value instanceof Map<?, ?> table && !table.isEmpty()) {
      table.forEach((key, inner) -> add(path.key((String) key), inner, kind, changes));
    } else {
      changes.add(new SettingsChange(path, kind));
    }
  }

  /** Leaves out the key, which may have a word of the user: a keyword, a tag, a command. */
  @Override
  public String toString() {
    return "SettingsChange[" + kind + "]";
  }
}
