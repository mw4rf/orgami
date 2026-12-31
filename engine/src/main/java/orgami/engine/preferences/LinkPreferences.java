package orgami.engine.preferences;

/**
 * Section {@code links}: the links that are written, and those that lead to a note.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record LinkPreferences() {
  public static final LinkPreferences DEFAULTS = new LinkPreferences();
}
