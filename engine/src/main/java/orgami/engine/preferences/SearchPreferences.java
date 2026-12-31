package orgami.engine.preferences;

/**
 * Section {@code search}: the search of entries and notes.
 *
 * @param groupBy how the results are divided at the start of a search
 * @param kind which results are shown at the start of a search, on the page that has kinds
 * @param preview whether that page shows the selected result as a page
 */
public record SearchPreferences(ViewPreferences.GroupBy groupBy, Kind kind, boolean preview) {
  public static final SearchPreferences DEFAULTS =
      new SearchPreferences(ViewPreferences.NamedGroup.NONE, Kind.ALL, true);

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
}
