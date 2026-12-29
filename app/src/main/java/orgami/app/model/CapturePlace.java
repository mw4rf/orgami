package orgami.app.model;

import java.nio.file.Path;
import java.util.List;

/**
 * A file, or a heading of it, where the user has put a new entry and may put another one. A value;
 * the state of the window keeps the last ones.
 *
 * @param file absolute path
 * @param titles from the top level down to the heading; empty for the file itself
 */
public record CapturePlace(Path file, List<String> titles) {
  /** How many the window remembers. */
  public static final int REMEMBERED = 6;

  public CapturePlace {
    titles = List.copyOf(titles);
  }

  /** Describes nothing of the content (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CapturePlace[titles=" + titles.size() + "]";
  }
}
