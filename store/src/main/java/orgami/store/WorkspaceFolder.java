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
 * <p>A folder is said to be present only once its name is on the drive, also if an earlier attempt
 * or another program has made it: what is written in it would be lost with it otherwise. Of the
 * folders that are found, only the last one can be missing on the drive because of an attempt of
 * orgami, as each is flushed before the next is made.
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
     * @param made how many folders were created, the one included whose name may not be on the
     *     drive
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
    Outcome outcome = attempt(folder, true).orElseThrow();
    log(folder, outcome);
    return outcome;
  }

  /**
   * Has a folder that is there kept by the drive, before a file is made in it. Creates nothing. A
   * root is as the user has it.
   *
   * @return nothing if the folder is missing
   */
  public Optional<Outcome> keep(Path folder) {
    if (roots.contains(folder)) {
      return Optional.of(new Outcome.Present(0));
    }
    Optional<Outcome> outcome = attempt(folder, false);
    outcome.ifPresent(end -> log(folder, end));
    return outcome;
  }

  private static void log(Path folder, Outcome outcome) {
    switch (outcome) {
      case Outcome.Present(int made) ->
          LOG.debug("folder: {0} present, {1} made", LogValue.hash(folder), LogValue.number(made));
      case Outcome.Refused(Reason reason) ->
          LOG.warning("folder: {0} refused: {1}", LogValue.hash(folder), LogValue.code(reason));
      case Outcome.Failed(_, int made) ->
          LOG.warning("folder: {0} failed, {1} made", LogValue.hash(folder), LogValue.number(made));
    }
  }

  /** Returns nothing if a folder is missing that is not to be made. */
  private Optional<Outcome> attempt(Path folder, boolean makes) {
    Optional<Path> root =
        roots.stream().filter(one -> folder.startsWith(one) && !folder.equals(one)).findFirst();
    // Below a link, ".." is not what it seems.
    if (root.isEmpty() || !folder.equals(folder.normalize())) {
      return Optional.of(new Outcome.Refused(Reason.OUTSIDE_WORKSPACE));
    }
    int made = 0;
    try {
      List<Path> real = new ArrayList<>();
      for (Path one : roots) {
        realPath(one).ifPresent(real::add);
      }
      Optional<Path> start = realPath(root.get());
      if (start.isEmpty()) {
        return Optional.of(new Outcome.Refused(Reason.ROOT_NOT_FOUND));
      }
      Path at = start.get();
      // Where the last folder that was found has its name; null if orgami has just flushed it.
      Path found = null;
      for (Path name : root.get().relativize(folder)) {
        Path next = at.resolve(name);
        Look look = look(next, real);
        boolean mine = false;
        for (int i = 0; look instanceof Look.Missing && i < ATTEMPTS; i++) {
          if (!makes) {
            return Optional.empty();
          }
          if (found != null) {
            ops.forceDirectory(found);
            found = null;
          }
          mine = make(next);
          if (mine) {
            made++;
            ops.forceDirectory(at);
          }
          // If another program was faster, what it made may be anything.
          look = look(next, real);
        }
        switch (look) {
          case Look.There(Path place) -> {
            found = mine ? null : at;
            at = place;
          }
          case Look.InTheWay(Reason reason) -> {
            return Optional.of(
                made == 0 ? new Outcome.Refused(reason) : new Outcome.Failed(changed(next), made));
          }
          case Look.Missing _ -> {
            return Optional.of(new Outcome.Failed(changed(next), made));
          }
        }
      }
      if (found != null) {
        ops.forceDirectory(found);
      }
      return Optional.of(
          ops.realPath(at).equals(at)
              ? new Outcome.Present(made)
              : new Outcome.Failed(changed(at), made));
    } catch (FileOpsException e) {
      return Optional.of(new Outcome.Failed(e.getMessage(), made));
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
