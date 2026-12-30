package orgami.engine.toml.tomlj;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.tomlj.MutableTomlArray;
import org.tomlj.MutableTomlTable;
import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlComment;
import org.tomlj.TomlElement;
import org.tomlj.TomlEntry;
import org.tomlj.TomlInvalidTypeException;
import org.tomlj.TomlKeyValue;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlPosition;
import org.tomlj.TomlTable;
import orgami.engine.phrase.Phrase;
import orgami.engine.toml.SourcePosition;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;
import orgami.engine.toml.TomlSyntax;

/**
 * {@link TomlSyntax} on tomlj (DEP-012). No other package names a type of the library, and its
 * object binding, which works by reflection, is never used: rule A7 of the architecture tests.
 */
public final class TomljSyntax implements TomlSyntax {
  @Override
  public TomlDocument parse(String text) {
    TomlParseResult result;
    try {
      result = Toml.parse(text);
    } catch (RuntimeException e) {
      return new TomlDocument(
          new TomlNode.Table(SourcePosition.START, Map.of()), errorsBefore(text), List.of());
    }
    List<String> comments = new ArrayList<>();
    TomlNode.Table root = table(result, SourcePosition.START, comments);
    return new TomlDocument(root, errors(result), comments);
  }

  private static List<TomlDocument.SyntaxError> errors(TomlParseResult result) {
    return result.errors().stream()
        .map(error ->
            new TomlDocument.SyntaxError(
                position(error.position(), SourcePosition.START),
                SyntaxMessages.phrase(error.getMessage())))
        .toList();
  }

  /**
   * Returns what is wrong with a text on which the library throws, as tomlj 2.2.0 does for a table
   * in an inline table that is itself wrong: the errors of the lines before the one at which it
   * does, or else that line.
   */
  private static List<TomlDocument.SyntaxError> errorsBefore(String text) {
    List<TomlDocument.SyntaxError> before = List.of();
    int line = 1;
    for (int end = text.indexOf('\n'); end >= 0; end = text.indexOf('\n', end + 1)) {
      try {
        before = errors(Toml.parse(text.substring(0, end + 1)));
      } catch (RuntimeException e) {
        break;
      }
      line++;
    }
    return before.isEmpty()
        ? List.of(
            new TomlDocument.SyntaxError(
                new SourcePosition(line, 1), Phrase.of(Phrase.Kind.NOT_TOML)))
        : before;
  }

  private static TomlNode.Table table(
      TomlTable table, SourcePosition position, List<String> comments) {
    Map<String, TomlNode.Entry> entries = new LinkedHashMap<>();
    for (TomlElement element : table.elements()) {
      if (element instanceof TomlKeyValue entry) {
        SourcePosition key = position(entry.position(), position);
        entries.put(entry.key(), new TomlNode.Entry(key, value(entry, key, comments)));
      } else if (element instanceof TomlComment comment) {
        comments.addAll(comment.lines());
      }
    }
    return new TomlNode.Table(position, entries);
  }

  private static TomlNode value(TomlEntry entry, SourcePosition fallback, List<String> comments) {
    entry.comments().forEach(comment -> comments.addAll(comment.lines()));
    SourcePosition position = position(entry.value().position(), fallback);
    return switch (entry.value().get()) {
      case TomlTable table -> table(table, position, comments);
      case TomlArray array -> {
        List<TomlNode> items = new ArrayList<>();
        for (TomlElement element : array.elements()) {
          if (element instanceof TomlEntry item) {
            items.add(value(item, position(item.position(), position), comments));
          } else if (element instanceof TomlComment comment) {
            comments.addAll(comment.lines());
          }
        }
        yield new TomlNode.Sequence(position, items);
      }
      case Object scalar -> new TomlNode.Scalar(position, scalar);
    };
  }

  /** The library gives no position to a table that exists only through the name of another. */
  private static SourcePosition position(TomlPosition position, SourcePosition fallback) {
    return position == null ? fallback : new SourcePosition(position.line(), position.column());
  }

  @Override
  public String set(String text, List<Object> path, Object value) {
    return edit(text, root -> set(root, path, value));
  }

  @Override
  public String remove(String text, List<Object> path) {
    return edit(text, root -> remove(root, path));
  }

  private static void remove(MutableTomlTable root, List<Object> path) {
    List<Object> above = path.subList(0, path.size() - 1);
    Object removed =
        switch (at(root, above)) {
          case MutableTomlTable table when path.getLast() instanceof String key ->
              table.remove(List.of(key));
          case MutableTomlArray array when path.getLast() instanceof Integer index ->
              array.remove(Objects.checkIndex(index, array.size()));
          case null, default -> null;
        };
    if (removed == null) {
      throw new IllegalArgumentException("there is nothing to remove");
    }
    // Else the library would write a header for a table that only the names of others made.
    if ((removed instanceof TomlTable || removed instanceof TomlArray array && holdsTables(array))
        && !above.isEmpty()
        && above.getLast() instanceof String
        && at(root, above) instanceof TomlTable table
        && table.elements().isEmpty()) {
      remove(root, above);
    }
  }

