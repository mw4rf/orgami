package orgami.engine.index;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Stream;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.OrgCharacters;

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

  /**
   * Returns what has an identifier for its property, which is compared as written; more than one if
   * duplicated. Where a link leads, {@link #linkedBy} says.
   */
  public List<IdHolder> withId(String id) {
    return files.values().stream()
        .flatMap(file -> file.ids().getOrDefault(id, List.of()).stream())
        .toList();
  }

  /**
   * Returns what an {@code id:} link leads to: nothing, one, or several among which it cannot
   * choose. This alone says what a duplicate is, for the links and for {@link #duplicateIds}.
   *
   * <p>As in Org, letter case tells files apart, but not what is in one file; an identifier that no
   * file has as written is looked for in the file of the link only (oracle {@code links/ids}).
   * Where Org takes the first of several, which one that is depends on the session.
   *
   * @param from the file that has the link
   */
  public List<IdHolder> linkedBy(Path from, String id) {
    String key = OrgCharacters.foldCase(id);
    List<IdHolder> exact =
        each(
            files.values().stream()
                .flatMap(file -> file.linkIds().getOrDefault(key, List.of()).stream())
                .filter(holder -> holder.id().equals(id)));
    if (exact.size() > 1) {
      return exact;
    }
    Path one = exact.isEmpty() ? from : exact.getFirst().file();
    return file(one)
        .map(file -> each(file.linkIds().getOrDefault(key, List.of()).stream()))
        .orElse(List.of());
  }

  /** Leaves one line of those that an entry or a file has. */
  private static List<IdHolder> each(Stream<IdHolder> lines) {
    record Place(Path file, Optional<EntryInfo> entry) {}

    Set<Place> known = new HashSet<>();
    return lines.filter(line -> known.add(new Place(line.file(), line.entry()))).toList();
  }

  /** Returns what a link cannot tell from something else, by {@link #linkedBy}. */
  public List<IdHolder> duplicateIds() {
    // Only what is alike but for the letter case can be a duplicate, and that is seldom.
    Set<String> seen = new HashSet<>();
    Set<String> alike = new HashSet<>();
    for (FileIndex file : files.values()) {
      file.linkIds()
          .forEach((key, holders) -> {
            if (!seen.add(key) || holders.size() > 1) {
              alike.add(key);
            }
          });
    }
    Set<IdHolder> all = new HashSet<>();
    for (FileIndex file : files.values()) {
      for (String key : alike) {
        for (IdHolder holder : file.linkIds().getOrDefault(key, List.of())) {
          List<IdHolder> found = linkedBy(holder.file(), holder.id());
          if (found.size() > 1) {
            all.addAll(found);
          }
        }
      }
    }
    return all.stream()
        .sorted(
            Comparator.comparing((IdHolder holder) -> holder.file().toString())
                .thenComparing(holder -> holder.span().start()))
        .toList();
  }

  /** Returns the entries that have a key; the name of a property is in upper case. */
  public List<EntryInfo> entries(Facet facet, String key) {
    return files.values().stream()
        .flatMap(file -> file.entries(facet).getOrDefault(key, List.of()).stream())
        .toList();
  }

  /**
   * Returns the inactive timestamps that name a day, those before the first headline of a file
   * included. Archived and commented entries are not left out.
   */
  public List<NamedDay> naming(LocalDate day) {
    return files.values().stream().flatMap(file -> file.naming(day).stream()).toList();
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
