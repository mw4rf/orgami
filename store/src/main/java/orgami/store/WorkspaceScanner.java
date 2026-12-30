package orgami.store;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Finds the files of a workspace, without reading them.
 *
 * <p>Symbolic links are followed, to files and to directories. Each real directory is visited once
 * and each real file is found once, so that a cycle ends and no file is loaded under two names. The
 * name without link wins; among links, the first one in the order of the roots and names.
 */
final class WorkspaceScanner {
  /**
   * What a scan found.
   *
   * @param files the description of the real file, links resolved, by path under a root
   * @param names the path in the workspace, there or not, of what is also reached by another name:
   *     a symbolic link in the workspace, or the real path of a root or of a folder outside
   */
  record Scan(SortedMap<Path, FileStat> files, List<ScanProblem> problems, Map<Path, Path> names) {}

  /** A directory to visit, by the path it is reached by. */
  private record Place(Path root, Path path) {}

  /** A directory to visit, and where it is with its links resolved. */
  private record Visit(Path path, Path real) {}

  private final FileOps ops;
  private final List<Path> roots;
  private final PathPatterns include;
  private final PathPatterns exclude;
  private final PathPatterns archives;

  WorkspaceScanner(FileOps ops, WorkspaceSettings settings) {
    this.ops = ops;
    this.roots = settings.roots();
    this.include = new PathPatterns(settings.include());
    this.exclude = new PathPatterns(settings.exclude());
    this.archives = new PathPatterns(settings.archives());
  }

  Scan scan() {
    return new Run().scan();
  }

  /** Tells whether a scan would take a file of this path, if there is one. Nothing is looked up. */
  boolean takes(Path file) {
    return file.isAbsolute() && roots.stream().anyMatch(root -> takes(root, file));
  }

  /** Tells whether a scan would look into a directory of this path, below a root. */
  boolean takesFolder(Path folder) {
    return folder.isAbsolute()
        && roots.stream()
            .anyMatch(root ->
                folder.startsWith(root)
                    && !folder.equals(root)
                    && folder.equals(folder.normalize())
                    && !isExcluded(root.relativize(folder))
                    && !LockFiles.isLock(folder));
  }

