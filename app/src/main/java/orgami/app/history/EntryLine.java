package orgami.app.history;

import java.nio.file.Path;
import java.util.List;
import orgami.engine.history.EntryEvent;
import orgami.engine.history.Version;

/**
 * What one version did to an entry. No {@code toString} shows a title or a path.
 *
 * @param version the version; {@code VersionId.Now} for what is in no commit yet
 * @param note the note that has this version among its own, which is another one before the entry
 *     came from there; it may not be in the files any more
 * @param sight finds the entry in the text of the version
 * @param events what happened, in the order of the history; never empty
 */
public record EntryLine(
    Version version, Path note, Sight.Entry sight, List<EntryEvent.What> events) {
  public EntryLine {
    events = List.copyOf(events);
  }

  @Override
  public String toString() {
    return "EntryLine[" + version.id() + ", " + events.size() + "]";
  }
}
