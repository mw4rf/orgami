package orgami.app.note;

import java.util.Optional;
import java.util.OptionalInt;

/**
 * Where some lines were added to a text, such as the drawer of a new identifier, when nothing else
 * in it has changed. Tells where a place of the text is after that.
 *
 * @param first the offset in the old text where they were added
 * @param last another one if they may as well have been added there: the same text comes out
 */
record InsertedLines(int first, int last, String lines) {
  /**
   * Returns nothing if anything else has changed, or if nothing was added. The line break that a
   * write gives to a last line without one is no change: it is after every place of the old text.
   */
  static Optional<InsertedLines> between(String before, String after) {
    Optional<InsertedLines> added = added(before, after);
    if (added.isPresent() || before.isEmpty() || before.endsWith("\n") || !after.endsWith("\n")) {
      return added;
    }
    return added(before + (after.endsWith("\r\n") ? "\r\n" : "\n"), after);
  }

  private static Optional<InsertedLines> added(String before, String after) {
    int length = after.length() - before.length();
    if (length <= 0) {
      return Optional.empty();
    }
    int same = 0;
    while (same < before.length() && before.charAt(same) == after.charAt(same)) {
      same++;
    }
    int last = isAt(before, after, same) ? same : -1;
    if (last < before.length() || !startsWithBreak(after, last)) {
      // Not below a last line without a line break: from the start of a line then.
      int at = startOfLine(before, same);
      last = isAt(before, after, at) ? at : -1;
    }
    if (last < 0 || last < before.length() && after.charAt(last + length - 1) != '\n') {
      return Optional.empty();
    }
    int first = last;
    while (first > 0) {
      int above = startOfLine(before, first - 1);
      if (!isAt(before, after, above) || after.charAt(above + length - 1) != '\n') {
        break;
      }
      first = above;
    }
    return Optional.of(new InsertedLines(first, last, after.substring(last, last + length)));
  }

  private static boolean startsWithBreak(String after, int at) {
    return at >= 0 && at < after.length() && after.charAt(at) == '\n';
  }

  private static boolean isAt(String before, String after, int at) {
    int rest = before.length() - at;
    return after.startsWith(before.substring(0, at))
        && after.regionMatches(after.length() - rest, before, at, rest);
  }

  private static int startOfLine(String text, int offset) {
    return text.lastIndexOf('\n', offset - 1) + 1;
  }

  /**
   * Returns where a place of the old text is now. The start of the line that the new ones stand
   * before is still the start of that line. Nothing if it is not certain.
   */
  OptionalInt now(int offset) {
    if (offset < first || offset == last && lines.startsWith("\n")) {
      return OptionalInt.of(offset);
    }
    return offset >= last ? OptionalInt.of(offset + lines.length()) : OptionalInt.empty();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "InsertedLines[" + first + ", " + last + ", length=" + lines.length() + "]";
  }
}
