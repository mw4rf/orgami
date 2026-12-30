package orgami.store;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import orgami.store.FileStat.Type;

/**
 * All that is in a folder at some moment, whatever it is. Symbolic links are entries like others:
 * what they lead to is not looked at.
 *
 * @param entries by their paths from the folder, each directory before what is in it
 */
record FolderTree(SortedMap<Path, FileStat> entries) {
  static FolderTree of(FileOps ops, Path folder) throws FileOpsException {
    SortedMap<Path, FileStat> entries = new TreeMap<>();
    Deque<Path> open = new ArrayDeque<>(List.of(folder));
    while (!open.isEmpty()) {
      for (Path path : ops.list(open.pop())) {
        FileStat stat = ops.stat(path);
        entries.put(folder.relativize(path), stat);
        if (stat.type() == Type.DIRECTORY) {
          open.push(path);
        }
      }
    }
    return new FolderTree(entries);
  }

  /** What is in the folder and is no directory. */
  List<Path> files() {
    return entries.entrySet().stream()
        .filter(entry -> entry.getValue().type() != Type.DIRECTORY)
        .map(SortedMap.Entry::getKey)
        .toList();
  }

  /** From the last to the first, so that a directory comes after what is in it. */
  List<Path> inwardsFirst() {
    return new ArrayList<>(entries.keySet()).reversed();
  }

  /**
   * Tells whether nothing was added, removed or written since. The time and the size of a directory
   * are its own affair.
   */
  boolean looksLike(FolderTree other) {
    return entries.keySet().equals(other.entries.keySet())
        && entries.entrySet().stream()
            .allMatch(entry -> {
              FileStat stat = entry.getValue();
              FileStat now = other.entries.get(entry.getKey());
              return stat.type() == Type.DIRECTORY
                  ? now.type() == Type.DIRECTORY
                  : stat.equals(now);
            });
  }

  /** Without the names. */
  @Override
  public String toString() {
    return "FolderTree[" + entries.size() + "]";
  }
}
