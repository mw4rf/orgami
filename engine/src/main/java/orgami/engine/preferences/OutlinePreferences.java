package orgami.engine.preferences;

/**
 * Section {@code ui.outline}: the page that shows a file as an outline.
 *
 * @param showText whether the first lines of the text of each entry are shown at first
 * @param bodyLines how many lines of it there are at most
 */
public record OutlinePreferences(boolean showText, int bodyLines) {
  public static final OutlinePreferences DEFAULTS = new OutlinePreferences(false, 3);
}
