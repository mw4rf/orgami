package orgami.engine.preferences;

/** Section {@code emacs}: living with an Emacs that has the same files open. */
public record EmacsPreferences(LockFiles lockFiles) {
  public static final EmacsPreferences DEFAULTS = new EmacsPreferences(LockFiles.WARN);

  /** What orgami does before writing a file that Emacs has locked (DEC-030). */
  public enum LockFiles implements PreferenceWord {
    /** Writes, and says so. */
    WARN("warn"),
    REFUSE("refuse"),
    IGNORE("ignore");

    private final String word;

    LockFiles(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
