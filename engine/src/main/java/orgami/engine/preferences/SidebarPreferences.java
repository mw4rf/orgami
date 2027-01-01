package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code ui.sidebar}.
 *
 * @param groups those that are shown, in their order, each once
 * @param notes how the notes are listed
 * @param showCounts whether a line has the number of its entries or notes
 * @param recentCount how many of the files opened last are shown at most
 * @param categoriesOrder the order of the categories, and of the tags
 * @param side the edge where the sidebar is
 * @param monthMarks what marks a day of the small month
 */
public record SidebarPreferences(
    List<Group> groups,
    NotesLayout notes,
    boolean showCounts,
    int recentCount,
    CategoriesOrder categoriesOrder,
    Side side,
    List<MonthMark> monthMarks) {
  /** The most files opened last that can be asked for. */
  public static final int MOST_RECENT = 50;

  public static final SidebarPreferences DEFAULTS =
      new SidebarPreferences(
          List.of(
              Group.VIEWS,
              Group.PINNED,
              Group.RECENT,
              Group.FILES,
              Group.NOTES,
              Group.CATEGORIES,
              Group.TAGS,
              Group.CALENDARS),
          NotesLayout.TREE,
          true,
          10,
          CategoriesOrder.NAME,
          Side.LAYOUT,
          List.of(MonthMark.values()));

  public SidebarPreferences {
    groups = List.copyOf(groups);
    monthMarks = List.copyOf(monthMarks);
  }

  /** A group of lines under a title, in the order that they have by themselves. */
  public enum Group implements PreferenceWord {
    VIEWS("views"),
    /** The files that the user has pinned. */
    PINNED("pinned"),
    /** The files opened last. */
    RECENT("recent"),
    FILES("files"),
    NOTES("notes"),
    CATEGORIES("categories"),
    TAGS("tags"),
    /** The other calendars; there while one is on. */
    CALENDARS("calendars");

    private final String word;

    Group(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** How the notes are listed. */
  public enum NotesLayout implements PreferenceWord {
    /** In their folders. */
    TREE("tree"),
    /** All of them in one list. */
    FLAT("flat");

    private final String word;

    NotesLayout(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The order of the categories and of the tags. */
  public enum CategoriesOrder implements PreferenceWord {
    NAME("name"),
    /** Those of the most entries first. */
    COUNT("count");

    private final String word;

    CategoriesOrder(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The edge of the window where the sidebar is. */
  public enum Side implements PreferenceWord {
    /** The one that the layout has it at. */
    LAYOUT("layout"),
    LEFT("left"),
    RIGHT("right");

    private final String word;

    Side(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What marks a day of the small month. */
  public enum MonthMark implements PreferenceWord {
    /** The entries of the calendar. */
    ENTRIES("entries"),
    /** The note of the day. */
    NOTES("notes");

    private final String word;

    MonthMark(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
