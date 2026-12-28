package orgami.engine.toml;

import java.util.List;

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
}
