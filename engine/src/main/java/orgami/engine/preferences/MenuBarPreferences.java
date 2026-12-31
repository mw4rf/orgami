package orgami.engine.preferences;

/**
 * Section {@code menu_bar}: the menu of the item in the menu bar.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record MenuBarPreferences() {
  public static final MenuBarPreferences DEFAULTS = new MenuBarPreferences();
}
