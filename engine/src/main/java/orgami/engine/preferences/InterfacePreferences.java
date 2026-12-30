package orgami.engine.preferences;

import java.util.Optional;

/**
 * Section {@code ui}.
 *
 * @param userStylesheet a CSS file loaded after the theme
 * @param fontScale greater than 0
 * @param notifications whether reminders are also notifications of the system
 * @param globalCaptureShortcut a key combination, not checked here
 */
public record InterfacePreferences(
    Theme theme,
    Optional<String> userStylesheet,
    Language language,
    Density density,
    double fontScale,
    boolean menuBarItem,
    boolean notifications,
    Optional<String> globalCaptureShortcut,
    SidebarPreferences sidebar) {
  public static final InterfacePreferences DEFAULTS =
      new InterfacePreferences(
          Theme.SYSTEM,
          Optional.empty(),
          Language.SYSTEM,
          Density.COMFORTABLE,
          1.0,
          true,
          true,
          Optional.empty(),
          SidebarPreferences.DEFAULTS);

  /** The colours of the window. */
  public enum Theme implements PreferenceWord {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    private final String word;

    Theme(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The language of the interface. */
  public enum Language implements PreferenceWord {
    SYSTEM("system"),
    FRENCH("fr"),
    ENGLISH("en");

    private final String word;

    Language(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The space between rows. */
  public enum Density implements PreferenceWord {
    COMFORTABLE("comfortable"),
    COMPACT("compact");

    private final String word;

    Density(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
