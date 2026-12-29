package orgami.engine.editing.lists;

import java.util.Objects;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;

/**
 * What a command works on.
 *
 * @param text the text of the editor: a whole file, or that of an entry or a section
 * @param caret its place in the text, in UTF-16 units
 * @param settings those in force in the file that the text comes from
 * @param preferences the ones that these settings come from; they say how to write
 */
public record ListInput(String text, int caret, Settings settings, Preferences preferences) {
  /**
   * @throws IndexOutOfBoundsException if the caret is not in the text
   */
  public ListInput {
    Objects.requireNonNull(settings);
    Objects.requireNonNull(preferences);
    Objects.checkIndex(caret, text.length() + 1);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ListInput[length=" + text.length() + ", caret=" + caret + "]";
  }
}
