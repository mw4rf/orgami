package orgami.engine.preferences;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What a text must look like. The rules on words that are written into Org files are those of Org's
 * own regular expressions (Org 9.8.7): another text would be read back as something else.
 *
 * @param expected completes "expected …"
 */
record TextRule(String expected, Predicate<String> accepts) {
  static final TextRule ANY = new TextRule("a text", text -> true);
  static final TextRule NOT_BLANK = new TextRule("a text that is not empty", t -> !t.isBlank());

  static final TextRule SELECTION_KEY =
      new TextRule(
          "one character", text -> text.codePointCount(0, text.length()) == 1 && !text.isBlank());

  static final TextRule SELECTION_KEYS = matching("one character or more, without space", "\\S+");

  /** A headline is split at spaces, and {@code (} starts the selection key of a keyword. */
  static final TextRule KEYWORD =
      matching("a word without space, parenthesis or bar", "[^\\s()|]+");

  /** {@code org-tag-re}. */
  static final TextRule TAG =
      matching("a tag: letters, digits, _, @, # or %", "[\\p{IsAlphabetic}\\p{IsDigit}_@#%]+");

  /** {@code org-drawer-regexp}. */
  static final TextRule DRAWER =
      matching("a drawer name: letters, digits, _ or -", "[\\p{IsAlphabetic}\\p{IsDigit}_-]+");

  static final TextRule PROPERTY = matching("a property name without space", "\\S+");

  /** {@code org-priority-regexp}. */
  static final TextRule PRIORITY =
      matching("a capital letter, or a number from 0 to 64", "[A-Z]|[0-9]|[1-5][0-9]|6[0-4]");

  /** Two directives of {@code format} for texts; any other per cent sign is doubled. */
  static final TextRule PROPERTY_FORMAT =
      matching("a format with %s for the key and %s for the value", format("%-?[0-9]*s"));

  static final TextRule ARCHIVE_LOCATION =
      new TextRule("a file and a heading separated by ::", text -> text.contains("::"));

  /** Only the write gate writes Org files (plan/SAFETY.md). */
  static final TextRule EXPORT_FILE =
      new TextRule(
          "a file that is not an Org file",
          text -> !text.isBlank() && !text.matches("(?is).*\\.org(_archive)?\\s*"));

  static final TextRule LEAD_TIME =
      matching("a duration such as 30min, 2h, 1d or 1w", "[1-9][0-9]{0,3}(min|h|d|w)");
  static final TextRule TIME_OF_DAY =
      matching("a time such as 09:00", "([01][0-9]|2[0-3]):[0-5][0-9]");

  static final TextRule NOTE_LINE = placeholders(Placeholders.OF_NOTES, text -> true);
  static final TextRule DAY_LINE = placeholders(Placeholders.OF_DAYS, text -> true);
  static final TextRule DAY_FILE = placeholders(Placeholders.OF_DAYS, text -> !text.isBlank());

  private static TextRule placeholders(List<String> names, Predicate<String> others) {
    return new TextRule(
        "a text whose only words in braces are "
            + names.stream().map(name -> "{" + name + "}").collect(Collectors.joining(", "))
            + " ({{ and }} are braces)",
        others.and(text -> Placeholders.in(text).allMatch(names::contains)));
  }

  private static TextRule matching(String expected, String regex) {
    Pattern pattern = Pattern.compile(regex);
    return new TextRule(expected, text -> pattern.matcher(text).matches());
  }

  private static String format(String directive) {
    String plain = "([^%\\n]|%%)*";
    return plain + directive + plain + directive + plain;
  }
}
