package orgami.store;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The files of a workspace as they were last loaded, archives included. Immutable. Two successive
 * snapshots share the {@link FileSnapshot} of every file that was not loaded again.
 */
public final class WorkspaceSnapshot {
  static final WorkspaceSnapshot EMPTY = new WorkspaceSnapshot(new TreeMap<>(), List.of());

  private final SortedMap<Path, FileSnapshot> files;
  private final List<ScanProblem> problems;

  WorkspaceSnapshot(SortedMap<Path, FileSnapshot> files, List<ScanProblem> problems) {
    this.files = Collections.unmodifiableSortedMap(new TreeMap<>(files));
    this.problems = List.copyOf(problems);
  }

  /** Every file by its {@link FileSnapshot#path}, in path order. */
  public SortedMap<Path, FileSnapshot> files() {
    return files;
  }

  public Optional<FileSnapshot> file(Path path) {
    return Optional.ofNullable(files.get(path));
  }

  /** The places where files may be missing from this snapshot, or out of date. */
  public List<ScanProblem> problems() {
    return problems;
  }

  /** Returns this snapshot with these files in place of those of the same path. */
  WorkspaceSnapshot with(Collection<FileSnapshot> changed) {
    if (changed.isEmpty()) {
      return this;
    }
    return with(List.of(), changed);
  }

  /** Returns this snapshot without some paths, then with these files. */
  WorkspaceSnapshot with(Collection<Path> gone, Collection<FileSnapshot> come) {
    SortedMap<Path, FileSnapshot> all = new TreeMap<>(files);
    all.keySet().removeAll(gone);
    for (FileSnapshot file : come) {
      // A map keeps the key it has: on Windows, that may be the name in other letters.
      all.remove(file.path());
      all.put(file.path(), file);
    }
    return new WorkspaceSnapshot(all, problems);
  }

  /** Tells whether nothing differs but what the file system says of files with the same content. */
  boolean showsSameAs(WorkspaceSnapshot other) {
    return problems.equals(other.problems)
        && files.keySet().equals(other.files.keySet())
        && files.values().stream().allMatch(file -> file.showsSameAs(other.files.get(file.path())));
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "WorkspaceSnapshot[files=" + files.size() + ", problems=" + problems.size() + "]";
  }
}
