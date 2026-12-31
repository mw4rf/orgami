package orgami.app.editor;

import java.util.List;
import java.util.Objects;

/**
 * How old each line of a text is, in words, to be shown beside it. Immutable.
 *
 * @param lines the age of each line, from the first one of the text; the lines after the last one
 *     are as old as it is
 * @param typed the age of a line that is not as it was when these were found
 */
public record LineAges(List<Age> lines, Age typed) {
  /**
   * An age. Two lines are of the same age if all of it is the same.
   *
   * @param id what made the line as it is, never shown
   * @param text a few words, for the margin
   * @param whole all that is known, for a tooltip and a screen reader
   */
  public record Age(String id, String text, String whole) {
    public Age {
      Objects.requireNonNull(id);
      Objects.requireNonNull(text);
      Objects.requireNonNull(whole);
    }
  }

  public LineAges {
    lines = List.copyOf(lines);
    Objects.requireNonNull(typed);
  }
}
