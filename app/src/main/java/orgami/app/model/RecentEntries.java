package orgami.app.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;

/**
 * The entries opened last since the application was started, the latest first. They are kept in
 * memory only. It may be used by several threads.
 */
public final class RecentEntries {
  /** How many are kept, as for the files. */
  public static final int REMEMBERED = KeptPlaces.REMEMBERED;

  private final AtomicReference<List<EntryInfo>> entries = new AtomicReference<>(List.of());

  /** Puts an entry that is opened before the others. */
  public void opened(EntryInfo entry) {
    entries.updateAndGet(before -> latest(Stream.concat(Stream.of(entry), before.stream())));
  }

  /**
   * Returns what the entries have become in the files as they are now, without those that are gone.
   * Not on the JavaFX Application Thread.
   */
  public List<EntryInfo> in(WorkspaceContent content) {
    List<EntryInfo> before = entries.get();
    List<Path> paths = before.stream().map(entry -> entry.file().path()).distinct().toList();
    List<FileOutline> files =
        paths.stream().map(content::outline).flatMap(Optional::stream).toList();
    EntryMatches matches = EntryMatches.between(before, files);
    List<EntryInfo> now = latest(before.stream().map(matches::now).flatMap(Optional::stream));
    // The next time they are looked for from here, unless another one was opened meanwhile.
    entries.compareAndSet(before, now);
    return now;
  }

  private static List<EntryInfo> latest(Stream<EntryInfo> all) {
    return all.distinct().limit(REMEMBERED).toList();
  }

  /** Describes the size only (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "RecentEntries[" + entries.get().size() + "]";
  }
}
