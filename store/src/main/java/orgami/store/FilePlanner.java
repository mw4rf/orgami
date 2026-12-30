package orgami.store;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import orgami.store.FileLoader.LoadResult;
import orgami.store.JournalRecord.What;
import orgami.store.WorkspaceScanner.Scan;
import orgami.store.WritePolicy.Answer;

/**
 * Decides whether a file or a folder may get another place, from what is on the disk now, by the
 * conditions of a write (plan/SAFETY.md §9). Changes nothing, so that a dry run goes exactly as far
 * as the operation before it starts.
 */
final class FilePlanner {
  /**
   * What is asked for, also by an undo.
   *
   * @param from the file or the folder; the one to make or to remove
   * @param to its new place; empty for the trash, and for a folder to make or to remove
   * @param seen what the files must hold, all of those of a folder; empty for whatever they hold
   * @param goesBack whether it takes something back to where it was, as an undo and a restoration
   *     do: only these take something out of the trash, or put it into a place of the trash that is
   *     there
   */
  record Wanted(
      String operation,
      What what,
      Path from,
      Optional<Path> to,
      Optional<Map<Path, Fingerprint>> seen,
      boolean overridesPolicy,
      boolean goesBack) {
    static Wanted of(FileOperation operation) {
      String name = operation.name();
      return switch (operation) {
        case FileOperation.MoveFile(Path file, Path to, Fingerprint seen, boolean overrides) ->
            new Wanted(
                name,
                What.FILE,
                file,
                Optional.of(to),
                Optional.of(Map.of(file, seen)),
                overrides,
                false);
        case FileOperation.MoveFolder(Path folder, Path to, var seen, boolean overrides) ->
            new Wanted(
                name, What.FOLDER, folder, Optional.of(to), Optional.of(seen), overrides, false);
        case FileOperation.CreateFolder(Path folder) ->
            new Wanted(
                name, What.NEW_FOLDER, folder, Optional.empty(), Optional.empty(), false, false);
        case FileOperation.TrashFile(Path file, Fingerprint seen, boolean overrides) ->
            new Wanted(
                name,
                What.FILE,
                file,
                Optional.empty(),
                Optional.of(Map.of(file, seen)),
                overrides,
                false);
        case FileOperation.RestoreFile(TrashedFile trashed) ->
            new Wanted(
                name,
                What.FILE,
                trashed.place(),
                Optional.of(trashed.file()),
                Optional.empty(),
                false,
                true);
      };
    }

    Wanted seeing(Map<Path, Fingerprint> contents) {
      return new Wanted(
          operation, what, from, to, Optional.of(Map.copyOf(contents)), overridesPolicy, goesBack);
    }

    /** Whether the file goes to the trash, to a place that is not made yet. */
    boolean trashes() {
      return what == What.FILE && to.isEmpty();
    }
  }

  /**
   * What may be done.
   *
   * @param realFrom with symbolic links resolved
   * @param realTo the same; empty where {@link Wanted#to} is
   * @param source the file as it was read, if it is one
   * @param files those of the workspace that go with it, by their present paths
   */
  record Plan(
      Wanted wanted,
      Path realFrom,
      Optional<Path> realTo,
      Optional<FileSnapshot> source,
      List<Path> files,
      List<WritePolicy.Reason> warnings) {}

  sealed interface Planned {
    record Ready(Plan plan) implements Planned {}

    /** It is there already. */
    record Nothing() implements Planned {}

    /**
     * @param file what is in the way
     */
    record Refused(Path file, List<Refusal> reasons) implements Planned {}
  }

  private static final class Ended extends Exception {
    private static final long serialVersionUID = 1L;
    private final transient Planned.Refused refused;

    Ended(Path file, List<? extends Refusal> reasons) {
      super(null, null, false, false);
      this.refused = new Planned.Refused(file, List.copyOf(reasons));
    }

    Ended(Path file, Refusal reason) {
      this(file, List.of(reason));
    }

    static Ended failed(Path file, FileOpsException e) {
      return new Ended(
          file, new Refusal.WriteFailed(Refusal.Step.LOCATE, e.getMessage(), Optional.empty()));
    }
  }

  private final Workspace workspace;
  private final FileOps ops;
  private final FileLoader loader;
  private final WorkspaceScanner scanner;
  private final WritePolicy policy;
  private final Optional<Trash> trash;
  private final Function<Path, Optional<Path>> leftOpen;

  /**
   * @param trash empty for a program without one, which only asks
   */
  FilePlanner(Workspace workspace, WritePolicy policy, Optional<Trash> trash) {
    this(workspace, policy, trash, _ -> Optional.empty());
  }

