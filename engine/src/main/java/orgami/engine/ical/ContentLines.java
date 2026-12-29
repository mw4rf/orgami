package orgami.engine.ical;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The lines of a calendar (RFC 5545 §3.1): each ends with CR LF and has at most {@value #OCTETS}
 * octets of UTF-8 before it; a longer one goes on after a line break and a space, never within a
 * character.
 */
final class ContentLines {
  static final int OCTETS = 75;

  private final StringBuilder out;

  /**
   * @param start whole lines, copied as they are
   */
  ContentLines(String start) {
    this.out = new StringBuilder(start);
  }

  /**
   * @param name with its parameters
   * @param value of another type than text, or already escaped
   */
  void add(String name, String value) {
    String line = name + ":" + value;
    int octets = 0;
    for (int at = 0; at < line.length(); ) {
      int point = line.codePointAt(at);
      int size = octets(point);
      if (octets + size > OCTETS) {
        out.append("\r\n ");
        octets = 1;
      }
      out.appendCodePoint(point);
      octets += size;
      at += Character.charCount(point);
    }
    out.append("\r\n");
  }

  void addText(String name, String value) {
    add(name, escape(value));
  }

  void addTexts(String name, List<String> values) {
    add(name, values.stream().map(ContentLines::escape).collect(Collectors.joining(",")));
  }

  /**
   * Returns a value of type text (RFC 5545 §3.3.11). A line break of any kind becomes {@code \n}.
   * Other control characters, which have no spelling, are left out, but for the tabulation. Half a
   * surrogate pair, which UTF-8 cannot hold, becomes the replacement character.
   */
  static String escape(String text) {
    StringBuilder escaped = new StringBuilder(text.length() + 8);
    text.replace("\r\n", "\n")
        .replace('\r', '\n')
        .codePoints()
        .forEach(point -> {
          switch (point) {
            case '\\', ';', ',' -> escaped.append('\\').appendCodePoint(point);
            case '\n' -> escaped.append("\\n");
            case '\t' -> escaped.append('\t');
            default -> {
              if (Character.getType(point) == Character.SURROGATE) {
                escaped.append('\uFFFD');
              } else if (!Character.isISOControl(point)) {
                escaped.appendCodePoint(point);
              }
            }
          }
        });
    return escaped.toString();
  }

  private static int octets(int point) {
    return point < 0x80 ? 1 : point < 0x800 ? 2 : point < 0x10000 ? 3 : 4;
  }

  @Override
  public String toString() {
    return out.toString();
  }
}
