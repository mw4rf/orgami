package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code ui.sidebar}.
 *
 * @param groups those that are shown, in their order, each once
 * @param notes how the notes are listed
 */
public record SidebarPreferences(List<Group> groups, NotesLayout notes) {
  public static final SidebarPreferences DEFAULTS =
      new SidebarPreferences(List.of(Group.values()), NotesLayout.TREE);

  public SidebarPreferences {
    groups = List.copyOf(groups);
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
    TAGS("tags");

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
}
