package orgami.store;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.List;

/** A list of globs; see {@link WorkspaceSettings} for their meaning. */
public final class PathPatterns {
  private final List<PathMatcher> matchers;

  /**
   * @throws IllegalArgumentException if a pattern is not a glob
   */
  public PathPatterns(List<String> globs) {
    matchers =
        globs.stream()
            .map(glob -> FileSystems.getDefault().getPathMatcher("glob:" + withOptional(glob)))
            .toList();
  }

  /** Tells whether a relative path matches one of the globs. */
  public boolean match(Path relative) {
    for (PathMatcher matcher : matchers) {
      if (matcher.matches(relative)) {
        return true;
      }
    }
    return false;
  }

  /**
   * For the JDK, a leading or inner {@code **}{@code /} stands for one directory at least. Makes it
   * optional, except inside braces, which cannot be nested.
   */
  private static String withOptional(String glob) {
    StringBuilder result = new StringBuilder();
    boolean braces = false;
    int at = 0;
    while (at < glob.length()) {
      if (!braces && glob.startsWith("**/", at) && (at == 0 || glob.charAt(at - 1) == '/')) {
        result.append("{**/,}");
        at += 3;
        continue;
      }
      char c = glob.charAt(at++);
      result.append(c);
      if (c == '\\' && at < glob.length()) {
        result.append(glob.charAt(at++));
      }
      braces = c == '{' || braces && c != '}';
    }
    return result.toString();
  }
}
