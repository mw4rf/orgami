package orgami.engine.toml;

/** Finds where a value ends in a TOML text without syntax error. */
public final class ValueText {
  private ValueText() {}

  /** Returns the index after the value that starts at {@code start}: a scalar or an array. */
  public static int end(String text, int start) {
    return switch (text.charAt(start)) {
      case '"', '\'' -> endOfString(text, start);
      case '[', '{' -> endOfBrackets(text, start);
      default -> {
        int end = start;
        while (end < text.length() && " \t\r\n,]}#".indexOf(text.charAt(end)) < 0) {
          end++;
        }
        yield end;
      }
    };
  }

  private static int endOfString(String text, int start) {
    char quote = text.charAt(start);
    String triple = String.valueOf(quote).repeat(3);
    String closing = text.startsWith(triple, start) ? triple : String.valueOf(quote);
    int end = start + closing.length();
    while (!text.startsWith(closing, end)) {
      end += quote == '"' && text.charAt(end) == '\\' ? 2 : 1;
    }
    end += closing.length();
    // Up to two more quotes belong to the content of a string closed by three.
    while (closing.length() == 3 && end < text.length() && text.charAt(end) == quote) {
      end++;
    }
    return end;
  }

  private static int endOfBrackets(String text, int start) {
    int end = start + 1;
    while (true) {
      switch (text.charAt(end)) {
        case ']', '}' -> {
          return end + 1;
        }
        case '"', '\'' -> end = endOfString(text, end);
        case '[', '{' -> end = endOfBrackets(text, end);
        case '#' -> end = text.indexOf('\n', end);
        default -> end++;
      }
    }
  }
}
