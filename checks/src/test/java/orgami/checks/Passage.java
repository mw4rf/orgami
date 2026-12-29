package orgami.checks;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A piece of a production file: what the generality guard reads at once.
 *
 * @param line line number of its first character, from 1; 0 for the path of the file
 * @param text the text without its marks, with the escapes of a literal or of a value replaced
 */
record Passage(Kind kind, int line, String text) {
  enum Kind {
    /** Path of the file, below its source directory. */
    PATH,
    /** What is neither a literal nor a comment: Java code, a style sheet, the key of a message. */
    CODE,
    /** A string literal, or the value of a message. */
    VALUE,
    COMMENT
  }

  /** Splits a file into passages, by the syntax that its extension tells. */
  static List<Passage> of(String path, String content) {
    String name = path.toLowerCase(Locale.ROOT);
    List<Passage> passages = new ArrayList<>();
    passages.add(new Passage(Kind.PATH, 0, path));
    if (name.endsWith(".java")) {
      new Splitter(content, true, passages).split();
    } else if (name.endsWith(".css")) {
      new Splitter(content, false, passages).split();
    } else if (name.endsWith(".properties")) {
      messages(content, passages);
    } else {
      // The syntax is not known: every line is a value, which is the strictest reading.
      lines(Kind.VALUE, 1, content, passages);
    }
    return List.copyOf(passages);
  }

  private static void lines(Kind kind, int first, String text, List<Passage> passages) {
    int line = first;
    for (String part : text.split("\n", -1)) {
      if (!part.isBlank()) {
        passages.add(new Passage(kind, line, part));
      }
      line++;
    }
  }

  /** Reads the format of {@link java.util.Properties}, which gives no line numbers itself. */
  private static void messages(String content, List<Passage> passages) {
    String[] lines = content.split("\r?\n", -1);
    for (int i = 0; i < lines.length; i++) {
      int first = i + 1;
      String line = lines[i].stripLeading();
      if (line.startsWith("#") || line.startsWith("!")) {
        passages.add(new Passage(Kind.COMMENT, first, line.substring(1)));
        continue;
      }
      while (isContinued(line) && i + 1 < lines.length) {
        i++;
        line = line.substring(0, line.length() - 1) + lines[i].stripLeading();
      }
      if (line.isEmpty()) {
        continue;
      }
      int keyEnd = 0;
      while (keyEnd < line.length() && "=: \t".indexOf(line.charAt(keyEnd)) < 0) {
        keyEnd += line.charAt(keyEnd) == '\\' ? 2 : 1;
      }
      keyEnd = Math.min(keyEnd, line.length());
      passages.add(new Passage(Kind.CODE, first, unescape(line.substring(0, keyEnd))));
      String value = line.substring(keyEnd).replaceFirst("^[ \\t]*[=:]?[ \\t]*", "");
      passages.add(new Passage(Kind.VALUE, first, unescape(value)));
    }
  }

  private static boolean isContinued(String line) {
    int end = line.length();
    while (end > 0 && line.charAt(end - 1) == '\\') {
      end--;
    }
    return (line.length() - end) % 2 == 1;
  }

  /** Replaces the escapes of a literal. An escape that is not known gives its character. */
  private static String unescape(String text) {
    StringBuilder out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c != '\\' || i + 1 == text.length()) {
        out.append(c);
        continue;
      }
      char escaped = text.charAt(++i);
      if (escaped == 'u') {
        int digits = i;
        while (digits < text.length() && text.charAt(digits) == 'u') {
          digits++;
        }
        if (digits + 4 <= text.length()
            && text.substring(digits, digits + 4).matches("[0-9a-fA-F]{4}")) {
          out.append((char) Integer.parseInt(text.substring(digits, digits + 4), 16));
          i = digits + 3;
        }
      } else {
        out.append(
            switch (escaped) {
              case 'n', 'r', 't', 'f', 'b', 's', '\n' -> ' ';
              default -> escaped;
            });
      }
    }
    return out.toString();
  }

  /** Splits Java, or a style sheet, which has the same comments and string literals. */
  private static final class Splitter {
    private static final String TEXT_BLOCK = "\"\"\"";

    private final String text;
    private final boolean java;
    private final List<Passage> passages;
    private int line = 1;
    private int counted;

    Splitter(String text, boolean java, List<Passage> passages) {
      this.text = text;
      this.java = java;
      this.passages = passages;
    }

    void split() {
      int at = 0;
      int codeStart = 0;
      while (at < text.length()) {
        char c = text.charAt(at);
        int start = at;
        int contents;
        int contentsEnd;
        Kind kind;
        if (java && text.startsWith("//", at)) {
          contents = at + 2;
          contentsEnd = indexOrEnd("\n", at);
          at = contentsEnd;
          kind = Kind.COMMENT;
        } else if (text.startsWith("/*", at)) {
          contents = at + 2;
          contentsEnd = indexOrEnd("*/", contents);
          at = Math.min(text.length(), contentsEnd + 2);
          kind = Kind.COMMENT;
        } else if (java && text.startsWith(TEXT_BLOCK, at)) {
          contents = at + TEXT_BLOCK.length();
          contentsEnd = closing(TEXT_BLOCK, contents);
          at = Math.min(text.length(), contentsEnd + TEXT_BLOCK.length());
          kind = Kind.VALUE;
        } else if (c == '"' || c == '\'') {
          contents = at + 1;
          contentsEnd = closing(String.valueOf(c), contents);
          at = Math.min(text.length(), contentsEnd + 1);
          kind = Kind.VALUE;
        } else {
          at++;
          continue;
        }
        lines(Kind.CODE, lineOf(codeStart), text.substring(codeStart, start), passages);
        String passage = text.substring(contents, contentsEnd);
        lines(
            kind,
            lineOf(contents),
            kind == Kind.VALUE ? unescapeLines(passage) : passage,
            passages);
        codeStart = at;
      }
      lines(Kind.CODE, lineOf(codeStart), text.substring(codeStart), passages);
    }

    private static String unescapeLines(String passage) {
      return String.join("\n", passage.lines().map(Passage::unescape).toList());
    }

    private int indexOrEnd(String mark, int from) {
      int found = text.indexOf(mark, from);
      return found < 0 ? text.length() : found;
    }

    private int closing(String mark, int from) {
      int at = from;
      while (at < text.length() && !text.startsWith(mark, at)) {
        at += text.charAt(at) == '\\' ? 2 : 1;
      }
      return Math.min(at, text.length());
    }

    /** Returns the line of an offset. The offsets asked for never decrease. */
    private int lineOf(int offset) {
      while (counted < offset) {
        if (text.charAt(counted++) == '\n') {
          line++;
        }
      }
      return line;
    }
  }
}
