package orgami.engine.preferences;

/**
 * Section {@code ui.strip}: the window as a narrow column at an edge of the screen.
 *
 * @param side the edge where it is put the first time, and after its screen is gone
 * @param onTop whether it stays above the other windows
 */
public record StripPreferences(Side side, boolean onTop) {
  public static final StripPreferences DEFAULTS = new StripPreferences(Side.RIGHT, false);

  /** An edge of the screen. */
  public enum Side implements PreferenceWord {
    RIGHT("right"),
    LEFT("left");

    private final String word;

    Side(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
