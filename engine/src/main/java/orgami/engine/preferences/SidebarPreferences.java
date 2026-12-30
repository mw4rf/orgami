package orgami.engine.preferences;

/**
 * Section {@code ui.sidebar}.
 *
 * @param notes how the notes are listed
 */
public record SidebarPreferences(NotesLayout notes) {
  public static final SidebarPreferences DEFAULTS = new SidebarPreferences(NotesLayout.TREE);

  /** How the notes are listed. */
  public enum NotesLayout implements PreferenceWord {
    /** In their folders. */
    TREE("tree"),
    /** All of them in one list. */
    FLAT("flat");

    private final String word;

    NotesLayout(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
