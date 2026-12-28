package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code refile}: where an entry can be moved.
 *
 * @param targets empty for the top-level headings of the entry's own file, as Org does
 */
public record RefilePreferences(List<Target> targets) {
  public static final RefilePreferences DEFAULTS = new RefilePreferences(List.of());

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
}
