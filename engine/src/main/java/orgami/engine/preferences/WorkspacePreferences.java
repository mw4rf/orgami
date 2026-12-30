package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code workspace}: the files orgami works on.
 *
 * @param roots directories scanned recursively, as written; a leading {@code ~} is not expanded
 * @param include glob patterns
 * @param exclude glob patterns
 * @param archives glob patterns of files loaded read-only (DEC-029)
 * @param maxFileSizeKb larger files are read-only
 * @param watch whether the system is asked to tell of changes, besides the look every two seconds
 *     (DEC-024)
 * @param areas optional grouping; without any, every file is an agenda file
 */
public record WorkspacePreferences(
    List<String> roots,
    List<String> include,
    List<String> exclude,
    List<String> archives,
    int maxFileSizeKb,
    boolean watch,
    List<Area> areas) {
  public static final WorkspacePreferences DEFAULTS =
      new WorkspacePreferences(
          List.of("~/org"),
          List.of("**/*.org"),
          List.of("**/.*"),
          List.of("**/*.org_archive"),
          4096,
          true,
          List.of());

  public WorkspacePreferences {
    roots = List.copyOf(roots);
    include = List.copyOf(include);
    exclude = List.copyOf(exclude);
    archives = List.copyOf(archives);
    areas = List.copyOf(areas);
  }

  /**
   * A named part of the workspace.
   *
   * @param paths glob patterns relative to a root
   * @param agenda whether its files contribute to the calendar and the lists
   */
  public record Area(String name, List<String> paths, boolean agenda) {
    public Area {
      paths = List.copyOf(paths);
    }
  }
}
