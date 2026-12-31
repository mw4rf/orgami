package orgami.engine.preferences;

/**
 * Section {@code command_palette}: the field that finds actions, views, files and entries.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record CommandPalettePreferences() {
  public static final CommandPalettePreferences DEFAULTS = new CommandPalettePreferences();
}
