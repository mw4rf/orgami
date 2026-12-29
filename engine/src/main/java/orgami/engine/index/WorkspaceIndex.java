package orgami.engine.index;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import orgami.engine.settings.OrgFile;

/**
 * The indices of a set of files. Immutable.
 *
 * <p>It is the set of the {@link FileIndex} of each file, asked one after the other: replacing the
 * contribution of a file touches no other, and an index changed step by step cannot differ from one
 * made at once. A look-up by key costs one access to a table per file. The methods that return
 * every key, or every duplicate, go through all of them: not for the thread of the interface.
 *
 * <p>Results are in the order of the paths, then of the text.
 */
public final class WorkspaceIndex {
  public static final WorkspaceIndex EMPTY = new WorkspaceIndex(sorted(Map.of()));

  private final SortedMap<Path, FileIndex> files;

  private WorkspaceIndex(SortedMap<Path, FileIndex> files) {
    this.files = files;
  }

  /** Makes an index of files; of two with the same path the last one counts. */
  public static WorkspaceIndex of(Collection<FileIndex> files) {
    SortedMap<Path, FileIndex> all = sorted(Map.of());
    files.forEach(file -> all.put(file.outline().file().path(), file));
    return new WorkspaceIndex(all);
  }

  /** Makes an index of files on the threads of an executor, one task per file. */
  public static CompletableFuture<WorkspaceIndex> build(
      Collection<OrgFile> files, Executor executor) {
    List<CompletableFuture<FileIndex>> parts =
        files.stream()
            .map(file -> CompletableFuture.supplyAsync(() -> FileIndex.of(file), executor))
            .toList();
    return CompletableFuture.allOf(parts.toArray(CompletableFuture<?>[]::new))
        .thenApplyAsync(_ -> of(parts.stream().map(CompletableFuture::join).toList()), executor);
  }

  /** Returns this index with a file added, or replaced if there is one with the same path. */
  public WorkspaceIndex with(FileIndex file) {
    SortedMap<Path, FileIndex> changed = sorted(files);
    changed.put(file.outline().file().path(), file);
    return new WorkspaceIndex(changed);
  }

  /** Returns this index without a file. */
  public WorkspaceIndex without(Path path) {
    SortedMap<Path, FileIndex> changed = sorted(files);
    changed.remove(path);
    return new WorkspaceIndex(changed);
  }

  /** Returns the contribution of each file. */
  public Collection<FileIndex> files() {
    return Collections.unmodifiableCollection(files.values());
  }

  public Optional<FileIndex> file(Path path) {
    return Optional.ofNullable(files.get(path));
  }

  /** Returns what has an identifier, which is compared as written; more than one if duplicated. */
  public List<IdHolder> withId(String id) {
    return files.values().stream()
        .flatMap(file -> file.ids().getOrDefault(id, List.of()).stream())
        .toList();
  }

  /**
   * Returns what an {@code id:} link leads to, the first one if the identifier is duplicated. As in
   * Org, what follows {@code ::} is a search option, unless only the whole target is an identifier.
   *
   * @param target what follows {@code id:}
   */
  public Optional<IdHolder> resolve(String target) {
    return withId(IdLink.withoutOption(target)).stream()
        .findFirst()
        .or(() -> withId(target).stream().findFirst());
  }

  /** Returns the links that lead to what has an identifier. */
  public List<IdLink> backlinks(String id) {
    boolean whole =
        !IdLink.withoutOption(id).equals(id) && withId(IdLink.withoutOption(id)).isEmpty();
    return files.values().stream()
        .flatMap(file -> (whole ? file.linksWithOption(id) : file.linksTo(id)).stream())
        .toList();
  }

  /** Returns the identifiers that several entries or files have, sorted. */
  public SortedMap<String, List<IdHolder>> duplicateIds() {
    SortedMap<String, List<IdHolder>> all = new TreeMap<>();
    for (FileIndex file : files.values()) {
      file.ids().forEach((id, holders) -> all.merge(id, holders, WorkspaceIndex::joined));
    }
    all.values().removeIf(holders -> holders.size() < 2);
    return Collections.unmodifiableSortedMap(all);
  }

  /** Returns the entries that have a key; the name of a property is in upper case. */
  public List<EntryInfo> entries(Facet facet, String key) {
    return files.values().stream()
        .flatMap(file -> file.entries(facet).getOrDefault(key, List.of()).stream())
        .toList();
  }

  /** Returns every key, sorted, with the number of entries that have it. */
  public SortedMap<String, Integer> counts(Facet facet) {
    SortedMap<String, Integer> counts = new TreeMap<>();
    for (FileIndex file : files.values()) {
      file.entries(facet)
          .forEach((key, entries) -> counts.merge(key, entries.size(), Integer::sum));
    }
    return Collections.unmodifiableSortedMap(counts);
  }

  private static <T> List<T> joined(List<T> first, List<T> second) {
    List<T> all = new ArrayList<>(first);
    all.addAll(second);
    return Collections.unmodifiableList(all);
  }

  /** The order of the paths themselves depends on the system. */
  private static SortedMap<Path, FileIndex> sorted(Map<Path, FileIndex> files) {
    SortedMap<Path, FileIndex> sorted = new TreeMap<>(Comparator.comparing(Path::toString));
    sorted.putAll(files);
    return sorted;
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "WorkspaceIndex[files=" + files.size() + "]";
  }
}
