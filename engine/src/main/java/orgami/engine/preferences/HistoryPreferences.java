package orgami.engine.preferences;

/**
 * Section {@code history}: the versions of a note, of an entry and of the folder (DEC-050).
 *
 * @param backups whether the backups of the vault are among the versions of a note
 * @param compare what a version is compared with
 * @param entryVersions how many versions of a file the history of an entry looks at in one go, 50
 *     to 5000
 * @param searchResults after how many results a search in the past stops, 20 to 2000
 */
public record HistoryPreferences(
    boolean backups, Compare compare, int entryVersions, int searchResults) {
  public static final HistoryPreferences DEFAULTS =
      new HistoryPreferences(true, Compare.PREVIOUS, 500, 200);

  /** What a version is compared with. */
  public enum Compare implements PreferenceWord {
    /** The version before it. */
    PREVIOUS("previous"),
    /** The note as it is now. */
    NOW("now");

    private final String word;

    Compare(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
