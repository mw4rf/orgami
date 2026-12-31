package orgami.engine.preferences;

/**
 * Section {@code report}: the reports that are exported.
 *
 * @param csvSeparator what is between two fields of a CSV file
 * @param csvByteOrderMark whether the file starts with the mark by which some spreadsheets know
 *     UTF-8
 */
public record ReportPreferences(Separator csvSeparator, boolean csvByteOrderMark) {
  public static final ReportPreferences DEFAULTS = new ReportPreferences(Separator.COMMA, false);

  /** What separates two fields. */
  public enum Separator implements PreferenceWord {
    COMMA("comma", ','),
    SEMICOLON("semicolon", ';'),
    TAB("tab", '\t');

    private final String word;
    private final char character;

    Separator(String word, char character) {
      this.word = word;
      this.character = character;
    }

    @Override
    public String word() {
      return word;
    }

    public char character() {
      return character;
    }
  }
}
