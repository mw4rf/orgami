package orgami.engine.settings.file;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.preferences.PreferencePath;

/**
 * Writes the text of a settings file (plan/CONFIG.md §20), with line feeds alone at the ends of
 * lines and one at the end.
 *
 * <p>Exact: {@link SettingsReader} makes an equal {@link SettingsFile} of the text, every text of
 * it character for character, if the text has at most {@link SettingsReader#LARGEST} bytes in UTF-8
 * and the reader knows the paths of the arrangement. The caller sees to the size.
 */
public final class SettingsWriter {
  private static final String FIRST_LINE =
      "# orgami settings file. Write it with File > Export Settings,"
          + " read it with File > Import Settings.\n";

  private static final String QUOTES = "'''";
  private static final String BASIC_QUOTES = "\"\"\"";

  private static final Pattern BARE_KEY = Pattern.compile("[A-Za-z0-9_-]+");

  private final StringBuilder out = new StringBuilder(FIRST_LINE);

  private SettingsWriter() {}

  public static String write(SettingsFile file) {
    return new SettingsWriter().text(file);
  }

  private String text(SettingsFile file) {
    header("[orgami_settings]");
    value("format", (long) SettingsFile.FORMAT);
    file.head().orgami().ifPresent(version -> value("orgami", version));
    file.head().exported().ifPresent(instant -> value("exported", instant.toString()));
    file.head().system().ifPresent(system -> value("system", system.word()));
    file.preferences()
        .ifPresent(text -> {
          header("[preferences]");
          longText(text);
        });
    for (SettingsFile.Palette palette : file.palettes()) {
      header("[[palette]]");
      value("name", palette.name());
      longText(palette.text());
    }
    file.stylesheet()
        .ifPresent(sheet -> {
          header("[stylesheet]");
          value("name", sheet.name());
          longText(sheet.text());
        });
    file.pinned()
        .ifPresent(places -> {
          header("[places]");
          value("pinned", places);
        });
    arrangement(file.arrangement());
    return out.toString();
  }

  /** One header for the values of each table, at the place of the first of them. */
  private void arrangement(Map<PreferencePath, Object> values) {
    Map<List<Object>, List<PreferencePath>> tables = new LinkedHashMap<>();
    for (PreferencePath path : values.keySet()) {
      tables
          .computeIfAbsent(path.steps().subList(0, path.steps().size() - 1), _ -> new ArrayList<>())
          .add(path);
    }
    tables.forEach((table, paths) -> {
      header(
          table.stream()
              .map(step -> "." + key((String) step))
              .collect(Collectors.joining("", "[arrangement", "]")));
      paths.forEach(path -> value((String) path.steps().getLast(), values.get(path)));
    });
  }

  private void header(String header) {
    out.append('\n').append(header).append('\n');
  }

  private void value(String key, Object value) {
    out.append(key(key)).append(" = ").append(inline(value)).append('\n');
  }

  private void longText(String text) {
    // The first line end after the quotes is not part of the text.
    out.append("text = ")
        .append(
            isLiteral(text)
                ? QUOTES + "\n" + text + QUOTES
                : text.contains("\n")
                    ? BASIC_QUOTES + "\n" + escapedLines(text) + BASIC_QUOTES
                    : escaped(text))
        .append('\n');
  }

  /**
   * Tells whether a text between three quotes is read as it is. TOML takes no control character
   * there but the tab and the line feed, and the reader makes a line feed of CR LF.
   */
  private static boolean isLiteral(String text) {
    return !text.contains(QUOTES)
        && text.chars().allMatch(c -> c == '\t' || c == '\n' || !Character.isISOControl(c));
  }

  private static String key(String key) {
    return BARE_KEY.matcher(key).matches() ? key : escaped(key);
  }

  private static String inline(Object value) {
    return switch (value) {
      case String text -> escaped(text);
      case List<?> list ->
          list.stream().map(SettingsWriter::inline).collect(Collectors.joining(", ", "[", "]"));
      case Double number when number.isNaN() -> "nan";
      case Double number when number.isInfinite() -> number > 0 ? "inf" : "-inf";
      default -> value.toString();
    };
  }

  private static String escaped(String text) {
    StringBuilder string = new StringBuilder("\"");
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '"' -> string.append("\\\"");
        case '\n' -> string.append("\\n");
        case '\t' -> string.append("\\t");
        default -> character(c, string);
      }
    }
    return string.append('"').toString();
  }

  /**
   * Escapes a text that stands between three double quotes, so that it can still be read and mended
   * by hand: line feeds and tabs stay as they are, and so do quotes, except one that would be the
   * third in a row or that ends the text. No line ends in a lone backslash, which would join it to
   * the next one.
   */
  private static String escapedLines(String text) {
    StringBuilder lines = new StringBuilder();
    int quotes = 0;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '"') {
        quotes++;
        if (quotes == BASIC_QUOTES.length() || i == text.length() - 1) {
          lines.append('\\');
          quotes = 0;
        }
        lines.append(c);
        continue;
      }
      quotes = 0;
      if (c == '\n' || c == '\t') {
        lines.append(c);
      } else {
        character(c, lines);
      }
    }
    return lines.toString();
  }

  /** Appends a character that is no quote, line feed or tab as a basic string has it. */
  private static void character(char c, StringBuilder string) {
    if (c == '\\') {
      string.append("\\\\");
    } else if (c == '\r') {
      string.append("\\r");
    } else if (Character.isISOControl(c)) {
      string.append("\\u00").append(Character.forDigit(c >> 4, 16));
      string.append(Character.forDigit(c & 15, 16));
    } else {
      string.append(c);
    }
  }
}
