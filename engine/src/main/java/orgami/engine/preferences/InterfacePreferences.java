package orgami.engine.preferences;

import java.util.Optional;

/**
 * Section {@code ui}.
 *
 * @param userStylesheet a CSS file loaded after the theme
 * @param palette the name of the colours; empty for those of the layout. Whether there is one of
 *     that name is not checked here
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
    String palette,
    Layout layout,
    double fontScale,
    FontPreferences fonts,
    boolean menuBarItem,
    boolean notifications,
    Optional<String> globalCaptureShortcut,
    SidebarPreferences sidebar,
    InspectorPreferences inspector,
    OutlinePreferences outline,
    StripPreferences strip,
    PagePreferences page,
    JournalPreferences journal) {
  public static final InterfacePreferences DEFAULTS =
      new InterfacePreferences(
          Theme.SYSTEM,
          Optional.empty(),
          Language.SYSTEM,
          Density.COMFORTABLE,
          "",
          Layout.JOURNAL,
          1.0,
          FontPreferences.DEFAULTS,
          true,
          true,
          Optional.empty(),
          SidebarPreferences.DEFAULTS,
          InspectorPreferences.DEFAULTS,
          OutlinePreferences.DEFAULTS,
          StripPreferences.DEFAULTS,
          PagePreferences.DEFAULTS,
          JournalPreferences.DEFAULTS);

  /** Returns the same preferences with other colours of the window. */
  public InterfacePreferences with(Theme other) {
    return with(other, userStylesheet, density, palette, layout, fontScale);
  }

  /** Returns the same preferences with another space between rows. */
  public InterfacePreferences with(Density other) {
    return with(theme, userStylesheet, other, palette, layout, fontScale);
  }

  /** Returns the same preferences with another layout. */
  public InterfacePreferences with(Layout other) {
    return with(theme, userStylesheet, density, palette, other, fontScale);
  }

  /** Returns the same preferences with another CSS file, or without any. */
  public InterfacePreferences withUserStylesheet(Optional<String> other) {
    return with(theme, other, density, palette, layout, fontScale);
  }

  /** Returns the same preferences with another palette. */
  public InterfacePreferences withPalette(String other) {
    return with(theme, userStylesheet, density, other, layout, fontScale);
  }

  /** Returns the same preferences with another size of the text. */
  public InterfacePreferences withFontScale(double other) {
    return with(theme, userStylesheet, density, palette, layout, other);
  }

  /** The only copy, so that a new component is added in one place. */
  private InterfacePreferences with(
      Theme theme,
      Optional<String> userStylesheet,
      Density density,
      String palette,
      Layout layout,
      double fontScale) {
    return new InterfacePreferences(
        theme,
        userStylesheet,
        language,
        density,
        palette,
        layout,
        fontScale,
        fonts,
        menuBarItem,
        notifications,
        globalCaptureShortcut,
        sidebar,
        inspector,
        outline,
        strip,
        page,
        journal);
  }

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
    /** One page at a time, under a bar with three tabs: the journal, the agenda and the wiki. */
    JOURNAL("journal"),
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
