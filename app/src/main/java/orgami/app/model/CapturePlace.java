package orgami.app.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.CapturePreferences;

/**
 * A file, or a heading of it, where the user has put a new entry and may put another one. A value;
 * the state of the window keeps the last ones.
 *
 * @param file absolute path
 * @param titles from the top level down to the heading; empty for the file itself
 */
public record CapturePlace(Path file, List<String> titles) {
  /** How many the window remembers; the preferences may have fewer offered. */
  public static final int REMEMBERED = CapturePreferences.MOST_RECENT;

  public CapturePlace {
    titles = List.copyOf(titles);
  }

  /** Whether a file has the heading, by its titles as they are written. */
  public boolean isIn(Optional<FileOutline> outline) {
    return outline.stream()
        .flatMap(known -> known.entries().stream())
        .anyMatch(entry ->
            entry.outlinePath().size() + 1 == titles.size()
                && entry.title().equals(titles.getLast())
                && entry.outlinePath().equals(titles.subList(0, titles.size() - 1)));
  }

  /** Describes nothing of the content (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CapturePlace[titles=" + titles.size() + "]";
  }
}
