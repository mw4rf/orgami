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
import orgami.orgcore.inline.Link;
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
    /** A line {@code #+LINK:} says a part of the path, or has the link itself. */
    ABBREVIATED,
    /** A line {@code #+INCLUDE:} or {@code #+SETUPFILE:}, which orgami does not read. */
    INCLUDED,
    /** No link can have the new path, or not in this place. */
    NOT_WRITABLE,
    /**
     * The new path would change code in a line, a formula, a call, a snippet or a citation, or make
     * one.
     */
    IN_CODE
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
  private final OtherNames names;
  private final FileMove move;
  private final MovedPaths paths;
  private final SortedMap<Path, Changed> changed;
  private final SortedMap<Path, Map<Reason, Integer>> left;

  private LinkChanges(
      LinkResolver resolver,
      OtherNames names,
      FileMove move,
      MovedPaths paths,
      SortedMap<Path, Changed> changed,
      SortedMap<Path, Map<Reason, Integer>> left) {
    this.resolver = resolver;
    this.names = names;
    this.move = move;
    this.paths = paths;
    this.changed = Collections.unmodifiableSortedMap(changed);
    this.left = Collections.unmodifiableSortedMap(left);
  }

  /**
   * @param resolver of the workspace before the move
   * @param names what leads to places of the workspace by a symbolic link
   * @param isWritable tells the files that can be changed
   */
  public static LinkChanges of(
      LinkResolver resolver, OtherNames names, FileMove move, Predicate<Path> isWritable) {
    MovedPaths paths = new MovedPaths(resolver, names, move, Optional.empty());
    SortedMap<Path, Changed> changed = new TreeMap<>();
    SortedMap<Path, Map<Reason, Integer>> left = new TreeMap<>();
    for (FileIndex index : resolver.index().workspace().files()) {
      Path file = index.outline().file().path();
      for (Lost lost : paths.lost(index.outline())) {
        Optional<Reason> reason =
            isWritable.test(file) || lost.reason().filter(LinkChanges::isAnywhere).isPresent()
                ? lost.reason()
                : Optional.of(Reason.READ_ONLY);
        if (reason.isPresent()) {
          left.computeIfAbsent(file, _ -> new EnumMap<>(Reason.class))
              .merge(reason.get(), 1, Integer::sum);
        } else {
          changed.put(file, changed.getOrDefault(file, new Changed(0, 0)).plus(lost.kind()));
        }
      }
    }
    left.replaceAll((_, reasons) -> Collections.unmodifiableMap(reasons));
    return new LinkChanges(resolver, names, move, paths, changed, left);
  }

  /** Returns whether a reason is to be said also of a file that cannot be written. */
  private static boolean isAnywhere(Reason reason) {
    return reason == Reason.INCLUDED || reason == Reason.ABBREVIATED;
  }

  /**
   * Returns how many links of the other files lead to a file, or into it, or to what is in a
   * folder, wherever Emacs opens them.
   */
  public static SortedMap<Path, Integer> leadingTo(
      LinkResolver resolver, OtherNames names, Path gone) {
    SortedMap<Path, Integer> found = new TreeMap<>();
    for (FileIndex index : resolver.index().workspace().files()) {
      Path from = index.outline().file().path();
      if (from.startsWith(gone)) {
        continue;
      }
      SourceText source = index.outline().file().document().source();
      for (LinkPlace one : LinkPlace.all(index.outline())) {
        boolean leads =
            isResolved(one) && resolver.resolve(from, source, one.link()) instanceof Found place
                ? place.file().startsWith(gone)
                : resolver
                    .named(from, source, one)
                    .filter(named ->
                        names
                            .place(named.literal())
                            .map(resolver::meant)
                            .orElse(named.file())
                            .startsWith(gone))
                    .isPresent();
        if (leads) {
          found.merge(from, 1, Integer::sum);
        }
      }
    }
    return Collections.unmodifiableSortedMap(found);
  }

  /** Outside the text, only the identifiers are resolved: a search stays in the same file. */
  private static boolean isResolved(LinkPlace place) {
    return place.isObject() || place.link().kind() == Link.Kind.ID;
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
    return writes(files, new MovedPaths(resolver, names, move, Optional.of(title)), requests);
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