  /**
   * @param leftOpen returns what is below a folder, given by its real path, and has a transaction
   *     that is left open
   */
  FilePlanner(
      Workspace workspace,
      WritePolicy policy,
      Optional<Trash> trash,
      Function<Path, Optional<Path>> leftOpen) {
    this.workspace = workspace;
    this.ops = workspace.ops();
    this.loader = workspace.loader();
    this.scanner = workspace.scanner();
    this.policy = policy;
    this.trash = trash;
    this.leftOpen = leftOpen;
  }

  Planned plan(Wanted wanted) {
    try {
      requirePlaces(wanted);
      if (wanted.to().filter(to -> FileNames.same(to, wanted.from())).isPresent()) {
        return new Planned.Nothing();
      }
      return new Planned.Ready(
          switch (wanted.what()) {
            case FILE -> file(wanted);
            case FOLDER -> folder(wanted);
            case NEW_FOLDER ->
                new Plan(
                    wanted,
                    target(wanted.from(), Optional.empty(), true),
                    Optional.empty(),
                    Optional.empty(),
                    List.of(),
                    List.of());
            case REMOVED_FOLDER -> emptyFolder(wanted);
          });
    } catch (Ended e) {
      return e.refused;
    } catch (FileOpsException e) {
      return Ended.failed(wanted.from(), e).refused;
    } catch (RuntimeException e) {
      // The settings and the policy are foreign code.
      return new Planned.Refused(
          wanted.from(), List.of(new Refusal.Defect(e.getClass().getName())));
    }
  }

  /**
   * Neither end may be in the trash, unless something goes back: then the record of the place says
   * so. A path that goes up is refused: what is compared here is its beginning.
   */
  private void requirePlaces(Wanted wanted) throws Ended, FileOpsException {
    List<Path> ends = Stream.concat(Stream.of(wanted.from()), wanted.to().stream()).toList();
    for (Path end : ends) {
      if (!end.isAbsolute() || !end.equals(end.normalize())) {
        throw new Ended(end, Refusal.Plain.NOT_IN_WORKSPACE);
      }
    }
    if (trash.isEmpty()) {
      return;
    }
    for (Path end : ends) {
      if (trash.get().holds(end) || trash.get().holdsReally(end)) {
        Path other = end.equals(wanted.from()) ? wanted.to().orElse(end) : wanted.from();
        if (!wanted.goesBack() || !trash.get().isPlaceOf(end, other)) {
          throw new Ended(end, Refusal.Plain.NOT_IN_WORKSPACE);
        }
      }
    }
  }

  private boolean inTrash(Path path) {
    return trash.filter(all -> all.holds(path)).isPresent();
  }

  private Plan file(Wanted wanted) throws Ended, FileOpsException {
    Path from = wanted.from();
    boolean trashed = inTrash(from);
    if (!trashed && !scanner.takes(from)) {
      throw new Ended(from, Refusal.Plain.NOT_IN_WORKSPACE);
    }
    requireThere(from);
    FileSnapshot source = load(from);
    if (!trashed) {
      requireWritable(source, false);
    }
    Optional<Fingerprint> content = source.content().fingerprint();
    if (content.isEmpty()) {
      throw new Ended(
          from, source.readOnlyReasons().stream().map(Refusal.ReadOnlyFile::new).toList());
    }
    requireSeen(wanted, from, content);
    Path realFrom = source.realPath().orElseThrow();
    Set<WritePolicy.Reason> warnings = new LinkedHashSet<>();
    if (!trashed) {
      warnings.addAll(ask(wanted, from, realFrom));
    }
    Optional<Path> realTo = Optional.empty();
    if (wanted.to().isPresent()) {
      Path to = wanted.to().get();
      if (inTrash(to)) {
        realTo = Optional.of(ops.realPath(to.getParent()).resolve(to.getFileName()));
        if (isThere(realTo.get())) {
          throw new Ended(to, Refusal.Plain.FILE_EXISTS);
        }
      } else {
        realTo = Optional.of(target(to, Optional.of(realFrom), false));
        // The same place by another path, through a link: it has one name, which must not go.
        if (FileNames.same(realTo.get(), realFrom)) {
          throw new Ended(to, Refusal.Plain.FILE_EXISTS);
        }
        warnings.addAll(ask(wanted, to, realTo.get()));
      }
    }
    return new Plan(
        wanted,
        realFrom,
        realTo,
        Optional.of(source),
        trashed ? List.of() : List.of(from),
        List.copyOf(warnings));
  }

