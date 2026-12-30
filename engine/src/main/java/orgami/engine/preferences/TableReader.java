package orgami.engine.preferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import orgami.engine.toml.SourcePosition;
import orgami.engine.toml.TomlNode;

/**
 * Takes the values out of one table and reports what is wrong with them. A method returns the
 * fallback when the key is absent, and after an error, when the value no longer matters because the
 * whole file is set aside.
 *
 * <p>The keys asked for are the keys that exist: {@link #reportUnknownKeys} reports the others.
 */
final class TableReader {
  private final PreferencePath path;
  private final TomlNode.Table table;
  private final Problems problems;
  private final Set<String> known = new HashSet<>();

  TableReader(PreferencePath path, TomlNode.Table table, Problems problems) {
    this.path = path;
    this.table = table;
    this.problems = problems;
  }

  void reportUnknownKeys() {
    table
        .entries()
        .forEach((key, entry) -> {
          if (!known.contains(key)) {
            problems.warning(entry.keyPosition(), path.key(key), "unknown key, ignored");
          }
        });
  }

  boolean has(String key) {
    known.add(key);
    return table.entries().containsKey(key);
  }

  /** Returns the keys of an open table, whose names are chosen by the user. */
  Set<String> keys(TextRule rule) {
    table
        .entries()
        .forEach((key, entry) -> {
          if (!rule.accepts().test(key)) {
            problems.error(
                entry.keyPosition(), path.key(key), "expected as key " + rule.expected());
          }
        });
    return table.entries().keySet();
  }

  boolean flag(String key, boolean fallback) {
    return node(key).flatMap(node -> flag(path.key(key), node)).orElse(fallback);
  }

  private Optional<Boolean> flag(PreferencePath at, TomlNode node) {
    if (node.plain() instanceof Boolean flag) {
      return Optional.of(flag);
    }
    return mismatch(at, node, "true or false");
  }

  int whole(String key, int fallback, int min, int max) {
    String expected =
        min == Integer.MIN_VALUE
            ? "a whole number"
            : max == Integer.MAX_VALUE
                ? "a whole number, at least " + min
                : "a whole number from " + min + " to " + max;
    return node(key)
        .flatMap(node ->
            node.plain() instanceof Long number && number >= min && number <= max
                ? Optional.of(number.intValue())
                : this.<Integer>mismatch(path.key(key), node, expected))
        .orElse(fallback);
  }

  double positive(String key, double fallback) {
    return node(key)
        .flatMap(node ->
            node.plain() instanceof Number number
                    && number.doubleValue() > 0
                    && Double.isFinite(number.doubleValue())
                ? Optional.of(number.doubleValue())
                : this.<Double>mismatch(path.key(key), node, "a number greater than 0"))
        .orElse(fallback);
  }

  String text(String key, String fallback, TextRule rule) {
    return text(key, rule).orElse(fallback);
  }

  Optional<String> text(String key, TextRule rule) {
    return node(key).flatMap(node -> text(path.key(key), node, rule));
  }

  /** Reads a text whose empty value means that there is none. */
  Optional<String> textOrNone(String key, Optional<String> fallback, TextRule rule) {
    if (node(key).filter(node -> node.plain().equals("")).isPresent()) {
      return Optional.empty();
    }
    return text(key, rule).or(() -> fallback);
  }

  /** Reads a text that the table must have. */
  String required(String key, TextRule rule) {
    return requiredNode(key, rule.expected())
        .flatMap(node -> text(path.key(key), node, rule))
        .orElse("");
  }

  private Optional<String> text(PreferencePath at, TomlNode node, TextRule rule) {
    if (node.plain() instanceof String text && rule.accepts().test(text)) {
      return Optional.of(text);
    }
    return mismatch(at, node, rule.expected());
  }

  List<String> texts(String key, List<String> fallback, TextRule rule) {
    return items(key)
        .map(items ->
            items.entrySet().stream()
                .flatMap(item -> text(item.getKey(), item.getValue(), rule).stream())
                .toList())
        .orElse(fallback);
  }

