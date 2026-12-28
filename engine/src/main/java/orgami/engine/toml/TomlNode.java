package orgami.engine.toml;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A value of a TOML document with the place where it is written. Immutable. */
public sealed interface TomlNode {
  /** Where the value starts; for a table, its header or its first key. */
  SourcePosition position();

  /** Returns the value without positions, as Java strings, numbers, lists and maps. */
  Object plain();

  /**
   * A value without parts.
   *
   * @param value a {@code String}, {@code Long}, {@code Double}, {@code Boolean}, or a date or time
   *     of {@code java.time}
   */
  record Scalar(SourcePosition position, Object value) implements TomlNode {
    @Override
    public Object plain() {
      return value;
    }
  }

  /** An array, or an array of tables. */
  record Sequence(SourcePosition position, List<TomlNode> items) implements TomlNode {
    public Sequence {
      items = List.copyOf(items);
    }

    @Override
    public Object plain() {
      return items.stream().map(TomlNode::plain).toList();
    }
  }

  /**
   * A table of any notation.
   *
   * @param entries in the order of the text
   */
  record Table(SourcePosition position, Map<String, Entry> entries) implements TomlNode {
    public Table {
      entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    @Override
    public Map<String, Object> plain() {
      Map<String, Object> plain = new LinkedHashMap<>();
      entries.forEach((key, entry) -> plain.put(key, entry.value().plain()));
      return plain;
    }
  }

  /** The value of a key in a table. */
  record Entry(SourcePosition keyPosition, TomlNode value) {}
}
