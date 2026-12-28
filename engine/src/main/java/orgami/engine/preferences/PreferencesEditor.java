package orgami.engine.preferences;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;
import orgami.engine.toml.ValueText;

/**
 * Changes one value in the text of a preferences file. Pure: it returns the new text and writes no
 * file.
 *
 * <p>Guarantees: comments, order, layout and unknown keys stay as they are; a file with an error is
 * refused; so is a change after which the file would be invalid. Before it is returned, the new
 * text is parsed again and compared with the old one: only the characters of the value asked for
 * may differ. In a list, only the items that differ are rewritten, but the space around them may
 * change; the comment of a removed item goes with it.
 *
 * <p>A key that is not in the file is added to its table, which is created if necessary. An item of
 * an array must exist.
 */
public final class PreferencesEditor {
  private final PreferencesReader reader = new PreferencesReader();

  /** Makes an editor, which keeps nothing between two calls. */
  public PreferencesEditor() {}

  /** Sets a text, or one of the words of a {@link PreferenceWord}. */
  public PreferencesEdit set(String text, PreferencePath path, String value) {
    return change(text, path, value);
  }

  /** Sets a whole number. */
  public PreferencesEdit set(String text, PreferencePath path, long value) {
    return change(text, path, value);
  }

  /** Sets a decimal number. */
  public PreferencesEdit set(String text, PreferencePath path, double value) {
    return change(text, path, value);
  }

  /** Sets true or false. */
  public PreferencesEdit set(String text, PreferencePath path, boolean value) {
    return change(text, path, value);
  }

  /** Sets a list of texts, keeping the items that are already there as they are written. */
  public PreferencesEdit set(String text, PreferencePath path, List<String> value) {
    return change(text, path, List.copyOf(value));
  }

  private PreferencesEdit change(String text, PreferencePath path, Object value) {
    if (path.steps().isEmpty()) {
      return new PreferencesEdit.Refused("no value is named", List.of());
    }
    PreferencesResult before = reader.read(text);
    if (before.hasErrors()) {
      return new PreferencesEdit.Refused("the file has errors", before.errors());
    }
    int mark = PreferencesReader.markLength(text);
    String oldText = text.substring(mark);
    String newText;
    try {
      newText = PreferencesReader.SYNTAX.set(oldText, path.steps(), value);
    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
      return new PreferencesEdit.Refused(path + " cannot be set: " + e.getMessage(), List.of());
    }
    if (!isExactly(oldText, newText, path.steps(), value)) {
      return new PreferencesEdit.Refused(
          path + " cannot be set without changing something else", List.of());
    }
    PreferencesResult after = reader.read(newText);
    if (after.hasErrors()) {
      return new PreferencesEdit.Refused("the file would become invalid", after.errors());
    }
    return new PreferencesEdit.Done(text.substring(0, mark) + newText, after);
  }

  /**
   * Tells whether the new text differs from the old one by the value at {@code path} and nothing
   * else. The library that made it is not trusted (DEP-012).
   */
  static boolean isExactly(String oldText, String newText, List<Object> path, Object value) {
    TomlDocument before = PreferencesReader.SYNTAX.parse(oldText);
    TomlDocument after = PreferencesReader.SYNTAX.parse(newText);
    if (!after.errors().isEmpty()
        || !after.root().plain().equals(with(before.root().plain(), path, value))) {
      return false;
    }
    int start = commonPrefix(oldText, newText);
    int end = oldText.length() - commonSuffix(oldText, newText);
    TomlNode replaced = find(before.root(), path).orElse(null);
    if (replaced == null) {
      return start >= end && after.comments().equals(before.comments());
    }
    int valueStart = replaced.position().offsetIn(oldText);
    boolean inside = start >= valueStart && end <= ValueText.end(oldText, valueStart);
    boolean removesItems =
        replaced instanceof TomlNode.Sequence sequence
            && value instanceof List<?> items
            && items.size() < sequence.items().size();
    return inside
        && (removesItems
            ? isSubsequence(after.comments(), before.comments())
            : after.comments().equals(before.comments()));
  }

  /** Tells whether {@code part} is {@code whole} without some of its items. */
  private static boolean isSubsequence(List<String> part, List<String> whole) {
    Iterator<String> rest = whole.iterator();
    return part.stream()
        .allMatch(item -> {
          while (rest.hasNext()) {
            if (rest.next().equals(item)) {
              return true;
            }
          }
          return false;
        });
  }

  /** Returns a copy of a plain value with one part replaced or added. */
  private static Object with(Object container, List<Object> path, Object value) {
    if (path.isEmpty()) {
      return value;
    }
    List<Object> rest = path.subList(1, path.size());
    if (path.getFirst() instanceof Integer index && container instanceof List<?> list) {
      List<Object> copy = new ArrayList<>(list);
      copy.set(index, with(list.get(index), rest, value));
      return copy;
    }
    Map<Object, Object> copy =
        container instanceof Map<?, ?> map ? new LinkedHashMap<>(map) : new LinkedHashMap<>();
    copy.put(path.getFirst(), with(copy.get(path.getFirst()), rest, value));
    return copy;
  }

  private static Optional<TomlNode> find(TomlNode node, List<Object> path) {
    if (path.isEmpty()) {
      return Optional.of(node);
    }
    List<Object> rest = path.subList(1, path.size());
    return switch (node) {
      case TomlNode.Table table when table.entries().containsKey(path.getFirst()) ->
          find(table.entries().get(path.getFirst()).value(), rest);
      case TomlNode.Sequence sequence when path.getFirst() instanceof Integer index ->
          find(sequence.items().get(index), rest);
      default -> Optional.empty();
    };
  }

  private static int commonPrefix(String a, String b) {
    int length = 0;
    while (length < a.length() && length < b.length() && a.charAt(length) == b.charAt(length)) {
      length++;
    }
    return length;
  }

  private static int commonSuffix(String a, String b) {
    int length = 0;
    while (length < a.length()
        && length < b.length()
        && a.charAt(a.length() - 1 - length) == b.charAt(b.length() - 1 - length)) {
      length++;
    }
    return length;
  }
}
