package orgami.engine.preferences;

/**
 * Section {@code search}: the search of entries and notes.
 *
 * @param groupBy how the results are divided at the start of a search
 * @param kind which results are shown at the start of a search, on the page that has kinds
 * @param preview whether that page shows the selected result as a page
 * @param letterCase whether the words of a query are told from others by their capitals
 * @param ignoreAccents whether they are found with other accents, or without any
 */
public record SearchPreferences(
    ViewPreferences.GroupBy groupBy,
    Kind kind,
    boolean preview,
    LetterCase letterCase,
    boolean ignoreAccents) {
  public static final SearchPreferences DEFAULTS =
      new SearchPreferences(
          ViewPreferences.NamedGroup.NONE, Kind.ALL, true, LetterCase.IGNORE, false);

  /** Returns whether the capitals of a text do not count when it is looked for. */
  public boolean ignoresCaseOf(String wanted) {
    return switch (letterCase) {
      case IGNORE -> true;
      case SMART -> wanted.codePoints().noneMatch(Character::isUpperCase);
      case EXACT -> false;
    };
  }

  /** What is shown of what is found. */
  public enum Kind implements PreferenceWord {
    ALL("all"),
    /** The entries that have a date. */
    AGENDA("agenda"),
    /** The entries that have a state. */
    TASKS("tasks"),
    /** The files in the folders of the notes, and their headings. */
    NOTES("notes"),
    /** What has a link that matches. */
    LINKS("links");

    private final String word;

    Kind(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What capitals count for. */
  public enum LetterCase implements PreferenceWord {
    IGNORE("ignore"),
    /** They count in a word that is typed with one. */
    SMART("smart"),
    EXACT("exact");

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
