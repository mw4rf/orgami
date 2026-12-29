package orgami.engine.toml;

import java.util.List;
import java.util.Map;

/**
 * Reads and edits TOML texts. The library in use stays behind this interface (DEP-012).
 *
 * <p>Pure: no file is read or written. A text never starts with a byte order mark.
 */
public interface TomlSyntax {
  /** Parses a text. Total: what is wrong with the text is in the result. */
  TomlDocument parse(String text);

  /**
   * Returns {@code text} with one value replaced, or added when the path names nothing yet. The
   * caller verifies the result: an implementation is trusted for the layout, not for the content.
   *
   * @param text a text without syntax error
   * @param path not empty; a {@code String} is a key, an {@code Integer} an index from 0
   * @param value a {@code String}, {@code Long}, {@code Double}, {@code Boolean} or a list of them
   * @throws IllegalArgumentException if the path crosses a value that has no such part, or if TOML
   *     cannot express the value
   */
  String set(String text, List<Object> path, Object value);

  /**
   * Returns {@code text} without a value, its key and the comments that belong to it. A table that
   * is removed takes with it the tables above that hold nothing else. The caller verifies the
   * result.
   *
   * @throws IllegalArgumentException if there is no such value
   */
  String remove(String text, List<Object> path);

  /**
   * Returns {@code text} with one more table in an array of tables, which is made if the text has
   * none. The caller verifies the result.
   *
   * @param index the place of the new table, from 0 to the number of tables
   * @param item its values: as for {@link #set}, or a map for a table on one line, or a list of
   *     maps for an array of tables
   * @throws IllegalArgumentException if there is no such place
   */
  String insert(String text, List<Object> path, int index, Map<String, ?> item);
}
