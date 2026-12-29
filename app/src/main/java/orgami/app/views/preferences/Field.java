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
 * @param hint whether there is a sentence on it, at the key of its text with {@code .hint}
 * @param required whether the key must be there
 */
record Field(String id, Kind kind, Object fallback, boolean hint, boolean required) {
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

  /** A list of some of a few words. */
  record Checks(String set, List<String> words) implements Kind {}

  /**
   * One of a few values.
   *
   * @param set the name of their texts, which are at {@code preferences.choice.}, this name, a dot
   *     and the value
   * @param values as the file writes them; an empty text is a missing key
   * @param other what is offered beyond them
   * @param exclusive a key of the same table that only one of the values allows
   */
  record Choice(String set, List<?> values, Optional<Other> other, Optional<Exclusive> exclusive)
      implements Kind {}

  /**
   * A value that the user writes.
   *
   * @param text what the user sees of a value
   * @param value the value for what the user has written
   */
  record Other(Function<Object, String> text, Function<String, Object> value) {}

  record Exclusive(String key, String value) {}

  static Field of(String id, Kind kind, Object fallback) {
    return new Field(id, kind, fallback, false, false);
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
    return new Field(id, kind, fallback, true, required);
  }

  Field asRequired() {
    return new Field(id, kind, fallback, hint, true);
  }

  /** Offers other values than those of a choice. */
  Field orOther(Function<Object, String> text, Function<String, Object> value) {
    Choice choice = (Choice) kind;
    return new Field(
        id,
        new Choice(
            choice.set(), choice.values(), Optional.of(new Other(text, value)), choice.exclusive()),
        fallback,
        hint,
        required);
  }

  /** Says that a key of the same table goes when the choice is not this value. */
  Field allowing(String key, String value) {
    Choice choice = (Choice) kind;
    return new Field(
        id,
        new Choice(
            choice.set(), choice.values(), choice.other(), Optional.of(new Exclusive(key, value))),
        fallback,
        hint,
        required);
  }

  /** Returns the name of the key alone. */
  String key() {
    return id.substring(id.lastIndexOf('.') + 1);
  }

  String messageKey() {
    return "preferences.field." + id;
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