  /** Reads a list that the table must have, with at least one item. */
  List<String> requiredTexts(String key, TextRule rule) {
    Optional<TomlNode> node = requiredNode(key, "a list, each item " + rule.expected());
    node.ifPresent(found -> checkNotEmpty(key));
    return node.isPresent() ? texts(key, List.of(), rule) : List.of();
  }

  void checkNotEmpty(String key) {
    node(key)
        .filter(
            node -> node instanceof TomlNode.Sequence(_, List<TomlNode> items) && items.isEmpty())
        .ifPresent(node -> error(key, "expected at least one item"));
  }

  <W extends PreferenceWord> W word(String key, W fallback, W[] words) {
    return node(key).flatMap(node -> word(path.key(key), node, words, Map.of())).orElse(fallback);
  }

  <W extends PreferenceWord> Optional<W> word(String key, W[] words) {
    return node(key).flatMap(node -> word(path.key(key), node, words, Map.of()));
  }

  /** Reads a word that has synonyms, which the messages do not mention. */
  <W extends PreferenceWord> W word(String key, W fallback, W[] words, Map<String, W> synonyms) {
    return node(key).flatMap(node -> word(path.key(key), node, words, synonyms)).orElse(fallback);
  }

  <W extends PreferenceWord> W requiredWord(String key, W fallback, W[] words) {
    return requiredNode(key, expected(words))
        .flatMap(node -> word(path.key(key), node, words, Map.of()))
        .orElse(fallback);
  }

  /** Reads a list of words, empty if the key is absent. */
  <W extends PreferenceWord> List<W> words(String key, W[] words) {
    return items(key)
        .map(items ->
            items.entrySet().stream()
                .flatMap(item -> word(item.getKey(), item.getValue(), words, Map.of()).stream())
                .toList())
        .orElse(List.of());
  }

  private <W extends PreferenceWord> Optional<W> word(
      PreferencePath at, TomlNode node, W[] words, Map<String, W> synonyms) {
    return Stream.of(words)
        .filter(word -> word.word().equals(node.plain()))
        .findFirst()
        .or(() -> Optional.ofNullable(synonyms.get(node.plain())))
        .or(() -> mismatch(at, node, expected(words)));
  }

  private static String expected(PreferenceWord[] words) {
    return oneOf(Stream.of(words).map(PreferenceWord::word).toList());
  }

  /** Returns {@code "a", "b" or "c"}. */
  static String oneOf(List<String> words) {
    List<String> quoted = words.stream().map(TableReader::quoted).toList();
    int last = quoted.size() - 1;
    return last == 0
        ? quoted.getFirst()
        : String.join(", ", quoted.subList(0, last)) + " or " + quoted.get(last);
  }

  /** Reads a table; an absent one is read as empty. */
  TableReader table(String key) {
    return node(key)
        .flatMap(node -> table(path.key(key), node))
        .orElseGet(() ->
            new TableReader(
                path.key(key), new TomlNode.Table(table.position(), Map.of()), problems));
  }

  Optional<TableReader> requiredTable(String key, String expected) {
    return requiredNode(key, expected).flatMap(node -> table(path.key(key), node));
  }

  private Optional<TableReader> table(PreferencePath at, TomlNode node) {
    return node instanceof TomlNode.Table found
        ? Optional.of(new TableReader(at, found, problems))
        : mismatch(at, node, "a table");
  }

  /** Reads an array of tables. The keys that {@code read} does not ask for are reported. */
  <T> List<T> tables(String key, List<T> fallback, Function<TableReader, T> read) {
    return items(key)
        .map(items -> {
          List<T> values = new ArrayList<>();
          items.forEach((at, node) ->
              table(at, node)
                  .ifPresent(item -> {
                    values.add(read.apply(item));
                    item.reportUnknownKeys();
                  }));
          return values;
        })
        .orElse(fallback);
  }

