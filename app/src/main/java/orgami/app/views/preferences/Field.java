package orgami.app.views.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.PreferenceWord;

/**
 * What the window knows of one key of the preferences: how it is edited and what applies without
 * it. What values are valid is known to the reader of the file only.
 *
 * @param id the key with its table, such as {@code log.done}; for a key of an item, with the name
 *     of the kind of item, such as {@code area.name}. The key of its text is {@code
 *     preferences.field.} and this name.
 * @param fallback the value without the key, as the file would write it; an empty text, list or map
 *     where there is none
 * @param name the end of the key of its text, if it has another one on this system
 * @param hint the end of the key of its explanation, which begins as that of its text; it is shown
 *     if the bundles have it
 * @param required whether the key must be there
 * @param available whether this system can do what it says; if not, it can only be taken out
 * @param org the Org variables that it stands for (plan/CONFIG.md section 12)
 * @param nextStart whether a change applies at the next start only
 * @param fit makes the field for the system that runs
 */
record Field(
    String id,
    Optional<String> name,
    Kind kind,
    Object fallback,
    String hint,
    boolean required,
    boolean available,
    List<String> org,
    boolean nextStart,
    BiFunction<Field, Host, Field> fit) {
  /** The longest value that has its place in a tooltip. */
  private static final int SHORT = 40;

  /** How a value is edited. */
  sealed interface Kind {}

  record Flag() implements Kind {}

  record Whole() implements Kind {}

  record Decimal() implements Kind {}

  record Text() implements Kind {}

  /** The address of a calendar, which is a secret: see {@link SecretAddress}. */
  record Address() implements Kind {}

  /** A text of several lines. */
  record Body() implements Kind {}

  /** A list of texts without space. */
  record Words() implements Kind {}

  /**
   * A list of texts, one on each line.
   *
   * @param folders whether they are folders, which can be chosen
   */
  record Lines(boolean folders) implements Kind {}

  /** A table of texts whose keys the user chooses. */
  record Pairs() implements Kind {}

  /** Where a capture template puts the entry. */
  record Target() implements Kind {}

  /** A day of the week in a month, by its rank. */
  record Weekday() implements Kind {}

  /**
   * One of several keys of a table that has only one of them.
   *
   * @param kind how its value is edited
   * @param others the keys that go when this one is set
   */
  record Alternative(Kind kind, List<String> others) implements Kind {}

  /** A list of some of a few words. */
  record Checks(String set, List<String> words) implements Kind {}

  /**
   * The same, in an order that counts.
   *
   * @param named gives words that the user has named, which are their own text. They are always in
   *     the list, after the others if the file does not name them: only their place is chosen
   */
  record Order(String set, List<String> words, Function<Context, List<String>> named)
      implements Kind {
    Order(String set, List<String> words) {
      this(set, words, _ -> List.of());
    }
  }

  /**
   * One of a few values.
   *
   * @param set the name of their texts, which are at {@code preferences.choice.}, this name, a dot
   *     and the value
   * @param values as the file writes them; an empty text is a missing key
   * @param named gives values after these that the user has named, which are their own text
   * @param other what is offered beyond them
   * @param exclusive a key of the same table that only one of the values allows
   */
  record Choice(
      String set,
      List<?> values,
      Function<Context, List<String>> named,
      Optional<Other> other,
      Optional<Exclusive> exclusive)
      implements Kind {
    Choice(String set, List<?> values, Optional<Other> other, Optional<Exclusive> exclusive) {
      this(set, values, _ -> List.of(), other, exclusive);
    }
  }

  /**
   * A value that the user writes.
   *
   * @param text what the user sees of a value
   * @param value the value for what the user has written
   */
  record Other(Function<Object, String> text, Function<String, Object> value) {}

  record Exclusive(String key, String value) {}

  static Field of(String id, Kind kind, Object fallback) {
    return new Field(
        id,
        Optional.empty(),
        kind,
        fallback,
        "hint",
        false,
        true,
        List.of(),
        false,
        (field, _) -> field);
  }

  static Field flag(String id, boolean fallback) {
    return of(id, new Flag(), fallback);
  }

  static Field whole(String id, long fallback) {
    return of(id, new Whole(), fallback);
  }

  static Field text(String id, String fallback) {
    return of(id, new Text(), fallback);
  }

  static Field address(String id) {
    return of(id, new Address(), "");
  }

  static Field words(String id, List<String> fallback) {
    return of(id, new Words(), fallback);
  }

  static Field lines(String id, List<String> fallback) {
    return of(id, new Lines(false), fallback);
  }

  static Field choice(String id, String set, PreferenceWord[] words, PreferenceWord fallback) {
    return choice(id, set, words(words), fallback.word());
  }

  static Field choice(String id, String set, List<?> values, Object fallback) {
    return of(id, new Choice(set, values, Optional.empty(), Optional.empty()), fallback);
  }

  static List<String> words(PreferenceWord[] words) {
    return List.of(words).stream().map(PreferenceWord::word).toList();
  }

  /** Has another explanation than the usual one, at another end of the key of its text. */
  Field withHint(String end) {
    return new Field(id, name, kind, fallback, end, required, available, org, nextStart, fit);
  }

  Field withName(String other) {
    return new Field(
        id, Optional.of(other), kind, fallback, hint, required, available, org, nextStart, fit);
  }

  Field asUnavailable() {
    return new Field(id, name, kind, fallback, hint, required, false, org, nextStart, fit);
  }

  Field asRequired() {
    return new Field(id, name, kind, fallback, hint, true, available, org, nextStart, fit);
  }

  /** Names the Org variables that the key stands for. */
  Field withOrg(String... variables) {
    return new Field(
        id, name, kind, fallback, hint, required, available, List.of(variables), nextStart, fit);
  }

  /** Says that a change applies at the next start only. */
  Field atNextStart() {
    return new Field(id, name, kind, fallback, hint, required, available, org, true, fit);
  }

  /** Is another field on some systems. */
  Field fitting(BiFunction<Field, Host, Field> other) {
    return new Field(id, name, kind, fallback, hint, required, available, org, nextStart, other);
  }

  /** Returns the field for a system. */
  Field on(Host host) {
    return fit.apply(this, host);
  }

  private Field of(Choice other) {
    return new Field(id, name, other, fallback, hint, required, available, org, nextStart, fit);
  }

  /** Offers other values than those of a choice. */
  Field orOther(Function<Object, String> text, Function<String, Object> value) {
    Choice choice = (Choice) kind;
    return of(
        new Choice(
            choice.set(),
            choice.values(),
            choice.named(),
            Optional.of(new Other(text, value)),
            choice.exclusive()));
  }

  /** Offers what the user has named, too. */
  Field orNamed(Function<Context, List<String>> names) {
    Choice choice = (Choice) kind;
    return of(new Choice(choice.set(), choice.values(), names, choice.other(), choice.exclusive()));
  }

  /** Says that a key of the same table goes when the choice is not this value. */
  Field allowing(String key, String value) {
    Choice choice = (Choice) kind;
    return of(
        new Choice(
            choice.set(),
            choice.values(),
            choice.named(),
            choice.other(),
            Optional.of(new Exclusive(key, value))));
  }

  /** Returns the name of the key alone. */
  String key() {
    return id.substring(id.lastIndexOf('.') + 1);
  }

  String messageKey() {
    return "preferences.field." + id;
  }

  /** Returns the key of its text. */
  String nameKey() {
    return messageKey() + name.map(end -> "." + end).orElse("");
  }

  /** Returns the key of its explanation, which the bundles may not have. */
  String hintKey() {
    return messageKey() + "." + hint;
  }

  /** Returns the key of the words by which it is found too, which the bundles may not have. */
  String wordsKey() {
    return messageKey() + ".words";
  }

  /** Returns the names of the values that it offers, but for those that the user has named. */
  Stream<String> choiceNames(Messages messages) {
    return choiceNames(kind, messages);
  }

  private static Stream<String> choiceNames(Kind kind, Messages messages) {
    return switch (kind) {
      case Choice choice ->
          Stream.concat(
              choice.values().stream().map(value -> choiceName(choice, value, messages)),
              choice.other().map(_ -> messages.text(choiceKey(choice.set(), "other"))).stream());
      case Checks(String set, List<String> words) ->
          words.stream().map(word -> messages.text(choiceKey(set, word)));
      case Order(String set, List<String> words, _) ->
          words.stream().map(word -> messages.text(choiceKey(set, word)));
      case Alternative one -> choiceNames(one.kind(), messages);
      case Target _ -> TargetEditor.names(messages);
      default -> Stream.of();
    };
  }

  private static String choiceName(Choice choice, Object value, Messages messages) {
    return messages
        .find(choiceKey(choice.set(), value))
        .orElseGet(() -> choice.other().map(o -> o.text().apply(value)).orElse(value.toString()));
  }

  private static String choiceKey(String set, Object value) {
    return "preferences.choice." + set + "." + (value.equals("") ? "absent" : value);
  }

  /**
   * Returns what the control shows without the key, if there is something to say in a few words.
   */
  Optional<String> fallbackName(Messages messages) {
    String name =
        switch (kind instanceof Alternative one ? one.kind() : kind) {
          case Flag _ ->
              messages.text(
                  fallback.equals(true) ? "preferences.default.on" : "preferences.default.off");
          case Choice choice -> choiceName(choice, fallback, messages);
          case Checks(String set, _) -> names(set, messages);
          case Order(String set, _, _) -> names(set, messages);
          case Decimal _ -> messages.decimal(fallback.toString().replaceFirst("\\.0$", ""));
          case Whole _, Text _ -> fallback.toString();
          case Words _, Lines _ ->
              ((List<?>) fallback).stream().map(Object::toString).collect(Collectors.joining(" "));
          case Address _, Body _, Pairs _, Target _, Weekday _, Alternative _ -> "";
        };
    return Optional.of(name).filter(text -> !text.isBlank() && text.length() <= SHORT);
  }

  private String names(String set, Messages messages) {
    return ((List<?>) fallback)
        .stream()
            .map(word -> messages.text(choiceKey(set, word)))
            .collect(Collectors.joining(", "));
  }

  /** Whether a value stands for a missing key. */
  boolean isAbsent(Object value) {
    return !required && value.equals(fallback) && isEmpty(value);
  }

  private static boolean isEmpty(Object value) {
    return value.equals("")
        || value instanceof List<?> list && list.isEmpty()
        || value instanceof Map<?, ?> map && map.isEmpty();
  }
}
