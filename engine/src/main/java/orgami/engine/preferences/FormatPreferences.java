package orgami.engine.preferences;

import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * Section {@code format}: the shape of the text orgami writes.
 *
 * @param dayNames the language of day abbreviations in new timestamps
 * @param propertyFormat format of a property line, with one {@code %s} for the key and one for the
 *     value, as {@code org-property-format}
 * @param adaptIndentation whether text is indented under its heading
 * @param listIndentOffset additional indentation of sub-items
 */
public record FormatPreferences(
    Locale dayNames,
    String propertyFormat,
    BlankBeforeEntry blankBeforeNewEntry,
    boolean adaptIndentation,
    int listIndentOffset) {
  public static final FormatPreferences DEFAULTS =
      new FormatPreferences(Locale.ENGLISH, "%-10s %s", BlankBeforeEntry.AUTO, false, 0);

  /**
   * Returns whether the Java runtime knows the day names of a language. Without its data it gives
   * the English ones, or numbers (plan/CONFIG.md §14).
   */
  public static boolean hasDayNames(Locale language) {
    return language.getLanguage().equals(Locale.ENGLISH.getLanguage())
        || !isEnglish(DayOfWeek.MONDAY, language)
        || !isEnglish(DayOfWeek.SUNDAY, language);
  }

  private static boolean isEnglish(DayOfWeek day, Locale language) {
    return day.getDisplayName(TextStyle.SHORT, language)
        .equals(day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
  }

  /** Whether a blank line precedes a new heading or list item. */
  public enum BlankBeforeEntry implements PreferenceWord {
    /** As the neighbours do. */
    AUTO("auto"),
    ALWAYS("always"),
    NEVER("never");

    private final String word;

    BlankBeforeEntry(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
