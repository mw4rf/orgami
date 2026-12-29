package orgami.engine.preferences;

import java.util.List;
import java.util.Map;

/** One change to the text of a preferences file, for {@link PreferencesEditor#apply}. */
public sealed interface PreferencesChange {
  /** The value that changes; for an array, the array. */
  PreferencePath path();

  /**
   * Gives a value to a key, which is added if it is absent. The items of a path must exist.
   *
   * @param value a {@code String}, {@code Long}, {@code Double}, {@code Boolean} or a list of
   *     {@code String}
   */
  record Set(PreferencePath path, Object value) implements PreferencesChange {}

  /**
   * Takes a key or an item out of the file, with its comments. An array that would be left empty
   * goes too.
   */
  record Remove(PreferencePath path) implements PreferencesChange {}

  /**
   * Adds a table to an array of tables, which is made if it is absent.
   *
   * @param index the place of the new table, from 0 to the number of tables
   * @param item its values in order: as for {@link Set}, a map for a table on one line, or a list
   *     of maps for an array of tables
   */
  record Insert(PreferencePath path, int index, Map<String, ?> item) implements PreferencesChange {}

  /** Exchanges an item of an array with the one after it. */
  record Exchange(PreferencePath path, int first) implements PreferencesChange {}

  /** Makes a {@link Set} of a list of texts. */
  static PreferencesChange set(PreferencePath path, List<String> value) {
    return new Set(path, List.copyOf(value));
  }
}
