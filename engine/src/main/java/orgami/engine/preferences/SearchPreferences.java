package orgami.engine.preferences;

/**
 * Section {@code search}: the search of entries and notes.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record SearchPreferences() {
  public static final SearchPreferences DEFAULTS = new SearchPreferences();
}
