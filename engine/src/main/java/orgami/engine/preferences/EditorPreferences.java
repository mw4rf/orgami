package orgami.engine.preferences;

/**
 * Section {@code editor}.
 *
 * @param inlineImages whether the images that a text links to are shown when it is opened
 */
public record EditorPreferences(Keymap keymap, InlineImages inlineImages) {
  public static final EditorPreferences DEFAULTS =
      new EditorPreferences(Keymap.MACOS, InlineImages.FILE);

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

  /** When images are shown at first; a command shows and hides them later. */
  public enum InlineImages implements PreferenceWord {
    /** As {@code #+STARTUP:} says, and hidden if it says nothing. */
    FILE("file"),
    ALWAYS("always"),
    NEVER("never");

    private final String word;

    InlineImages(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
