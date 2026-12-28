package orgami.engine.preferences;

/** Section {@code editor}. */
public record EditorPreferences(Keymap keymap) {
  public static final EditorPreferences DEFAULTS = new EditorPreferences(Keymap.MACOS);

  /** The key bindings of the note editor (DEC-032). */
  public enum Keymap implements PreferenceWord {
    MACOS("macos"),
    EMACS("emacs"),
    VIM("vim");

    private final String word;

    Keymap(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
