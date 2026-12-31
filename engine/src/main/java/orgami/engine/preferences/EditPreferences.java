package orgami.engine.preferences;

/**
 * Section {@code edit}: the changes of entries: undoing them, and what is asked before one.
 *
 * @param undoLevels how many changes of files can be undone one after the other
 * @param confirmDelete when a question comes before entries are deleted
 */
public record EditPreferences(int undoLevels, ConfirmDelete confirmDelete) {
  public static final EditPreferences DEFAULTS = new EditPreferences(200, ConfirmDelete.ALWAYS);

  /** When a question comes before entries are deleted. Undo takes back each deletion. */
  public enum ConfirmDelete implements PreferenceWord {
    ALWAYS("always"),
    /** If there are entries below, or several are deleted at once. */
    WITH_CHILDREN("with-children"),
    NEVER("never");

    private final String word;

    ConfirmDelete(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
