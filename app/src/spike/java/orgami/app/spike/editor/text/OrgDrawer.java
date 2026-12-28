package orgami.app.spike.editor.text;

import java.util.OptionalInt;
import java.util.function.IntFunction;
import java.util.regex.Pattern;

/** Finds the drawers to fold. */
public final class OrgDrawer {
  private static final Pattern START = Pattern.compile("[ \t]*:[\\w-]+:[ \t]*");

  private OrgDrawer() {}

  /** The line {@code :END:} of the drawer that starts at a line, if one starts there. */
  public static OptionalInt last(IntFunction<String> lines, int lineCount, int line) {
    if (!START.matcher(lines.apply(line)).matches() || isEnd(lines.apply(line))) {
      return OptionalInt.empty();
    }
    for (int next = line + 1; next < lineCount; next++) {
      String text = lines.apply(next);
      if (isEnd(text)) {
        return OptionalInt.of(next);
      }
      if (text.startsWith("*")) {
        return OptionalInt.empty();
      }
    }
    return OptionalInt.empty();
  }

  private static boolean isEnd(String line) {
    return line.strip().equalsIgnoreCase(":END:");
  }
}
