package orgami.engine.preferences;

/**
 * Section {@code ids}: the property {@code ID} of entries.
 *
 * @param ensure when orgami adds an identifier by itself (DEC-028)
 * @param letterCase the case of new identifiers
 * @param linkWithId whether a link to an entry uses its identifier
 */
public record IdPreferences(Ensure ensure, LetterCase letterCase, boolean linkWithId) {
  public static final IdPreferences DEFAULTS =
      new IdPreferences(Ensure.NEVER, LetterCase.LOWER, false);

  /** Which headings get an identifier without being asked to. */
  public enum Ensure implements PreferenceWord {
    /** None: only a command adds one. */
    NEVER("never"),
    /** The headings orgami creates, and those that are typed in its note editor. */
    CREATED("created"),
    /** Also the entries orgami modifies. */
    TOUCHED("touched"),
    /** Every heading of a file orgami has written to. */
    FILE("file");

    private final String word;

    Ensure(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The case of the hexadecimal digits. */
  public enum LetterCase implements PreferenceWord {
    LOWER("lower"),
    UPPER("upper");

    private final String word;

    LetterCase(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
