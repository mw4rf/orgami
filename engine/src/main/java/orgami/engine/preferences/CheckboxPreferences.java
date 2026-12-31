package orgami.engine.preferences;

/**
 * Section {@code checkboxes}: how the boxes of a list count.
 *
 * @param hierarchical as {@code org-checkbox-hierarchical-statistics}: whether a count has only the
 *     boxes directly below it, and not those of every level
 */
public record CheckboxPreferences(boolean hierarchical) {
  public static final CheckboxPreferences DEFAULTS = new CheckboxPreferences(true);
}
