package orgami.engine.editing.structure;

import java.util.Objects;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;

/**
 * The text of an editor, with the rest of its file.
 *
 * <p>The rest is there to be read only: the level and the properties of the parents, the options of
 * the file. No command changes it. It may be left out, and then it is as if the file ended there.
 *
 * @param before the file up to the text
 * @param text the text as the editor has it now
 * @param after the file after the text
 * @param settings those that the file was read with. A keyword line that was edited since counts
 *     only when they are read again, as in Emacs.
 */
public record EditorText(
    String before,
    String text,
    String after,
    Extent extent,
    Settings settings,
    Preferences preferences) {
  public EditorText {
    Objects.requireNonNull(before);
    Objects.requireNonNull(text);
    Objects.requireNonNull(after);
    Objects.requireNonNull(extent);
    Objects.requireNonNull(settings);
    Objects.requireNonNull(preferences);
  }

  /** Returns the text of a whole file. */
  public static EditorText file(String text, Settings settings, Preferences preferences) {
    return new EditorText("", text, "", Extent.FILE, settings, preferences);
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "EditorText[extent=" + extent + ", length=" + text.length() + "]";
  }
}