  /** Tells whether a path below a root, or a directory above it, is left out. */
  private boolean isExcluded(Path relative) {
    for (int length = 1; length <= relative.getNameCount(); length++) {
      Path part = relative.subpath(0, length);
      if (exclude.match(part) || TempFileName.matches(part)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Tells whether a file is one that a scan would take, by the path given or by the real one, under
   * a root as it is configured or where it really is. A name of the workspace may lead elsewhere
   * through a link, and the folder of the workspace may be reached by a name that is not a root.
   *
   * <p>A file of a folder that is in the workspace only through a link inside it is not recognised
   * if neither path goes through that link.
   *
   * @param real the same file, links above it resolved
   */
  boolean takesByAnyName(Path given, Path real) throws FileOpsException {
    if (takes(given) || takes(real)) {
      return true;
    }
    for (Path root : roots) {
      Path realRoot;
      try {
        realRoot = ops.realPath(root);
      } catch (FileOpsException e) {
        if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
          continue;
        }
        throw e;
      }
      if (takes(realRoot, given) || takes(realRoot, real)) {
        return true;
      }
    }
    return false;
  }

  private boolean takes(Path root, Path file) {
    if (!file.startsWith(root) || file.equals(root) || !file.equals(file.normalize())) {
      return false;
    }
    Path relative = root.relativize(file);
    return !isExcluded(relative)
        && !LockFiles.isLock(file)
        && (include.match(relative) || archives.match(relative));
  }

  private final class Run {
    private final SortedMap<Path, FileStat> files = new TreeMap<>();
    private final List<ScanProblem> problems = new ArrayList<>();
    private final Set<Path> realRoots = new HashSet<>();
    private final Set<Path> visited = new HashSet<>();
    private final Set<Path> realFiles = new HashSet<>();
    private final Deque<Place> links = new ArrayDeque<>();

    /** The path that each tree is visited by, by its real one. */
    private final Map<Path, Path> tops = new HashMap<>();

    /** Where the links lead. */
    private final Map<Path, Path> targets = new HashMap<>();

    private Scan scan() {
      List<Place> found = new ArrayList<>();
      for (Path root : roots) {
        try {
          realRoots.add(ops.realPath(root));
          found.add(new Place(root, root));
        } catch (FileOpsException e) {
          problems.add(
              new ScanProblem(
                  root,
                  e.kind() == FileOpsException.Kind.NOT_FOUND
                      ? ScanProblem.Kind.MISSING_ROOT
                      : ScanProblem.Kind.UNREADABLE,
                  e.getMessage()));
        }
      }
      for (Place root : found) {
        attempt(root.path(), () -> visitTree(root, ops.realPath(root.path())));
      }
      // After every directory reached without a link, so that names without link win.
      while (!links.isEmpty()) {
        Place link = links.remove();
        attempt(link.path(), () -> follow(link));
      }
      return new Scan(files, List.copyOf(problems), names());
    }

    private Map<Path, Path> names() {
      Map<Path, Path> names = new HashMap<>(tops);
      targets.forEach((link, real) ->
          tops.keySet().stream()
              .filter(real::startsWith)
              .max(Comparator.comparingInt(Path::getNameCount))
              .map(top -> tops.get(top).resolve(top.relativize(real)))
              .ifPresent(place -> names.put(link, place)));
      names.entrySet().removeIf(name -> name.getKey().equals(name.getValue()));
      return names;
    }

    private void visitTree(Place top, Path realTop) {
      if (!visited.contains(realTop)) {
        tops.putIfAbsent(realTop, top.path());
      }
      Deque<Visit> open = new ArrayDeque<>();
      open.push(new Visit(top.path(), realTop));
      while (!open.isEmpty()) {
        Visit directory = open.pop();
        if (!visited.add(directory.real())) {
          continue;
        }
        attempt(
            directory.path(),
            () -> {
              for (Path path : ops.list(directory.path())) {
                Place place = new Place(top.root(), path);
                Path real = directory.real().resolve(path.getFileName());
                if (!isExcluded(place)) {
                  attempt(path, () -> visitName(place, real, open));
                }
              }
            });
      }
    }

    private void visitName(Place place, Path real, Deque<Visit> open) throws FileOpsException {
      FileStat stat = ops.stat(place.path());
      switch (stat.type()) {
        case FILE -> addFile(place, real, stat);
        case DIRECTORY -> open.push(new Visit(place.path(), real));
        case SYMBOLIC_LINK -> links.add(place);
        case OTHER -> {}
      }
    }

    private boolean isExcluded(Place place) {
      return exclude.match(place.root().relativize(place.path()))
          || TempFileName.matches(place.path())
          || LockFiles.isLock(place.path());
    }

    private void addFile(Place place, Path real, FileStat stat) {
      Path relative = place.root().relativize(place.path());
      if ((include.match(relative) || archives.match(relative)) && realFiles.add(real)) {
        files.put(place.path(), stat);
      }
    }

    private void follow(Place link) throws FileOpsException {
      Path real = ops.realPath(link.path());
      FileStat stat = ops.stat(real);
      targets.put(link.path(), real);
      if (stat.type() == FileStat.Type.FILE) {
        addFile(link, real, stat);
      } else if (stat.type() == FileStat.Type.DIRECTORY && !visited.contains(real)) {
        // It would bring in everything beside the root, a home directory for example.
        if (realRoots.stream().anyMatch(root -> root.startsWith(real))) {
          problems.add(
              new ScanProblem(link.path(), ScanProblem.Kind.LINK_TO_PARENT, "leads to " + real));
        } else {
          visitTree(link, real);
        }
      }
    }

    private interface Step {
      void run() throws FileOpsException;
    }

    /** What is gone, or never was, is no problem. */
    private void attempt(Path path, Step step) {
      try {
        step.run();
      } catch (FileOpsException e) {
        if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
          problems.add(new ScanProblem(path, ScanProblem.Kind.UNREADABLE, e.getMessage()));
        }
      }
    }
  }
}
