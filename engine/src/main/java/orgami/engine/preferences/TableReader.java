package orgami.engine.preferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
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
            problems.warning(entry.keyPosition(), path.key(key), Phrase.of(Kind.UNKNOWN_KEY));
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
                entry.keyPosition(),
                path.key(key),
                Phrase.of(Kind.EXPECTED_AS_KEY, rule.expected()));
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
    return mismatch(at, node, Phrase.of(Kind.TRUE_OR_FALSE));
  }

  int whole(String key, int fallback, int min, int max) {
    Phrase expected =
        min == Integer.MIN_VALUE
            ? Phrase.of(Kind.WHOLE_NUMBER)
            : max == Integer.MAX_VALUE
                ? Phrase.of(Kind.WHOLE_NUMBER_FROM, min)
                : Phrase.of(Kind.WHOLE_NUMBER_BETWEEN, min, max);
    return node(key)
        .flatMap(node ->
            node.plain() instanceof Long number && number >= min && number <= max
                ? Optional.of(number.intValue())
                : this.<Integer>mismatch(path.key(key), node, expected))
        .orElse(fallback);
  }

  /** Reads a whole number that is 0 or between two limits. */
  int zeroOrWhole(String key, int fallback, int min, int max) {
    Phrase expected = Phrase.of(Kind.OR, 0, Phrase.of(Kind.WHOLE_NUMBER_BETWEEN, min, max));
    return node(key)
        .flatMap(node ->
            node.plain() instanceof Long number && (number == 0 || number >= min && number <= max)
                ? Optional.of(number.intValue())
                : this.<Integer>mismatch(path.key(key), node, expected))
        .orElse(fallback);
  }

  /** Reads a whole number that is one of a few. */
  int oneOf(String key, int fallback, List<Integer> numbers) {
    return node(key)
        .flatMap(node ->
            numbers.stream()
                .filter(number -> node.plain() instanceof Long found && found == number.longValue())
                .findFirst()
                .or(() -> mismatch(path.key(key), node, Phrase.of(Kind.ONE_OF, numbers))))
        .orElse(fallback);
  }

  /** Reads a list of whole numbers that a rule accepts as a whole. */
  List<Integer> wholes(
      String key, List<Integer> fallback, Predicate<List<Integer>> rule, Phrase expected) {
    Optional<Map<PreferencePath, TomlNode>> items = items(key);
    if (items.isEmpty()) {
      return fallback;
    }
    List<Integer> numbers = new ArrayList<>();
    for (TomlNode item : items.get().values()) {
      if (item.plain() instanceof Long number && number == number.intValue()) {
        numbers.add(number.intValue());
      }
    }
    if (numbers.size() == items.get().size() && rule.test(numbers)) {
      return numbers;
    }
    error(key, Phrase.of(Kind.EXPECTED, expected));
    return fallback;
  }

  /** Reads a whole number that the table must have; {@code min} after an error. */
  int requiredWhole(String key, int min, int max) {
    return requiredNode(key, Phrase.of(Kind.WHOLE_NUMBER_BETWEEN, min, max)).isPresent()
        ? whole(key, min, min, max)
        : min;
  }

  double positive(String key, double fallback) {
    return node(key)
        .flatMap(node ->
            node.plain() instanceof Number number
                    && number.doubleValue() > 0
                    && Double.isFinite(number.doubleValue())
                ? Optional.of(number.doubleValue())
                : this.<Double>mismatch(path.key(key), node, Phrase.of(Kind.POSITIVE_NUMBER)))
        .orElse(fallback);
  }

  /** Reads a number with or without decimals, between two limits that are allowed too. */
  double decimal(String key, double fallback, double min, double max) {
    Phrase expected = Phrase.of(Kind.NUMBER_BETWEEN, plain(min), plain(max));
    return node(key)
        .flatMap(node ->
            node.plain() instanceof Number number
                    && number.doubleValue() >= min
                    && number.doubleValue() <= max
                ? Optional.of(number.doubleValue())
                : this.<Double>mismatch(path.key(key), node, expected))
        .orElse(fallback);
  }

  /** Returns a limit as a user writes it: 3 and not 3.0. */
  private static String plain(double number) {
    return number == Math.rint(number) ? Long.toString((long) number) : Double.toString(number);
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
    Optional<TomlNode> node = requiredNode(key, Phrase.of(Kind.LIST_OF, rule.expected()));
    node.ifPresent(found -> checkNotEmpty(key));
    return node.isPresent() ? texts(key, List.of(), rule) : List.of();
  }

  void checkNotEmpty(String key) {
    node(key)
        .filter(
            node -> node instanceof TomlNode.Sequence(_, List<TomlNode> items) && items.isEmpty())
        .ifPresent(node -> error(key, Phrase.of(Kind.EXPECTED, Phrase.of(Kind.ONE_ITEM))));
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

  /**
   * Reads some of a few words, each once, in the order of the file. What else the list has is
   * reported and left out: the rest of it applies.
   */
  <W extends PreferenceWord> List<W> someOf(String key, List<W> fallback, W[] words) {
    return items(key)
        .map(items -> {
          List<W> found = new ArrayList<>();
          items.forEach((at, node) ->
              Stream.of(words)
                  .filter(word -> word.word().equals(node.plain()))
                  .findFirst()
                  .ifPresentOrElse(
                      word -> {
                        if (found.contains(word)) {
                          problems.warning(
                              node.position(),
                              at,
                              Phrase.of(Kind.WORD_TWICE, Phrase.quoted(word.word())));
                        } else {
                          found.add(word);
                        }
                      },
                      () ->
                          problems.warning(
                              node.position(),
                              at,
                              Phrase.of(
                                  Kind.EXPECTED_FOUND_IGNORED, expected(words), describe(node)))));
          return found;
        })
        .orElse(fallback);
  }

  private <W extends PreferenceWord> Optional<W> word(
      PreferencePath at, TomlNode node, W[] words, Map<String, W> synonyms) {
    return Stream.of(words)
        .filter(word -> word.word().equals(node.plain()))
        .findFirst()
        .or(() -> Optional.ofNullable(synonyms.get(node.plain())))
        .or(() -> mismatch(at, node, expected(words)));
  }

  private static Phrase expected(PreferenceWord[] words) {
    return oneOf(Stream.of(words).map(PreferenceWord::word).toList());
  }

  /** Returns {@code "a", "b" or "c"}. */
  static Phrase oneOf(List<String> words) {
    return Phrase.of(Kind.ONE_OF, words.stream().map(Phrase::quoted).toList());
  }

  /** Reads a table; an absent one is read as empty. */
  TableReader table(String key) {
    return node(key)
        .flatMap(node -> table(path.key(key), node))
        .orElseGet(() ->
            new TableReader(
                path.key(key), new TomlNode.Table(table.position(), Map.of()), problems));
  }

  Optional<TableReader> requiredTable(String key, Phrase expected) {
    return requiredNode(key, expected).flatMap(node -> table(path.key(key), node));
  }

  private Optional<TableReader> table(PreferencePath at, TomlNode node) {
    return node instanceof TomlNode.Table found
        ? Optional.of(new TableReader(at, found, problems))
        : mismatch(at, node, Phrase.of(Kind.TABLE));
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
            return mismatch(path.key(key), node, Phrase.of(Kind.ARRAY));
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

  boolean isText(String key) {
    return node(key).filter(node -> node.plain() instanceof String).isPresent();
  }

  boolean isNumber(String key) {
    return node(key).filter(node -> node.plain() instanceof Long).isPresent();
  }

  /** Reports an error at the value of a key, or at the table if it has no such key. */
  void error(String key, Phrase message) {
    problems.error(positionOf(key), path.key(key), message);
  }

  /** Reports a text that a rule accepts, but {@code message} finds wrong. */
  void warnText(String key, TextRule rule, Function<String, Optional<Phrase>> message) {
    if (node(key).orElse(null) instanceof TomlNode.Scalar(_, String text)
        && rule.accepts().test(text)) {
      message.apply(text).ifPresent(found -> warning(key, found));
    }
  }

  void warning(String key, Phrase message) {
    problems.warning(positionOf(key), path.key(key), message);
  }

  /** Reports a problem of the table as a whole. */
  void error(Phrase message) {
    problems.error(table.position(), path, message);
  }

  /** Reports the items of a list that {@code message} finds wrong; an empty one is right. */
  void warnItems(String key, Function<String, Optional<Phrase>> message) {
    checkItems(key, message, problems::warning);
  }

  /** As {@link #warnItems}; blank texts are left to the rule that reads the list. */
  void errorItems(String key, Function<String, Optional<Phrase>> message) {
    checkItems(
        key, text -> text.isBlank() ? Optional.empty() : message.apply(text), problems::error);
  }

  /** Reports a problem at a place. */
  private interface Report {
    void add(SourcePosition position, PreferencePath path, Phrase message);
  }

  private void checkItems(String key, Function<String, Optional<Phrase>> message, Report report) {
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

  private Optional<TomlNode> requiredNode(String key, Phrase expected) {
    Optional<TomlNode> node = node(key);
    if (node.isEmpty()) {
      problems.error(table.position(), path.key(key), Phrase.of(Kind.MISSING, expected));
    }
    return node;
  }

  /** Reports the error and returns nothing, whatever the type wanted. */
  private <T> Optional<T> mismatch(PreferencePath at, TomlNode node, Phrase expected) {
    problems.error(node.position(), at, Phrase.of(Kind.EXPECTED_FOUND, expected, describe(node)));
    return Optional.empty();
  }

  /** An address is not quoted, whatever the key that has it: it may be a secret. */
  private static Object describe(TomlNode node) {
    return switch (node) {
      case TomlNode.Table _ -> Phrase.of(Kind.TABLE);
      case TomlNode.Sequence _ -> Phrase.of(Kind.ARRAY);
      case TomlNode.Scalar(_, String text) when text.contains("://") ->
          Phrase.of(Kind.FOUND_ADDRESS);
      case TomlNode.Scalar(_, String text) -> Phrase.of(Kind.FOUND_TEXT, Phrase.quoted(text));
      case TomlNode.Scalar(_, Object value) -> value.toString();
    };
  }
}