  /** Reads an open table of texts. */
  Map<String, String> textByKey(String key, TextRule keyRule, TextRule valueRule) {
    TableReader open = table(key);
    Map<String, String> texts = new LinkedHashMap<>();
    for (String name : open.keys(keyRule)) {
      open.text(name, valueRule).ifPresent(text -> texts.put(name, text));
    }
    return texts;
  }

  private Optional<Map<PreferencePath, TomlNode>> items(String key) {
    return node(key)
        .flatMap(node -> {
          if (!(node instanceof TomlNode.Sequence(_, List<TomlNode> nodes))) {
            return mismatch(path.key(key), node, "an array");
          }
          Map<PreferencePath, TomlNode> items = new LinkedHashMap<>();
          for (TomlNode item : nodes) {
            items.put(path.key(key).item(items.size()), item);
          }
          return Optional.of(items);
        });
  }

  /** Tells whether a key holds true or false, for the preferences that also accept a text. */
  boolean isFlag(String key) {
    return node(key).filter(node -> node.plain() instanceof Boolean).isPresent();
  }

  boolean isNumber(String key) {
    return node(key).filter(node -> node.plain() instanceof Long).isPresent();
  }

  /** Reports an error at the value of a key, or at the table if it has no such key. */
  void error(String key, String message) {
    problems.error(positionOf(key), path.key(key), message);
  }

  void warning(String key, String message) {
    problems.warning(positionOf(key), path.key(key), message);
  }

  void note(String key, String message) {
    problems.note(positionOf(key), path.key(key), message);
  }

  /** Reports a problem of the table as a whole. */
  void error(String message) {
    problems.error(table.position(), path, message);
  }

  /** Reports the items of a list that {@code message} finds wrong; an empty one is right. */
  void warnItems(String key, Function<String, Optional<String>> message) {
    checkItems(key, message, problems::warning);
  }

  /** As {@link #warnItems}; blank texts are left to the rule that reads the list. */
  void errorItems(String key, Function<String, Optional<String>> message) {
    checkItems(
        key, text -> text.isBlank() ? Optional.empty() : message.apply(text), problems::error);
  }

  /** Reports a problem at a place. */
  private interface Report {
    void add(SourcePosition position, PreferencePath path, String message);
  }

  private void checkItems(String key, Function<String, Optional<String>> message, Report report) {
    if (node(key).orElse(null) instanceof TomlNode.Sequence(_, List<TomlNode> items)) {
      for (int i = 0; i < items.size(); i++) {
        TomlNode item = items.get(i);
        PreferencePath at = path.key(key).item(i);
        if (item.plain() instanceof String text) {
          message.apply(text).ifPresent(found -> report.add(item.position(), at, found));
        }
      }
    }
  }

  private SourcePosition positionOf(String key) {
    return node(key).map(TomlNode::position).orElse(table.position());
  }

  private Optional<TomlNode> node(String key) {
    known.add(key);
    return Optional.ofNullable(table.entries().get(key)).map(TomlNode.Entry::value);
  }

  private Optional<TomlNode> requiredNode(String key, String expected) {
    Optional<TomlNode> node = node(key);
    if (node.isEmpty()) {
      problems.error(table.position(), path.key(key), "missing, expected " + expected);
    }
    return node;
  }

  /** Reports the error and returns nothing, whatever the type wanted. */
  private <T> Optional<T> mismatch(PreferencePath at, TomlNode node, String expected) {
    problems.error(node.position(), at, "expected " + expected + ", found " + describe(node));
    return Optional.empty();
  }

  private static String describe(TomlNode node) {
    return switch (node) {
      case TomlNode.Table _ -> "a table";
      case TomlNode.Sequence _ -> "an array";
      case TomlNode.Scalar(_, String text) -> "the text " + quoted(text);
      case TomlNode.Scalar(_, Object value) -> value.toString();
    };
  }

  static String quoted(String text) {
    return '"' + text + '"';
  }
}
