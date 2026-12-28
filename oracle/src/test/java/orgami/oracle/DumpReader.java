package orgami.oracle;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lines {@code name: value} of a dump of the agenda family, whose fields have a fixed order.
 */
final class DumpReader {
  private static final Pattern FIELD = Pattern.compile("([a-z-]+):(?: (.+))?");
  private static final Pattern ESCAPE = Pattern.compile("\\\\(?:(\\\\)|u([0-9a-f]{4})|)");
  private static final Pattern SETTING = Pattern.compile("(\\S+) (.+)");

  private final String[] lines;
  private int next;

  DumpReader(String text) {
    if (!text.endsWith("\n")) {
      throw new IllegalArgumentException("the last line is not terminated");
    }
    // Only line feeds separate lines, so String.lines() would accept too much.
    lines = text.substring(0, text.length() - 1).split("\n", -1);
    while (next < lines.length && lines[next].startsWith("#")) {
      next++;
    }
  }

  /** Reads the next line if it is the field {@code name}. */
  Optional<String> optional(String name) {
    if (next == lines.length) {
      return Optional.empty();
    }
    Matcher field = FIELD.matcher(lines[next]);
    if (!field.matches() || !field.group(1).equals(name)) {
      return Optional.empty();
    }
    String value = field.group(2) == null ? "" : unescape(field.group(2));
    next++;
    return Optional.of(value);
  }

  String required(String name) {
    return optional(name).orElseThrow(() -> failure(next + 1, "expected the field " + name));
  }

  /** Reads a field that says {@code yes} or is absent. */
  boolean flag(String name) {
    Optional<String> value = optional(name);
    require(value.isEmpty() || value.get().equals("yes"), "not a flag");
    return value.isPresent();
  }

  /** Reads a tag group such as {@code :a:b:}, empty when the field is absent. */
  List<String> tags(String name) {
    Optional<String> value = optional(name);
    require(value.isEmpty() || value.get().matches(":.+:"), "not a tag group");
    return value
        .map(group -> List.copyOf(Arrays.asList(group.substring(1, group.length() - 1).split(":"))))
        .orElse(List.of());
  }

  /** Reads the settings: Org variables by name, with their values in Lisp notation. */
  Map<String, String> settings() {
    Map<String, String> settings = new LinkedHashMap<>();
    Optional<String> value;
    while ((value = optional("setting")).isPresent()) {
      Matcher setting = SETTING.matcher(value.get());
      require(setting.matches(), "not a setting");
      require(settings.put(setting.group(1), setting.group(2)) == null, "repeated setting");
    }
    return Map.copyOf(settings);
  }

  /** Skips the blank line that starts a block, if there is one. */
  boolean blankLine() {
    boolean blank = next < lines.length && lines[next].isEmpty();
    if (blank) {
      next++;
    }
    return blank;
  }

  void end() {
    if (next < lines.length) {
      throw failure(next + 1, "unknown field, or field out of order");
    }
  }

  /** Fails, naming the line just read, unless {@code condition} holds. */
  void require(boolean condition, String problem) {
    if (!condition) {
      throw failure(next, problem);
    }
  }

  /** Returns the result of {@code conversion}, whose failure is reported at the line just read. */
  <T> T convert(Supplier<T> conversion) {
    try {
      return conversion.get();
    } catch (RuntimeException e) {
      throw failure(next, "not a valid value");
    }
  }

  static List<String> words(String value) {
    return value.isEmpty() ? List.of() : List.of(value.split(" ", -1));
  }

  private String unescape(String value) {
    return ESCAPE
        .matcher(value)
        .replaceAll(escape -> {
          if (escape.group(1) != null) {
            return Matcher.quoteReplacement("\\");
          }
          if (escape.group(2) == null) {
            throw failure(next + 1, "unknown escape");
          }
          return Matcher.quoteReplacement(
              String.valueOf((char) Integer.parseInt(escape.group(2), 16)));
        });
  }

  private static IllegalArgumentException failure(int line, String problem) {
    return new IllegalArgumentException("line " + line + ": " + problem);
  }
}
