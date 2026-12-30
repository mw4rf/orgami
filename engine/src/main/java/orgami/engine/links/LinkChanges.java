package orgami.engine.links;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.links.MovedPaths.Kind;
import orgami.engine.links.MovedPaths.Lost;
import orgami.engine.links.Resolution.Found;
import orgami.engine.operations.ChangePaths;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.SourceText;
import orgami.store.WriteRequest;

/**
 * What must change in the files of a workspace when one of them, or a folder, gets another path, so
 * that every link leads where it led. Links by identifier need nothing. Immutable, and a pure
 * function of the resolver and the move; making it reads every file, so not on the thread of the
 * interface.
 */
public final class LinkChanges {
  /** Why a path is left as it is, although it leads elsewhere after the move. */
  public enum Reason {
    /** The file cannot be written, or is an archive. */
    READ_ONLY,
    /** A line {@code #+LINK:} says a part of the path. */
    ABBREVIATED,
    /** A line {@code #+INCLUDE:} or {@code #+SETUPFILE:}, which orgami does not read. */
    INCLUDED,
    /** No link can have the new path. */
    NOT_WRITABLE
  }

  /** What changes in a file: links, and archive locations. */
  public record Changed(int links, int locations) {
    private Changed plus(Kind kind) {
      return kind == Kind.LINK
          ? new Changed(links + 1, locations)
          : new Changed(links, locations + 1);
    }
  }

  private final LinkResolver resolver;
  private final FileMove move;
  private final MovedPaths paths;
  private final SortedMap<Path, Changed> changed;
  private final SortedMap<Path, Map<Reason, Integer>> left;

  private LinkChanges(
      LinkResolver resolver,
      FileMove move,
      MovedPaths paths,
      SortedMap<Path, Changed> changed,
      SortedMap<Path, Map<Reason, Integer>> left) {
    this.resolver = resolver;
    this.move = move;
    this.paths = paths;
    this.changed = Collections.unmodifiableSortedMap(changed);
    this.left = Collections.unmodifiableSortedMap(left);
  }

  /**
   * @param resolver of the workspace before the move
   * @param isWritable tells the files that can be changed
   */
  public static LinkChanges of(LinkResolver resolver, FileMove move, Predicate<Path> isWritable) {
    MovedPaths paths = new MovedPaths(resolver, move, Optional.empty());
    SortedMap<Path, Changed> changed = new TreeMap<>();
    SortedMap<Path, Map<Reason, Integer>> left = new TreeMap<>();
    for (FileIndex index : resolver.index().workspace().files()) {
      Path file = index.outline().file().path();
      for (Lost lost : paths.lost(index.outline())) {
        Optional<Reason> reason =
            lost.kind() == Kind.INCLUDED
                ? Optional.of(Reason.INCLUDED)
                : lost.isAbbreviated()
                    ? Optional.of(Reason.ABBREVIATED)
                    : !isWritable.test(file)
                        ? Optional.of(Reason.READ_ONLY)
                        : lost.change().isEmpty()
                            ? Optional.of(Reason.NOT_WRITABLE)
                            : Optional.empty();
        if (reason.isPresent()) {
          left.computeIfAbsent(file, _ -> new EnumMap<>(Reason.class))
              .merge(reason.get(), 1, Integer::sum);
        } else {
          changed.put(file, changed.getOrDefault(file, new Changed(0, 0)).plus(lost.kind()));
        }
      }
    }
    left.replaceAll((_, reasons) -> Collections.unmodifiableMap(reasons));
    return new LinkChanges(resolver, move, paths, changed, left);
  }

  /**
   * Returns how many links of the other files lead to a file, or into it, or to what is in a
   * folder.
   */
  public static SortedMap<Path, Integer> leadingTo(LinkResolver resolver, Path gone) {
    SortedMap<Path, Integer> found = new TreeMap<>();
    for (FileIndex index : resolver.index().workspace().files()) {
      Path from = index.outline().file().path();
      if (from.startsWith(gone)) {
        continue;
      }
      SourceText source = index.outline().file().document().source();
      for (FoundLink link : FoundLink.all(index.outline())) {
        boolean leads =
            resolver.resolve(link) instanceof Found place
                ? place.file().startsWith(gone)
                : resolver
                    .named(from, source, link.link())
                    .filter(named -> named.file().startsWith(gone))
                    .isPresent();
        if (leads) {
          found.merge(from, 1, Integer::sum);
        }
      }
    }
    return Collections.unmodifiableSortedMap(found);
  }

  /** Returns what changes, by the present path of the file. */
  public SortedMap<Path, Changed> changed() {
    return changed;
  }

  /** Returns what is left as it is, by the present path of the file. */
  public SortedMap<Path, Map<Reason, Integer>> left() {
    return left;
  }

  /** Returns whether no path leads elsewhere after the move. */
  public boolean isEmpty() {
    return changed.isEmpty() && left.isEmpty();
  }

  /** Returns the changes, each planned again on the file as it is when it is written. */
  public List<WriteRequest> writes(OperationRequests requests) {
    return writes(changed.keySet(), paths, requests);
  }

  /** Does the same, and gives the file that moves another title, if {@link #title} finds it. */
  public List<WriteRequest> writes(OperationRequests requests, String title) {
    SortedSet<Path> files = new TreeSet<>(changed.keySet());
    files.add(move.from());
    return writes(files, new MovedPaths(resolver, move, Optional.of(title)), requests);
  }

  private static List<WriteRequest> writes(
      Collection<Path> files, MovedPaths paths, OperationRequests requests) {
    return files.stream().map(file -> requests.onFile(new ChangePaths(paths), file)).toList();
  }

  /** Returns the title of a file that can be given another one: on one line, without links. */
  public static Optional<String> title(FileOutline file) {
    return MovedPaths.titlePlace(file).map(file.file().document().source()::text);
  }

  /** Returns what finds the paths of a file that change. */
  public ChangePaths.Finder finder() {
    return paths;
  }

  /** Describes the sizes only: names of files never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkChanges[changed=" + changed.size() + ", left=" + left.size() + "]";
  }
}
