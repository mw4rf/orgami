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
 * @param durationDisplay how totals of time are shown; no text of a file has this form
 */
public record FormatPreferences(
    Locale dayNames,
    String propertyFormat,
    BlankBeforeEntry blankBeforeNewEntry,
    boolean adaptIndentation,
    int listIndentOffset,
    DurationDisplay durationDisplay) {
  public static final FormatPreferences DEFAULTS =
      new FormatPreferences(
          Locale.ENGLISH, "%-10s %s", BlankBeforeEntry.AUTO, false, 0, DurationDisplay.HOURS);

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

  /** How a length of time is shown, as {@code org-duration-format}. */
  public enum DurationDisplay implements PreferenceWord {
    /** {@code 26:05}. */
    HOURS("h:mm"),
    /** {@code 1d 2:05}. */
    DAYS("d h:mm"),
    /** {@code 26.08h}. */
    DECIMAL("decimal");

    private final String word;

    DurationDisplay(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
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
