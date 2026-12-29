package orgami.store;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Creates one folder in a workspace, such as the one that the preferences name for notes, once the
 * user has agreed. The store creates no folder otherwise: a file whose folder is missing is
 * refused.
 *
 * <p>What is missing on the way to that folder is created, and nothing else. The folder must be
 * below a root of the workspace, which must exist; the root may be a symbolic link. A link below it
 * is followed only if it leads to a folder that is in a root too. Nothing is ever replaced, renamed
 * or deleted: if a step fails, the folders made before it stay, empty.
 *
 * <p>Each name is looked at just before what is below it is created. A folder that another program
 * replaces by a link between that look and the next step is not noticed until the end, when the
 * place of the new folder is looked at again.
 *
 * <p>For one thread at a time.
 */
public final class WorkspaceFolder {
  /** How it ended. */
  public sealed interface Outcome {
    /**
     * The folder is there.
     *
     * @param made how many folders were created; none if another program was faster
     */
    record Present(int made) implements Outcome {}

    /** The rules above forbid it. Nothing was created. */
    record Refused(Reason reason) implements Outcome {}

    /**
     * The file system failed.
     *
     * @param made how many folders were created before
     */
    record Failed(String message, int made) implements Outcome {}
  }

  /** Why a folder is not created. */
  public enum Reason {
    /** It is not below a root, or its path goes up. */
    OUTSIDE_WORKSPACE,
    ROOT_NOT_FOUND,
    /** A link on the way leads outside, or nowhere. */
    SYMBOLIC_LINK,
    /** Something on the way is a file. */
    NOT_A_FOLDER
  }

  private static final Log LOG = Log.of(WorkspaceFolder.class);

  /** A name may come and go again and again; then it is a failure. */
  private static final int ATTEMPTS = 3;

  private final FileOps ops;
  private final List<Path> roots;

  /**
   * @param roots the folders of the workspace
   */
  public WorkspaceFolder(List<Path> roots) {
    this(new RealFileOps(), roots);
  }

  WorkspaceFolder(FileOps ops, List<Path> roots) {
    this.ops = Objects.requireNonNull(ops);
    this.roots = roots.stream().map(Path::normalize).toList();
  }

  /** Creates a folder, given by its absolute path, if it is missing. */
  public Outcome create(Path folder) {
    Outcome outcome = attempt(folder);
    switch (outcome) {
      case Outcome.Present(int made) ->
          LOG.debug("folder: {0} present, {1} made", LogValue.hash(folder), LogValue.number(made));
      case Outcome.Refused(Reason reason) ->
          LOG.warning("folder: {0} refused: {1}", LogValue.hash(folder), LogValue.code(reason));
      case Outcome.Failed(_, int made) ->
          LOG.warning("folder: {0} failed, {1} made", LogValue.hash(folder), LogValue.number(made));
    }
    return outcome;
  }

  private Outcome attempt(Path folder) {
    Optional<Path> root =
        roots.stream().filter(one -> folder.startsWith(one) && !folder.equals(one)).findFirst();
    // Below a link, ".." is not what it seems.
    if (root.isEmpty() || !folder.equals(folder.normalize())) {
      return new Outcome.Refused(Reason.OUTSIDE_WORKSPACE);
    }
    int made = 0;
    try {
      List<Path> real = new ArrayList<>();
      for (Path one : roots) {
        realPath(one).ifPresent(real::add);
      }
      Optional<Path> start = realPath(root.get());
      if (start.isEmpty()) {
        return new Outcome.Refused(Reason.ROOT_NOT_FOUND);
      }
      Path at = start.get();
      for (Path name : root.get().relativize(folder)) {
        Path next = at.resolve(name);
        Look look = look(next, real);
        for (int i = 0; look instanceof Look.Missing && i < ATTEMPTS; i++) {
          if (make(next)) {
            made++;
          }
          // If another program was faster, what it made may be anything.
          look = look(next, real);
        }
        switch (look) {
          case Look.There(Path place) -> at = place;
          case Look.InTheWay(Reason reason) -> {
            return made == 0
                ? new Outcome.Refused(reason)
                : new Outcome.Failed(changed(next), made);
          }
          case Look.Missing _ -> {
            return new Outcome.Failed(changed(next), made);
          }
        }
      }
      return ops.realPath(at).equals(at)
          ? new Outcome.Present(made)
          : new Outcome.Failed(changed(at), made);
    } catch (FileOpsException e) {
      return new Outcome.Failed(e.getMessage(), made);
    }
  }

  /** What has a name on the way. */
  private sealed interface Look {
    record Missing() implements Look {}

    /**
     * @param place the folder without link
     */
    record There(Path place) implements Look {}

    record InTheWay(Reason reason) implements Look {}
  }

  private Look look(Path path, List<Path> real) throws FileOpsException {
    FileStat stat;
    try {
      stat = ops.stat(path);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return new Look.Missing();
      }
      throw e;
    }
    return switch (stat.type()) {
      case DIRECTORY -> {
        // The file system may have the name in other letters: that one goes on.
        Path place = ops.realPath(path);
        yield path.getParent().equals(place.getParent())
            ? new Look.There(place)
            : new Look.InTheWay(Reason.SYMBOLIC_LINK);
      }
      case FILE, OTHER -> new Look.InTheWay(Reason.NOT_A_FOLDER);
      case SYMBOLIC_LINK -> {
        Optional<Path> place = realPath(path);
        if (place.isEmpty() || real.stream().noneMatch(place.get()::startsWith)) {
          yield new Look.InTheWay(Reason.SYMBOLIC_LINK);
        }
        yield ops.stat(place.get()).type() == FileStat.Type.DIRECTORY
            ? new Look.There(place.get())
            : new Look.InTheWay(Reason.NOT_A_FOLDER);
      }
    };
  }

  /** Creates one folder; returns whether nothing had its name. */
  private boolean make(Path folder) throws FileOpsException {
    try {
      ops.createDirectory(folder);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.ALREADY_EXISTS) {
        return false;
      }
      throw e;
    }
    ops.forceDirectory(folder.getParent());
    return true;
  }

  private Optional<Path> realPath(Path path) throws FileOpsException {
    try {
      return Optional.of(ops.realPath(path));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return Optional.empty();
      }
      throw e;
    }
  }

  private static String changed(Path path) {
    return path + " was changed by another program";
  }
}
