package orgami.engine.preferences;

/**
 * Section {@code ui.fonts}: the faces and the spacing of the text.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record FontPreferences() {
  public static final FontPreferences DEFAULTS = new FontPreferences();
}
