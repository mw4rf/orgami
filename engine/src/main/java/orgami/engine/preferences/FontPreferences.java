package orgami.engine.preferences;

/**
 * Section {@code ui.fonts}: the faces and the spacing of the text. Whether the system has a face is
 * not checked here.
 *
 * @param text the face of the window: empty for that of the layout, {@link #SYSTEM}, {@link #SERIF}
 *     or the name of a family. Its key is {@code interface}
 * @param monospace the family of code and of tables; empty for the built-in one
 * @param editor the family of the note editor; empty for the built-in one
 * @param editorScale the size of the text of the note editor, relative to that of the window
 * @param editorLineSpacing the space between the lines of the note editor, in the size of its text
 * @param pageLineSpacing the same for the text of a page
 */
public record FontPreferences(
    String text,
    String monospace,
    String editor,
    double editorScale,
    double editorLineSpacing,
    double pageLineSpacing) {
  /** The face of the system. */
  public static final String SYSTEM = "system";

  /** The best face with serifs that the system has. */
  public static final String SERIF = "serif";

  public static final FontPreferences DEFAULTS = new FontPreferences("", "", "", 1, 0, 0.25);
}