  private Plan folder(Wanted wanted) throws Ended, FileOpsException {
    Path from = wanted.from();
    Path to = wanted.to().orElseThrow();
    Path realFrom = existingFolder(from);
    if (isInside(to, from)) {
      throw new Ended(to, Refusal.Plain.INSIDE_ITSELF);
    }
    Path realTo = target(to, Optional.of(realFrom), true);
    if (isInside(realTo, realFrom) || FileNames.same(realTo, realFrom)) {
      throw new Ended(to, Refusal.Plain.INSIDE_ITSELF);
    }
    if (!ops.sameVolume(realFrom, realTo.getParent())) {
      throw new Ended(from, Refusal.Plain.OTHER_VOLUME);
    }
    if (!ops.isWritable(realFrom) || !ops.isWritable(realFrom.getParent())) {
      throw new Ended(from, new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected()));
    }
    requireNoRelativeLink(from);
    requireNothingOpen(from, realFrom);

    Scan scan = scanner.scan();
    Optional<ScanProblem> unread =
        scan.problems().stream().filter(problem -> problem.path().startsWith(from)).findFirst();
    if (unread.isPresent()) {
      throw new Ended(
          unread.get().path(),
          new Refusal.WriteFailed(Refusal.Step.LOCATE, unread.get().reason(), Optional.empty()));
    }
    List<Path> files =
        scan.files().keySet().stream().filter(file -> file.startsWith(from)).toList();
    if (wanted.seen().isPresent() && !wanted.seen().get().keySet().equals(Set.copyOf(files))) {
      throw new Ended(from, Refusal.Plain.CHANGED_SINCE_READ);
    }
    Set<WritePolicy.Reason> warnings = new LinkedHashSet<>();
    for (Path file : files) {
      FileSnapshot source = load(file);
      requireWritable(source, true);
      requireSeen(wanted, file, source.content().fingerprint());
      Path target = to.resolve(from.relativize(file));
      if (!scanner.takes(target)) {
        throw new Ended(target, Refusal.Plain.NOT_IN_WORKSPACE);
      }
      if (loader.isArchive(target) != loader.isArchive(file)) {
        throw new Ended(target, new Refusal.ReadOnlyFile(new ReadOnlyReason.Archive()));
      }
      warnings.addAll(ask(wanted, file, source.realPath().orElseThrow()));
    }
    return new Plan(
        wanted, realFrom, Optional.of(realTo), Optional.empty(), files, List.copyOf(warnings));
  }

  /** The recovery follows a file to its next place, and no folder. */
  private void requireNothingOpen(Path folder, Path real) throws Ended {
    Optional<Path> open = leftOpen.apply(real);
    if (open.isPresent()) {
      throw new Ended(folder.resolve(real.relativize(open.get())), Refusal.Plain.LEFT_OPEN);
    }
  }

  /** Two names of a folder that differ by their letter case start with each other on Windows. */
  private static boolean isInside(Path path, Path folder) {
    return path.startsWith(folder) && path.getNameCount() > folder.getNameCount();
  }

  private Plan emptyFolder(Wanted wanted) throws Ended, FileOpsException {
    Path real = existingFolder(wanted.from());
    if (!ops.list(real).isEmpty()) {
      throw new Ended(
          wanted.from(), new Refusal.ByOperation(WriteCoordinator.UndoRefusals.CHANGED_SINCE));
    }
    return new Plan(wanted, real, Optional.empty(), Optional.empty(), List.of(), List.of());
  }

  /** Returns the real path of a folder that is below the roots. */
  private Path existingFolder(Path folder) throws Ended, FileOpsException {
    if (workspace.settings().roots().stream().anyMatch(root -> root.startsWith(folder))) {
      throw new Ended(folder, Refusal.Plain.ROOT_FOLDER);
    }
    if (!scanner.takesFolder(folder)) {
      throw new Ended(folder, Refusal.Plain.NOT_IN_WORKSPACE);
    }
    if (requireThere(folder).type() != FileStat.Type.DIRECTORY) {
      throw new Ended(folder, Refusal.Plain.FILE_NOT_FOUND);
    }
    Path real = ops.realPath(folder);
    for (Path root : workspace.settings().roots()) {
      // A root may be a link that leads into this folder. One that is gone leads nowhere.
      if (isThere(root) && ops.realPath(root).startsWith(real)) {
        throw new Ended(folder, Refusal.Plain.ROOT_FOLDER);
      }
    }
    return real;
  }

  /** What a link is moved or renamed for is the file behind it, which would stay. */
  private FileStat requireThere(Path path) throws Ended, FileOpsException {
    FileStat stat;
    try {
      stat = ops.stat(path);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        throw new Ended(path, Refusal.Plain.FILE_NOT_FOUND);
      }
      throw e;
    }
    if (stat.type() == FileStat.Type.SYMBOLIC_LINK) {
      throw new Ended(path, Refusal.Plain.SYMBOLIC_LINK);
    }
    return stat;
  }

  private boolean isThere(Path path) throws FileOpsException {
    try {
      ops.stat(path);
      return true;
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
  }

  private FileSnapshot load(Path file) throws Ended {
    return switch (loader.load(file, workspace.current().file(file))) {
      case LoadResult.Loaded loaded -> loaded.snapshot();
      case LoadResult.Missing() -> throw new Ended(file, Refusal.Plain.FILE_NOT_FOUND);
      case LoadResult.Unstable() -> throw new Ended(file, Refusal.Plain.FILE_KEEPS_CHANGING);
    };
  }

  /**
   * @param inFolder whether the file only goes with its folder, as an archive may
   */
  private static void requireWritable(FileSnapshot file, boolean inFolder) throws Ended {
    List<Refusal.ReadOnlyFile> refusals =
        file.readOnlyReasons().stream()
            .filter(reason -> !(inFolder && reason instanceof ReadOnlyReason.Archive))
            .map(Refusal.ReadOnlyFile::new)
            .toList();
    if (!refusals.isEmpty()) {
      throw new Ended(file.path(), refusals);
    }
  }

  private static void requireSeen(Wanted wanted, Path file, Optional<Fingerprint> content)
      throws Ended {
    if (wanted.seen().isPresent()
        && !Optional.ofNullable(wanted.seen().get().get(file)).equals(content)) {
      throw new Ended(file, Refusal.Plain.CHANGED_SINCE_READ);
    }
  }

  /**
   * Checks a new place, and returns it with the links of its directory resolved.
   *
   * @param realFrom what goes there: its present name is no other file
   */
  private Path target(Path to, Optional<Path> realFrom, boolean folder)
      throws Ended, FileOpsException {
    if (!(folder ? scanner.takesFolder(to) : scanner.takes(to))) {
      throw new Ended(to, Refusal.Plain.NOT_IN_WORKSPACE);
    }
    if (!FileNames.fit(ops, to)) {
      throw new Ended(to, Refusal.Plain.FILE_NAME);
    }
    Path parent;
    try {
      parent = ops.realPath(to.getParent());
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        throw new Ended(to, Refusal.Plain.DIRECTORY_NOT_FOUND);
      }
      throw e;
    }
    if (ops.stat(parent).type() != FileStat.Type.DIRECTORY) {
      throw new Ended(to, Refusal.Plain.DIRECTORY_NOT_FOUND);
    }
    Path real = parent.resolve(to.getFileName());
    List<ReadOnlyReason> reasons = loader.reasonsNotToCreate(to, real);
    if (!reasons.isEmpty()) {
      throw new Ended(to, reasons.stream().map(Refusal.ReadOnlyFile::new).toList());
    }
    // Two names that differ by their letters only are one name on some of the drives that a
    // synchronisation may bring the files to.
    for (Path taken : ops.list(parent)) {
      if (FileNames.alike(taken, real)
          && realFrom.filter(own -> FileNames.same(own, taken)).isEmpty()) {
        throw new Ended(to, Refusal.Plain.FILE_EXISTS);
      }
    }
    return real;
  }

  private List<WritePolicy.Reason> ask(Wanted wanted, Path file, Path real) throws Ended {
    return switch (policy.mayWrite(file, real)) {
      case Answer.Allow() -> List.of();
      case Answer.Warn(List<WritePolicy.Reason> reasons) -> reasons;
      case Answer.Refuse(List<WritePolicy.Reason> reasons) -> {
        if (!wanted.overridesPolicy()) {
          throw new Ended(file, new Refusal.ByPolicy(reasons));
        }
        yield reasons;
      }
    };
  }

  /** A link that says its target from where it is would lead elsewhere. A lock leads nowhere. */
  private void requireNoRelativeLink(Path folder) throws Ended, FileOpsException {
    Deque<Path> open = new ArrayDeque<>(List.of(folder));
    while (!open.isEmpty()) {
      for (Path path : new ArrayList<>(ops.list(open.pop()))) {
        FileStat.Type type = ops.stat(path).type();
        if (type == FileStat.Type.DIRECTORY) {
          open.push(path);
        } else if (type == FileStat.Type.SYMBOLIC_LINK
            && !LockFiles.isLock(path)
            && !path.getFileSystem().getPath(ops.readLink(path)).isAbsolute()) {
          throw new Ended(path, Refusal.Plain.SYMBOLIC_LINK);
        }
      }
    }
  }
}
