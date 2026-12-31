package orgami.engine.preferences;

import java.util.List;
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
 * @param startPage what the window shows when it opens
 * @param tabs those of the journal layout, in their order, each once and at least one
 * @param headerViews the views of the calendar that have a button above the page
 * @param statusItems what the line under the page has, beside what it always says
 * @param focusWidth the width in pixels of the page of the layout {@code focus}, for a text of the
 *     usual size
 * @param noticesSeconds how long an information stays above the page; 0 until it is closed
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
    StartPage startPage,
    List<Tab> tabs,
    List<HeaderView> headerViews,
    List<StatusItem> statusItems,
    int focusWidth,
    int noticesSeconds,
    SidebarPreferences sidebar,
    InspectorPreferences inspector,
    OutlinePreferences outline,
    StripPreferences strip,
    PagePreferences page,
    JournalPreferences journal,
    MenuPreferences menu) {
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
          StartPage.LAYOUT,
          List.of(Tab.values()),
          List.of(HeaderView.values()),
          List.of(StatusItem.values()),
          760,
          8,
          SidebarPreferences.DEFAULTS,
          InspectorPreferences.DEFAULTS,
          OutlinePreferences.DEFAULTS,
          StripPreferences.DEFAULTS,
          PagePreferences.DEFAULTS,
          JournalPreferences.DEFAULTS,
          MenuPreferences.DEFAULTS);

  public InterfacePreferences {
    tabs = List.copyOf(tabs);
    headerViews = List.copyOf(headerViews);
    statusItems = List.copyOf(statusItems);
  }

  /** Returns the same preferences with other colours of the window. */
  public InterfacePreferences with(Theme other) {
    return with(other, userStylesheet, density, palette, layout, fontScale, menu);
  }

  /** Returns the same preferences with another space between rows. */
  public InterfacePreferences with(Density other) {
    return with(theme, userStylesheet, other, palette, layout, fontScale, menu);
  }

  /** Returns the same preferences with another layout. */
  public InterfacePreferences with(Layout other) {
    return with(theme, userStylesheet, density, palette, other, fontScale, menu);
  }

  /** Returns the same preferences with another CSS file, or without any. */
  public InterfacePreferences withUserStylesheet(Optional<String> other) {
    return with(theme, other, density, palette, layout, fontScale, menu);
  }

  /** Returns the same preferences with another palette. */
  public InterfacePreferences withPalette(String other) {
    return with(theme, userStylesheet, density, other, layout, fontScale, menu);
  }

  /** Returns the same preferences with another size of the text. */
  public InterfacePreferences withFontScale(double other) {
    return with(theme, userStylesheet, density, palette, layout, other, menu);
  }

  /** Returns the same preferences with the menus in another place. */
  public InterfacePreferences with(MenuPreferences other) {
    return with(theme, userStylesheet, density, palette, layout, fontScale, other);
  }

  /** The only copy, so that a new component is added in one place. */
  private InterfacePreferences with(
      Theme theme,
      Optional<String> userStylesheet,
      Density density,
      String palette,
      Layout layout,
      double fontScale,
      MenuPreferences menu) {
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
        startPage,
        tabs,
        headerViews,
        statusItems,
        focusWidth,
        noticesSeconds,
        sidebar,
        inspector,
        outline,
        strip,
        page,
        journal,
        menu);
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

  /** What the window shows when it opens. */
  public enum StartPage implements PreferenceWord {
    /** What the layout begins with. */
    LAYOUT("layout"),
    /** What was shown last. */
    LAST("last"),
    /** The day of today. */
    JOURNAL("journal"),
    /** The calendar around today. */
    CALENDAR("calendar"),
    /** The first of the views. */
    FIRST_VIEW("first-view");

    private final String word;

    StartPage(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A tab of the journal layout. */
  public enum Tab implements PreferenceWord {
    JOURNAL("journal"),
    AGENDA("agenda"),
    WIKI("wiki");

    private final String word;

    Tab(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A view of the calendar, or the note of the day, with a button above the page. */
  public enum HeaderView implements PreferenceWord {
    DAY("day"),
    WEEK("week"),
    MONTH("month"),
    YEAR("year"),
    LIST("list"),
    DAY_NOTE("day-note");

    private final String word;

    HeaderView(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What can be left out of the line under the page. */
  public enum StatusItem implements PreferenceWord {
    /** The name of the file of the page. */
    FILE("file"),
    /** How many files and entries there are. */
    COUNTS("counts"),
    /** The clock that runs. */
    CLOCK("clock"),
    /** The state of the synchronisation. */
    SYNC("sync"),
    /** That the text is saved or modified; that it could not be saved is always said. */
    TEXT_STATE("text-state"),
    /** The buttons of the zoom. */
    ZOOM("zoom");

    private final String word;

    StatusItem(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
