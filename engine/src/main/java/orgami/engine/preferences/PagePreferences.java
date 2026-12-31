package orgami.engine.preferences;

/**
 * Section {@code ui.page}: a note shown as a page, in the journal and the wiki.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record PagePreferences() {
  public static final PagePreferences DEFAULTS = new PagePreferences();
}
