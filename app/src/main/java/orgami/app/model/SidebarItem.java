package orgami.app.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.app.model.CalendarLines.Group;
import orgami.engine.notes.NoteTree;
import orgami.engine.preferences.SidebarPreferences;

/**
 * A line of the sidebar with those under it. Immutable.
 *
 * @param count empty if there is nothing to count
 * @param selectionKey what is typed to choose a view, if it has a key
 * @param openAtFirst whether the lines under it are shown until the user closes it
 */
public record SidebarItem(
    Key key,
    String label,
    String count,
    Optional<String> selectionKey,
    boolean openAtFirst,
    List<SidebarItem> children) {
  public SidebarItem {
    children = List.copyOf(children);
  }

  SidebarItem(Key key, String label, String count) {
    this(key, label, count, Optional.empty());
  }

  SidebarItem(Key key, String label, String count, Optional<String> selectionKey) {
    this(key, label, count, selectionKey, false, List.of());
  }

  SidebarItem(
      Key key, String label, String count, boolean openAtFirst, List<SidebarItem> children) {
    this(key, label, count, Optional.empty(), openAtFirst, children);
  }

  /** What a line stands for; it is the same in the next state of the files. */
  public sealed interface Key {
    /** Returns a text that no other key has, to remember which groups are closed. */
    default String id() {
      return switch (this) {
        case Section section -> "section:" + section.name();
        case View(String name) -> "view:" + name;
        case Area(String name) -> "area:" + name;
        case Directory(Path path) -> "directory:" + path;
        case OrgFile(Path path, _) -> "file:" + path;
        case Note(Path path) -> "note:" + path;
        case NoteFolder(Path path) -> "notes:" + path;
        case NotesOf(NoteTree.Length length) -> "notes-of:" + length.name();
        case BadFolder(Path path, Section section) ->
            (section == Section.NOTES ? "notes-folder:" : "folder:") + path;
        case Pinned(KeptPlaces.Place place) -> "pinned:" + place.file();
        case Recent(KeptPlaces.Place place) -> "recent:" + place.file();
        case Category(String name) -> "category:" + name;
        case Tag(String name, List<String> parents) ->
            "tag:" + String.join("/", parents) + (parents.isEmpty() ? "" : "/") + name;
        // It goes into the state of the window, which has no name of a calendar.
        case CalendarSource(Group group) -> "calendars:" + group.name();
        case CalendarAccount(Group group, int nth) ->
            "calendar-account:" + group.name() + ":" + nth;
        case Calendar(CalendarLines.Id id) ->
            "calendar:" + id.group().name() + ":" + id.nth() + ":" + id.calendar().hashCode();
        case CalendarAsk(Group group) -> "calendar-ask:" + group.name();
        case CalendarHelp(Group group) -> "calendar-help:" + group.name();
      };
    }
  }

  /** A title. */
  public enum Section implements Key {
    VIEWS,
    PINNED,
    RECENT,
    FILES,
    NOTES,
    CATEGORIES,
    TAGS,
    CALENDARS;

    static Section of(SidebarPreferences.Group group) {
      return switch (group) {
        case VIEWS -> VIEWS;
        case PINNED -> PINNED;
        case RECENT -> RECENT;
        case FILES -> FILES;
        case NOTES -> NOTES;
        case CATEGORIES -> CATEGORIES;
        case TAGS -> TAGS;
        case CALENDARS -> CALENDARS;
      };
    }
  }

  public record View(String name) implements Key {}

  /** An area of the preferences. */
  public record Area(String name) implements Key {}

  public record Directory(Path path) implements Key {}

  /**
   * @param writable whether the application may write to it
   */
  public record OrgFile(Path path, boolean writable) implements Key {}

  /** A file of the folders for notes, by its title. */
  public record Note(Path path) implements Key {}

  /** A folder of notes, or one in it. It is not the {@link Directory} of the files. */
  public record NoteFolder(Path path) implements Key {}

  /** The notes of days, or of weeks, months or years. */
  public record NotesOf(NoteTree.Length length) implements Key {}

  /**
   * A folder of the workspace that could not be looked into.
   *
   * @param section where it is said
   */
  public record BadFolder(Path path, Section section) implements Key {}

  /** A file that the user has pinned. */
  public record Pinned(KeptPlaces.Place place) implements Key {}

  /** A file opened lately. */
  public record Recent(KeptPlaces.Place place) implements Key {}

  public record Category(String name) implements Key {}

  /**
   * A tag. One that belongs to several groups has a line under each.
   *
   * @param parents the groups that the line is under, the outermost first
   */
  public record Tag(String name, List<String> parents) implements Key {
    public Tag {
      parents = List.copyOf(parents);
    }

    /** Makes the key that stands for the tag wherever it is. */
    public Tag(String name) {
      this(name, List.of());
    }
  }

  /** A source of other calendars. */
  public record CalendarSource(Group group) implements Key {}

  /** The name of an account over its calendars. */
  public record CalendarAccount(Group group, int nth) implements Key {}

  /** One of the other calendars, which the line shows or hides. */
  public record Calendar(CalendarLines.Id which) implements Key {}

  /** Has the system ask for the access to a source. */
  public record CalendarAsk(Group group) implements Key {}

  /** Says where the user allows a source that is refused. */
  public record CalendarHelp(Group group) implements Key {}

  /** Describes the kind only: names come from the files (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "SidebarItem[" + key.getClass().getSimpleName() + ", " + children.size() + "]";
  }
}
