package orgami.engine.preferences;

/**
 * Section {@code edit}: the changes of entries: undoing them, and what is asked before one.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record EditPreferences() {
  public static final EditPreferences DEFAULTS = new EditPreferences();
}