  private static boolean holdsTables(TomlArray array) {
    return array.elements().stream()
        .anyMatch(
            item -> item instanceof TomlEntry entry && entry.value().get() instanceof TomlTable);
  }

  @Override
  public String insert(String text, List<Object> path, int index, Map<String, ?> item) {
    return edit(
        text,
        root -> {
          switch (at(root, path)) {
            case null -> {
              Objects.checkIndex(index, 1);
              MutableTomlArray array = MutableTomlArray.create();
              array.add(table(MutableTomlTable.create(), item));
              set(root, path, array);
            }
            case MutableTomlArray array -> {
              Objects.checkIndex(index, array.size() + 1);
              MutableTomlTable table = table(MutableTomlTable.create(), item);
              if (index == array.size()) {
                array.add(table);
              } else {
                array.insertBefore(index, table);
              }
            }
            default -> throw new IllegalArgumentException("not an array");
          }
        });
  }

  private static MutableTomlTable table(MutableTomlTable table, Map<String, ?> values) {
    values.forEach((key, value) -> table.set(List.of(key), libraryValue(value)));
    return table;
  }

  private static Object libraryValue(Object value) {
    return switch (value) {
      case Map<?, ?> map -> table(MutableTomlTable.createInline(), texts(map));
      case List<?> list when !list.isEmpty() && list.getFirst() instanceof Map<?, ?> -> {
        MutableTomlArray array = MutableTomlArray.create();
        list.forEach(item -> array.add(table(MutableTomlTable.create(), texts((Map<?, ?>) item))));
        yield array;
      }
      default -> value;
    };
  }

  private static Map<String, Object> texts(Map<?, ?> map) {
    Map<String, Object> copy = new LinkedHashMap<>();
    map.forEach((key, value) -> copy.put((String) key, value));
    return copy;
  }

  /** Returns what is at a path, or null. */
  private static Object at(Object container, List<Object> path) {
    Object current = container;
    for (Object step : path) {
      current =
          switch (current) {
            case TomlTable table when step instanceof String key -> table.get(List.of(key));
            case TomlArray array when step instanceof Integer index && index < array.size() ->
                array.get(index);
            case null, default -> null;
          };
    }
    return current;
  }

  private static String edit(String text, Consumer<MutableTomlTable> change) {
    TomlParseResult root = Toml.parse(text);
    if (root.hasErrors()) {
      // The library would leave the invalid lines out of what it writes.
      throw new IllegalArgumentException("the text has syntax errors");
    }
    try {
      change.accept((MutableTomlTable) root);
    } catch (TomlInvalidTypeException e) {
      throw new IllegalArgumentException(e.getMessage(), e);
    }
    // In a text without a line end the library takes that of the system.
    return text.contains("\r\n") ? root.toToml() : root.toToml().replace("\r\n", "\n");
  }

  private static void set(Object container, List<Object> path, Object value) {
    Object step = path.getFirst();
    List<Object> rest = path.subList(1, path.size());
    switch (container) {
      case MutableTomlTable table when step instanceof String key -> {
        Object current = table.get(List.of(key));
        if (current == null) {
          table.set(path.stream().map(TomljSyntax::key).toList(), value);
        } else if (!rest.isEmpty()) {
          set(current, rest, value);
        } else if (current instanceof MutableTomlArray array && value instanceof List<?> items) {
          setItems(array, items);
        } else {
          table.set(List.of(key), value);
        }
      }
      case MutableTomlArray array when step instanceof Integer index -> {
        Objects.checkIndex(index, array.size());
        if (rest.isEmpty()) {
          array.set(index, value);
        } else {
          set(array.get(index), rest, value);
        }
      }
      default -> throw new IllegalArgumentException("nothing named " + step + " can be there");
    }
  }

  private static String key(Object step) {
    if (step instanceof String key) {
      return key;
    }
    throw new IllegalArgumentException("no array to take item " + step + " from");
  }

  /** Changes only the items that differ, so that the others keep their layout and comments. */
  private static void setItems(MutableTomlArray array, List<?> items) {
    int shorter = Math.min(array.size(), items.size());
    int start = 0;
    while (start < shorter && array.get(start).equals(items.get(start))) {
      start++;
    }
    int kept = 0; // at the end
    while (kept < shorter - start
        && array.get(array.size() - 1 - kept).equals(items.get(items.size() - 1 - kept))) {
      kept++;
    }
    int end = items.size() - kept;
    while (array.size() > items.size() && array.size() - kept > start) {
      array.remove(array.size() - 1 - kept);
    }
    for (int i = start; i < end; i++) {
      if (i < array.size() - kept) {
        if (!array.get(i).equals(items.get(i))) {
          array.set(i, items.get(i));
        }
      } else if (i < array.size()) {
        array.insertBefore(i, items.get(i));
      } else {
        array.add(items.get(i));
      }
    }
  }
}
