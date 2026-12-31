package orgami.engine.preferences;

/**
 * Section {@code ui.menu}: the menus of the application.
 *
 * @param inWindow whether they are in the window on a system that has a menu bar of its own, as
 *     they always are on the others
 * @param form what they look like in the window
 */
public record MenuPreferences(boolean inWindow, Form form) {
  public static final MenuPreferences DEFAULTS = new MenuPreferences(false, Form.BAR);

  /** What the menus look like in the window. */
  public enum Form implements PreferenceWord {
    /** Their names in a row. */
    BAR("bar"),
    /** All of them behind one button. */
    BUTTON("button");

    private final String word;

    Form(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
