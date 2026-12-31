package orgami.app.views.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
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
 * @param hint the end of the key of a sentence on it, which begins as that of its text
 * @param required whether the key must be there
 * @param available whether this system can do what it says; if not, it can only be taken out
 */
record Field(
    String id,
    Optional<String> name,
    Kind kind,
    Object fallback,
    Optional<String> hint,
    boolean required,
    boolean available) {
  /** How a value is edited. */
  sealed interface Kind {}

  record Flag() implements Kind {}

  record Whole() implements Kind {}

  record Decimal() implements Kind {}

  record Text() implements Kind {}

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

  /** The same, in an order that counts. */
  record Order(String set, List<String> words) implements Kind {}

  /**
   * One of a few values.
   *
   * @param set the name of their texts, which are at {@code preferences.choice.}, this name, a dot
   *     and the value
   * @param values as the file writes them; an empty text is a missing key
   * @param named values after these that the user has named, which are their own text
   * @param other what is offered beyond them
   * @param exclusive a key of the same table that only one of the values allows
   */
  record Choice(
      String set,
      List<?> values,
      List<String> named,
      Optional<Other> other,
      Optional<Exclusive> exclusive)
      implements Kind {
    Choice(String set, List<?> values, Optional<Other> other, Optional<Exclusive> exclusive) {
      this(set, values, List.of(), other, exclusive);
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
    return new Field(id, Optional.empty(), kind, fallback, Optional.empty(), false, true);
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

  Field withHint() {
    return withHint("hint");
  }

  /** Has one of several sentences. */
  Field withHint(String end) {
    return new Field(id, name, kind, fallback, Optional.of(end), required, available);
  }

  Field withName(String other) {
    return new Field(id, Optional.of(other), kind, fallback, hint, required, available);
  }

  Field asUnavailable() {
    return new Field(id, name, kind, fallback, hint, required, false);
  }

  Field asRequired() {
    return new Field(id, name, kind, fallback, hint, true, available);
  }

  /** Offers other values than those of a choice. */
  Field orOther(Function<Object, String> text, Function<String, Object> value) {
    Choice choice = (Choice) kind;
    return new Field(
        id,
        name,
        new Choice(
            choice.set(),
            choice.values(),
            choice.named(),
            Optional.of(new Other(text, value)),
            choice.exclusive()),
        fallback,
        hint,
        required,
        available);
  }

  /** Offers what the user has named, too. */
  Field orNamed(List<String> names) {
    Choice choice = (Choice) kind;
    return new Field(
        id,
        name,
        new Choice(choice.set(), choice.values(), names, choice.other(), choice.exclusive()),
        fallback,
        hint,
        required,
        available);
  }

  /** Says that a key of the same table goes when the choice is not this value. */
  Field allowing(String key, String value) {
    Choice choice = (Choice) kind;
    return new Field(
        id,
        name,
        new Choice(
            choice.set(),
            choice.values(),
            choice.named(),
            choice.other(),
            Optional.of(new Exclusive(key, value))),
        fallback,
        hint,
        required,
        available);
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
