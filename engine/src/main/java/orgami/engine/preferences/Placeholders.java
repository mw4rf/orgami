package orgami.engine.preferences;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The words in braces that a text of the preferences may have: {@code {yyyy}}, {@code {MM}} and
 * {@code {dd}} for a day, {@code {title}} for a title. Two braces stand for one; one that is not
 * part of a word in braces stays as it is.
 */
public final class Placeholders {
  /** Those of the name and the template of a daily note, which has no title of its own. */
  static final List<String> OF_DAYS = List.of("yyyy", "MM", "dd");

  static final List<String> OF_NOTES = List.of("title", "yyyy", "MM", "dd");

  private static final Pattern PART = Pattern.compile("\\{\\{|\\}\\}|\\{([A-Za-z]+)\\}");

  private Placeholders() {}

  /** Returns the words in braces of a text. */
  static Stream<String> in(String text) {
    return PART.matcher(text).results().map(part -> part.group(1)).filter(word -> word != null);
  }

  /**
   * Fills a text of preferences that were read without error. What is put in is not looked at
   * again.
   *
   * @param title nothing for a daily note
   * @throws IllegalArgumentException if the text has another placeholder
   */
  public static String fill(String text, LocalDate day, Optional<String> title) {
    return PART.matcher(text)
        .replaceAll(part ->
            Matcher.quoteReplacement(
                switch (part.group()) {
                  case "{{" -> "{";
                  case "}}" -> "}";
                  case "{yyyy}" -> String.format(Locale.ROOT, "%04d", day.getYear());
                  case "{MM}" -> String.format(Locale.ROOT, "%02d", day.getMonthValue());
                  case "{dd}" -> String.format(Locale.ROOT, "%02d", day.getDayOfMonth());
                  case "{title}" -> title.orElseThrow(Placeholders::unknown);
                  default -> throw unknown();
                }));
  }

  private static IllegalArgumentException unknown() {
    return new IllegalArgumentException("a placeholder that the preferences do not accept");
  }
}
