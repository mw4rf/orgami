package orgami.engine.operations;

import java.util.Map;
import java.util.Optional;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.OrgCharacters;

/** Which names a line of a property drawer can have. */
final class PropertyRules {
  /** {@code org-special-properties}: Org never reads these from a drawer. */
  private static final Map<String, Refusal> SPECIAL =
      Map.ofEntries(
          Map.entry("TODO", Refusal.PROPERTY_IS_STATE),
          Map.entry("PRIORITY", Refusal.PROPERTY_IS_PRIORITY),
          Map.entry("TAGS", Refusal.PROPERTY_IS_TAGS),
          Map.entry("ITEM", Refusal.PROPERTY_IS_TITLE),
          Map.entry("SCHEDULED", Refusal.PROPERTY_IS_SCHEDULED),
          Map.entry("DEADLINE", Refusal.PROPERTY_IS_DEADLINE),
          Map.entry("ALLTAGS", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("BLOCKED", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("CLOCKSUM", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("CLOCKSUM_T", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("CLOSED", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("FILE", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("TIMESTAMP", Refusal.PROPERTY_IS_COMPUTED),
          Map.entry("TIMESTAMP_IA", Refusal.PROPERTY_IS_COMPUTED));

  /** The property that every entry has, its own or not. */
  static final String CATEGORY = "CATEGORY";

  /** The line of this name closes the drawer. */
  private static final String END = "END";

  private PropertyRules() {}

  /** Returns why a key cannot be written or removed, if so. */
  static Optional<Refusal> refusal(String key) {
    String name = Settings.propertyKey(name(key));
    return key.isEmpty() || key.equalsIgnoreCase(END) || hasWhitespace(key)
        ? Optional.of(Refusal.INVALID_PROPERTY_NAME)
        : Optional.ofNullable(SPECIAL.get(name));
  }

  /** Returns whether the key is that of a line that adds to a value. */
  static boolean extendsValue(String key) {
    return key.length() > 1 && key.endsWith("+");
  }

  /** Returns the key without the {@code +} of a line that adds to a value. */
  static String name(String key) {
    return extendsValue(key) ? key.substring(0, key.length() - 1) : key;
  }

  static boolean hasWhitespace(String text) {
    return text.chars().anyMatch(c -> OrgCharacters.isWhitespace((char) c));
  }

  static boolean hasLineBreak(String text) {
    return text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
  }
}
