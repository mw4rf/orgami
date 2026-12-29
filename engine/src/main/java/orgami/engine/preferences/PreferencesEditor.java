package orgami.engine.preferences;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.engine.toml.ItemOrder;
import orgami.engine.toml.TomlDocument;
import orgami.engine.toml.TomlNode;
import orgami.engine.toml.ValueText;

/**
 * Changes values in the text of a preferences file. Pure: it returns the new text and writes no
 * file.
 *
 * <p>Guarantees: comments, order, layout and unknown keys stay as they are; a file with an error is
 * refused; so is a change after which the file would be invalid. Before it is returned, the new
 * text is parsed again and compared with the old one: only the characters of the value asked for
 * may differ. In a list, only the items that differ are rewritten, but the space around them may
 * change; the comment of a removed item goes with it.
 *
 * <p>A key that is not in the file is added to its table, which is created if necessary. An item of
 * an array must exist. What {@link #apply} adds or removes is one piece of the text, and the rest
 * stays; two items that change places take the comments that touch them along.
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
    return apply(text, List.of(new PreferencesChange.Set(path, value)));
  }

  /**
   * Makes several changes, one after the other, all or none. Only the text that results of all of
   * them has to be valid: two values that depend on each other can change together.
   */
  public PreferencesEdit apply(String text, List<PreferencesChange> changes) {
    PreferencesResult before = reader.read(text);
    if (before.hasErrors()) {
      return new PreferencesEdit.Refused("the file has errors", before.errors());
    }
    int mark = PreferencesReader.markLength(text);
    String newText = text.substring(mark);
    for (PreferencesChange change : changes) {
      PreferencePath path = change.path();
      if (path.steps().isEmpty()) {
        return new PreferencesEdit.Refused("no value is named", List.of());
      }
      String oldText = newText;
      boolean exact;
      try {
        newText = edited(oldText, change);
        exact = isExactly(oldText, newText, change);
      } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
        return new PreferencesEdit.Refused(path + " cannot be set: " + e.getMessage(), List.of());
      }
      if (!exact) {
        return new PreferencesEdit.Refused(
            path + " cannot be set without changing something else", List.of());
      }
    }
    if (!StandardCharsets.UTF_8.newEncoder().canEncode(newText)) {
      // Half of a surrogate pair: the file would hold another character.
      return new PreferencesEdit.Refused("a file cannot hold one of the characters", List.of());
    }
    PreferencesResult after = reader.read(newText);
    if (after.hasErrors()) {
      return new PreferencesEdit.Refused("the file would become invalid", after.errors());
    }
    return new PreferencesEdit.Done(text.substring(0, mark) + newText, after);
  }

  private static String edited(String text, PreferencesChange change) {
    List<Object> path = change.path().steps();
    return switch (change) {
      case PreferencesChange.Set(_, Object value) ->
          PreferencesReader.SYNTAX.set(text, path, value);
      case PreferencesChange.Remove _ ->
          PreferencesReader.SYNTAX.remove(text, removed(root(text), path));
      case PreferencesChange.Insert(_, int index, Map<String, ?> item) ->
          PreferencesReader.SYNTAX.insert(text, path, index, item);
      case PreferencesChange.Exchange(_, int first) -> {
        if (find(root(text), path).orElse(null) instanceof TomlNode.Sequence array) {
          yield ItemOrder.exchangeWithNext(text, array, first);
        }
        throw new IllegalArgumentException("not an array");
      }
    };
  }

  private static TomlNode.Table root(String text) {
    return PreferencesReader.SYNTAX.parse(text).root();
  }

  /** Returns the path of what goes: with its only item, the array goes. */
  private static List<Object> removed(TomlNode root, List<Object> path) {
    List<Object> above = path.subList(0, path.size() - 1);
    return path.getLast() instanceof Integer
            && find(root, above).orElse(null) instanceof TomlNode.Sequence array
            && array.items().size() == 1
        ? above
        : path;
  }

  /** Does for any change what {@link #isExactly(String, String, List, Object)} does for a value. */
  static boolean isExactly(String oldText, String newText, PreferencesChange change) {
    List<Object> path = change.path().steps();
    if (change instanceof PreferencesChange.Set(_, Object value)) {
      return isExactly(oldText, newText, path, value);
    }
    TomlDocument before = PreferencesReader.SYNTAX.parse(oldText);
    TomlDocument after = PreferencesReader.SYNTAX.parse(newText);
    if (!after.errors().isEmpty()) {
      return false;
    }
    Object was = before.root().plain();
    Object is = after.root().plain();
    int start = commonPrefix(oldText, newText);
    int kept = start + commonSuffix(oldText, newText);
    return switch (change) {
      case PreferencesChange.Set _ -> throw new AssertionError();
      case PreferencesChange.Remove _ -> {
        List<Object> removed = removed(before.root(), path);
        yield kept >= newText.length()
            && is.equals(without(was, removed, holdsTables(find(before.root(), removed))))
            && isSubsequence(after.comments(), before.comments());
      }
      case PreferencesChange.Insert(_, int index, Map<String, ?> item) ->
          kept >= oldText.length()
              && is.equals(with(was, path, inserted(find(before.root(), path), index, item)))
              && after.comments().equals(before.comments());
      case PreferencesChange.Exchange(_, int first) -> {
        List<Object> items = new ArrayList<>((List<?>) find(before.root(), path).get().plain());
        Collections.swap(items, first, first + 1);
        yield is.equals(with(was, path, items))
            && Arrays.equals(oldText.chars().sorted().toArray(), newText.chars().sorted().toArray())
            && sorted(after.comments()).equals(sorted(before.comments()));
      }
    };
  }

  /** Whether what goes may be all that made the table above it. */
  private static boolean holdsTables(Optional<TomlNode> node) {
    return node.orElse(null) instanceof TomlNode.Table
        || node.orElse(null) instanceof TomlNode.Sequence array
            && array.items().stream().anyMatch(TomlNode.Table.class::isInstance);
  }

  private static List<String> sorted(List<String> texts) {
    return texts.stream().sorted().toList();
  }

  private static List<Object> inserted(Optional<TomlNode> array, int index, Map<String, ?> item) {
    List<Object> items = new ArrayList<>();
    array.ifPresent(node -> items.addAll((List<?>) node.plain()));
    items.add(index, item);
    return items;
  }

  /**
   * Returns a copy of a plain value without one part.
   *
   * @param prune whether a table that the removal leaves empty goes too
   */
  private static Object without(Object container, List<Object> path, boolean prune) {
    Object step = path.getFirst();
    if (container instanceof List<?> list && step instanceof Integer index) {
      List<Object> copy = new ArrayList<>(list);
      if (path.size() == 1) {
        copy.remove((int) index);
      } else {
        copy.set(index, without(list.get(index), path.subList(1, path.size()), prune));
      }
      return copy;
    }
    Map<Object, Object> copy = new LinkedHashMap<>((Map<?, ?>) container);
    if (path.size() == 1) {
      copy.remove(step);
      return copy;
    }
    Object rest = without(copy.get(step), path.subList(1, path.size()), prune);
    if (prune && rest instanceof Map<?, ?> map && map.isEmpty()) {
      copy.remove(step);
    } else {
      copy.put(step, rest);
    }
    return copy;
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

  static Optional<TomlNode> find(TomlNode node, List<Object> path) {
    if (path.isEmpty()) {
      return Optional.of(node);
    }
    List<Object> rest = path.subList(1, path.size());
    return switch (node) {
      case TomlNode.Table table when table.entries().containsKey(path.getFirst()) ->
          find(table.entries().get(path.getFirst()).value(), rest);
      case TomlNode.Sequence sequence
          when path.getFirst() instanceof Integer index && index < sequence.items().size() ->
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
