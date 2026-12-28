package orgami.engine.preferences;

import java.util.List;

/**
 * An entry of {@code property}: the declared type of an Org property.
 *
 * @param key the property name
 * @param label the name shown; the key when the file gives none
 * @param values the allowed values; not empty for {@link Type#ENUM}, empty for any other type
 * @param inherit whether an entry has the value of its nearest ancestor
 * @param readOnly whether the interface refuses to edit it
 */
public record TypedProperty(
    String key, String label, Type type, List<String> values, boolean inherit, boolean readOnly) {
  public TypedProperty {
    values = List.copyOf(values);
  }

  /** What the text of the property stands for. */
  public enum Type implements PreferenceWord {
    TEXT("text"),
    INTEGER("integer"),
    DECIMAL("decimal"),
    DURATION("duration"),
    ENUM("enum"),
    DATE("date"),
    URL("url"),
    UUID("uuid");

    private final String word;

    Type(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }

    /** Tells whether values of this type can be added up. */
    public boolean isSummable() {
      return this == INTEGER || this == DECIMAL || this == DURATION;
    }
  }
}
