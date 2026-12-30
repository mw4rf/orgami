package orgami.engine.preferences;

import java.util.Optional;

/**
 * Section {@code ui}.
 *
 * @param userStylesheet a CSS file loaded after the theme
 * @param layout how the window is arranged; it changes no command
 * @param fontScale greater than 0
 * @param notifications whether reminders are also notifications of the system
 * @param globalCaptureShortcut a key combination, not checked here
 */
public record InterfacePreferences(
    Theme theme,
    Optional<String> userStylesheet,
    Language language,
    Density density,
    Layout layout,
    double fontScale,
    boolean menuBarItem,
    boolean notifications,
    Optional<String> globalCaptureShortcut,
    SidebarPreferences sidebar,
    StripPreferences strip) {
  public static final InterfacePreferences DEFAULTS =
      new InterfacePreferences(
          Theme.SYSTEM,
          Optional.empty(),
          Language.SYSTEM,
          Density.COMFORTABLE,
          Layout.PANES,
          1.0,
          true,
          true,
          Optional.empty(),
          SidebarPreferences.DEFAULTS,
          StripPreferences.DEFAULTS);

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

  /** How the window is arranged. */
  public enum Layout implements PreferenceWord {
    /** Sidebar, content and inspector side by side. */
    PANES("panes"),
    /** One column. */
    FOCUS("focus"),
    /** The day with the entries to plan beside it. */
    PLANNER("planner"),
    /** A narrow window at an edge of the screen. */
    STRIP("strip");

    private final String word;

    Layout(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
