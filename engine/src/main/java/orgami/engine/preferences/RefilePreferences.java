package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code refile}: where an entry can be moved.
 *
 * @param targets empty for the top-level headings of the entry's own file, as Org does
 * @param position as {@code org-reverse-note-order}: where it goes among those of its new parent
 * @param showPath as {@code org-refile-use-outline-path}: what the list of headings says of each
 * @param recentCount how many of the headings chosen last come first in the list
 * @param doneHeadings whether headings that are done are in the list
 * @param rememberRecent whether the headings chosen last are still known at the next start
 */
public record RefilePreferences(
    List<Target> targets,
    Position position,
    ShownPath showPath,
    int recentCount,
    boolean doneHeadings,
    boolean rememberRecent) {
  /** The largest {@code recentCount}. */
  public static final int MOST_RECENT = 20;

  public static final RefilePreferences DEFAULTS =
      new RefilePreferences(
          List.of(), Position.LAST_CHILD, ShownPath.FILE_AND_PATH, 6, true, false);

  public RefilePreferences {
    targets = List.copyOf(targets);
  }

  /**
   * A set of headings.
   *
   * @param maxLevel the deepest level offered, at least 1
   */
  public record Target(Scope scope, int maxLevel) {}

  /** The files whose headings are offered. */
  public enum Scope implements PreferenceWord {
    WORKSPACE("workspace");

    private final String word;

    Scope(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where an entry goes among those of its new parent. */
  public enum Position implements PreferenceWord {
    LAST_CHILD("last-child"),
    FIRST_CHILD("first-child");

    private final String word;

    Position(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What the list of headings says of each. */
  public enum ShownPath implements PreferenceWord {
    /** Its file and its titles, from the top level down. */
    FILE_AND_PATH("file-and-path"),
    /** Its titles, from the top level down. */
    PATH("path"),
    /** Its own title only. */
    TITLE("title");

    private final String word;

    ShownPath(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
