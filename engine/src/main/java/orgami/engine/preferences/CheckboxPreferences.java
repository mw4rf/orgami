package orgami.engine.preferences;

/**
 * Section {@code checkboxes}: how the boxes of a list count.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record CheckboxPreferences() {
  public static final CheckboxPreferences DEFAULTS = new CheckboxPreferences();
}
