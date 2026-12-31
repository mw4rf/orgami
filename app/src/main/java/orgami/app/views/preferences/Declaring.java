package orgami.app.views.preferences;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.theme.Tint;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;

/** What several classes of pages need to declare their fields and lists. */
final class Declaring {
  /** The value of a choice that stands for a missing key. */
  static final String ABSENT = "";

  /** What applies without a file. */
  static final Preferences NONE = Preferences.DEFAULTS;

  /** What comes before the name of a property that a list is grouped by. */
  private static final String PROPERTY = "property:";

  private Declaring() {}

  // --- The table of an item --------------------------------------------------

  static String text(Map<?, ?> item, String key) {
    return item.get(key) instanceof String text ? text : "";
  }

  static String joined(Map<?, ?> item, String key) {
    return item.get(key) instanceof List<?> list
        ? list.stream().map(Object::toString).collect(Collectors.joining(" "))
        : "";
  }

  static List<String> texts(Object value) {
    return value instanceof List<?> list ? list.stream().map(Object::toString).toList() : List.of();
  }

  static Map<String, Object> table(Object... keysAndValues) {
    Map<String, Object> table = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      table.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return table;
  }

  /** Returns a name that is not taken: the one given, or with a number after it. */
  static String free(String name, Set<String> taken) {
    String free = name;
    for (int i = 2; taken.contains(free); i++) {
      free = name + i;
    }
    return free;
  }

  // --- Fields ----------------------------------------------------------------

  static Field color(String id) {
    return Field.choice(
            id, "color", Stream.concat(Stream.of(ABSENT), Tint.hues().stream()).toList(), ABSENT)
        .orOther(Object::toString, text -> text);
  }

  static Field span(String id, boolean optional, Object fallback) {
    List<String> words = Field.words(AgendaPreferences.NamedSpan.values());
    return Field.choice(
            id,
            "span",
            optional ? Stream.concat(Stream.of(ABSENT), words.stream()).toList() : words,
            fallback)
        .orOther(Object::toString, Declaring::number);
  }

  /** How a list is divided: by one of the words, or by a property that the user names. */
  static Field groupBy(String id, ViewPreferences.NamedGroup fallback) {
    return Field.choice(id, "group", ViewPreferences.NamedGroup.values(), fallback)
        .orOther(
            value -> value.toString().replaceFirst("^" + PROPERTY, ""),
            key -> PROPERTY + key.strip());
  }

  private static Object number(String text) {
    try {
      return Long.valueOf(text.strip());
    } catch (NumberFormatException e) {
      return text;
    }
  }
}
