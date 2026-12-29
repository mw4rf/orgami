package orgami.app.note;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The line endings after a command on a text that has both kinds. The breaks stay where they are,
 * which the write gate asks for: the lines that the command has rewritten or moved end, in their
 * order, as those there did before. A line more ends as the one above it, and with {@code \n} below
 * a last line that had no break, as the one that a save adds.
 */
final class MixedEndings {
  /** What a command may change in a line that is still the same one. */
  private static final Pattern LAYOUT =
      Pattern.compile("^\\s*(?:[-+*]+|\\d+[.)])(?=\\s)|\\[[ Xx-]]|\\s+");

  private MixedEndings() {}

  static boolean isMixed(String text) {
    int first = text.indexOf('\n');
    boolean returnBeforeFirst = endsWithReturn(text, first);
    for (int at = first; at >= 0; at = text.indexOf('\n', at + 1)) {
      if (endsWithReturn(text, at) != returnBeforeFirst) {
        return true;
      }
    }
    return false;
  }

  private static boolean endsWithReturn(String text, int lineFeed) {
    return lineFeed > 0 && text.charAt(lineFeed - 1) == '\r';
  }

  /** Returns the text after the command with the endings that its lines are to have. */
  static String restore(String before, String after) {
    List<String> old = lines(before);
    List<String> now = lines(after);
    int limit = Math.min(old.size(), now.size());
    int head = 0;
    while (head < limit && isSame(old.get(head), now.get(head))) {
      head++;
    }
    int tail = 0;
    while (tail < limit - head
        && isSame(old.get(old.size() - 1 - tail), now.get(now.size() - 1 - tail))) {
      tail++;
    }
    StringBuilder result = new StringBuilder(after.length());
    String ending = ending(old.getFirst());
    for (int i = 0; i < now.size(); i++) {
      String line = now.get(i);
      int same = i < now.size() - tail ? i : i - now.size() + old.size();
      if (same < old.size() - tail || i >= now.size() - tail) {
        String there = ending(old.get(same));
        ending = there.isEmpty() ? "\n" : there;
      }
      result.append(line, 0, line.length() - ending(line).length());
      result.append(ending(line).isEmpty() ? "" : ending);
    }
    return result.toString();
  }

  private static boolean isSame(String one, String other) {
    return one.equals(other)
        || LAYOUT.matcher(one).replaceAll("").equals(LAYOUT.matcher(other).replaceAll(""));
  }

  private static List<String> lines(String text) {
    List<String> lines = new ArrayList<>();
    int start = 0;
    for (int at = text.indexOf('\n'); at >= 0; at = text.indexOf('\n', start)) {
      lines.add(text.substring(start, at + 1));
      start = at + 1;
    }
    lines.add(text.substring(start));
    return lines;
  }

  private static String ending(String line) {
    return line.endsWith("\r\n") ? "\r\n" : line.endsWith("\n") ? "\n" : "";
  }
}
