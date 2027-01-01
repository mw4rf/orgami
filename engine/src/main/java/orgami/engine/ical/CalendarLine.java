package orgami.engine.ical;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * One line of a calendar that is read (RFC 5545 §3.1), without its folds.
 *
 * @param name in capitals
 * @param parameters by name in capitals, without quotes
 * @param value as written, with its escapes
 */
record CalendarLine(String name, Map<String, String> parameters, String value) {
  private static final byte[] MARK = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  /** No text of a calendar is longer on the screen. */
  private static final int LONGEST_TEXT = 1000;

  private static final int LONGEST_NOTES = 10_000;

  /** One that is longer is left out: a part of an address leads to another place. */
  private static final int LONGEST_ADDRESS = 2000;

  /**
   * Returns the lines; what has no colon is none. Folds are taken out before the bytes are read as
   * text, as some programs fold within a character.
   */
  static List<CalendarLine> of(byte[] bytes) {
    byte[] whole = new byte[bytes.length];
    int length = 0;
    int start = startsWithMark(bytes) ? MARK.length : 0;
    List<CalendarLine> lines = new ArrayList<>();
    for (int i = start; i < bytes.length; i++) {
      if (bytes[i] != '\n') {
        whole[length++] = bytes[i];
        continue;
      }
      if (length > 0 && whole[length - 1] == '\r') {
        length--;
      }
      if (i + 1 < bytes.length && (bytes[i + 1] == ' ' || bytes[i + 1] == '\t')) {
        i++;
        continue;
      }
      of(new String(whole, 0, length, StandardCharsets.UTF_8)).ifPresent(lines::add);
      length = 0;
    }
    of(new String(whole, 0, length, StandardCharsets.UTF_8)).ifPresent(lines::add);
    return lines;
  }

  private static boolean startsWithMark(byte[] bytes) {
    return bytes.length >= MARK.length
        && bytes[0] == MARK[0]
        && bytes[1] == MARK[1]
        && bytes[2] == MARK[2];
  }

  private static Optional<CalendarLine> of(String line) {
    // A colon or a semicolon in quotes separates nothing.
    List<String> parts = new ArrayList<>();
    boolean quoted = false;
    int from = 0;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c == '"') {
        quoted = !quoted;
      } else if (!quoted && (c == ';' || c == ':')) {
        parts.add(line.substring(from, i));
        from = i + 1;
        if (c == ':') {
          return Optional.of(
              new CalendarLine(upper(parts.getFirst()), parameters(parts), line.substring(from)));
        }
      }
    }
    return Optional.empty();
  }

  private static Map<String, String> parameters(List<String> parts) {
    if (parts.size() == 1) {
      return Map.of();
    }
    Map<String, String> parameters = new HashMap<>();
    for (String part : parts.subList(1, parts.size())) {
      int equals = part.indexOf('=');
      if (equals > 0) {
        parameters.putIfAbsent(
            upper(part.substring(0, equals)), part.substring(equals + 1).replace("\"", ""));
      }
    }
    return parameters;
  }

  static String upper(String text) {
    return text.strip().toUpperCase(Locale.ROOT);
  }

  Optional<String> parameter(String key) {
    return Optional.ofNullable(parameters.get(key));
  }

  /** Returns a value of type text on one line (RFC 5545 §3.3.11). */
  String text() {
    return text(' ', LONGEST_TEXT);
  }

  /** Returns a value of type text with its lines, separated by {@code \n}. */
  String notes() {
    return text('\n', LONGEST_NOTES);
  }

  /** Returns a value of type URI (RFC 5545 §3.3.13), which has no escapes; empty if it is none. */
  String address() {
    String address = value.strip();
    return address.length() > LONGEST_ADDRESS || address.chars().anyMatch(Character::isISOControl)
        ? ""
        : address;
  }

  private String text(char lineBreak, int longest) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c == '\\' && i + 1 < value.length()) {
        c = value.charAt(++i);
        if (c == 'n' || c == 'N') {
          text.append(lineBreak);
          continue;
        }
      }
      text.append(Character.isISOControl(c) ? ' ' : c);
    }
    String line = text.toString().strip();
    return line.length() <= longest
        ? line
        : line.substring(0, line.offsetByCodePoints(0, line.codePointCount(0, longest)));
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CalendarLine[length=" + value.length() + "]";
  }
}
