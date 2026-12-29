package orgami.engine.operations;

import java.util.Objects;

/**
 * Designates a line of an entry, as the user has seen it, for {@link ToggleCheckbox}.
 *
 * @param beforeFirstHeadline whether the line is before the first headline of the file, and in no
 *     entry
 * @param line how many lines it is below the headline of the entry, which is line 0; before the
 *     first headline, its place in the file, from 0
 * @param text the line without its ending, without a byte order mark. The operation refuses if the
 *     line is another one now, as when the entry was changed elsewhere.
 */
public record ItemPlace(boolean beforeFirstHeadline, int line, String text) {
  public ItemPlace {
    Objects.requireNonNull(text);
    if (line < 0) {
      throw new IllegalArgumentException("not a line: " + line);
    }
  }

  /** Designates a line of the entry of the situation. */
  public static ItemPlace inEntry(int line, String text) {
    return new ItemPlace(false, line, text);
  }

  /** Designates a line of the text before the first headline. */
  public static ItemPlace inFile(int line, String text) {
    return new ItemPlace(true, line, text);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ItemPlace[beforeFirstHeadline=" + beforeFirstHeadline + ", line=" + line + "]";
  }
}
