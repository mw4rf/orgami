package orgami.engine.preferences;

/** Section {@code startup}: how a file is shown when it is opened. */
public record StartupPreferences(Folding folded) {
  public static final StartupPreferences DEFAULTS = new StartupPreferences(Folding.SHOW_EVERYTHING);

  /** The words of {@code #+STARTUP:}. A synonym of Org is read as the word it stands for. */
  public enum Folding implements PreferenceWord {
    /** Top-level headings only; synonym {@code fold}. */
    FOLD("overview"),
    /** Headings of all levels, without text. */
    CONTENT("content"),
    TWO_LEVELS("show2levels"),
    THREE_LEVELS("show3levels"),
    FOUR_LEVELS("show4levels"),
    FIVE_LEVELS("show5levels"),
    /** Everything but drawers and hidden blocks; synonym {@code nofold}. */
    NO_FOLD("showall"),
    /** Everything, drawers included. */
    SHOW_EVERYTHING("showeverything");

    private final String word;

    Folding(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
