package orgami.store;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Unconfirmed;

/**
 * A file that orgami makes from what it read, at a place the user chose outside the directory of
 * the application, such as an exported calendar. It is never a source of anything, and never an Org
 * file: those have their own way, the {@link WriteCoordinator}.
 *
 * <p>The file is known by its mark, the bytes it starts with. It is created if nothing has its
 * name, and replaced if it is a regular file that starts with the mark. Everything else is refused,
 * and left as it is:
 *
 * <ul>
 *   <li>a file without the mark, a symbolic link wherever it leads, a directory, a pipe, a device;
 *   <li>the name of an Org file, of an archive, or of what Emacs keeps beside them, in any letter
 *       case, whether the file exists or not;
 *   <li>a name that Windows does not have, there, and elsewhere for a new file, see {@link
 *       PortableName};
 *   <li>a new file whose path is longer than what most programs of Windows open, there;
 *   <li>a file of the loaded workspace, under any of its names;
 *   <li>a place without directory: none is made.
 * </ul>
 *
 * <p>A file made by {@link #chosen} has no mark, as its format has no place for one. It is created,
 * and an existing one is replaced only if the user was asked about that very file. The other rules
 * hold, and a name that the workspace would load is refused even if nothing is loaded from it.
 *
 * <p>The file has its old or its new content, whatever fails and whenever the program or the
 * machine stops: the content goes to a temp file of the same directory, is flushed, and takes the
 * name in one step. Just before, the file is looked at again, and left alone if it changed. A
 * change made between that look and the step is overwritten, as {@link Recheck} explains. There is
 * no backup and no journal: the content can be made again.
 *
 * <p>For one thread at a time.
 */
public final class ExportFile {
  /** How a write ended. No text holds any content. */
  public sealed interface Outcome {
    /** The file was read back with the new content. */
    record Written() implements Outcome {}

    /** The rules above forbid it. The file is as it was. */
    record Refused(Reason reason) implements Outcome {}

    /**
     * The file system failed. The file is as it was.
     *
     * @param leftover the temp file, if it may still be there because it could not be deleted
     */
    record NotWritten(String message, Optional<Path> leftover) implements Outcome {}

    /** The file was replaced, or may have been, but that could not be confirmed. */
    record NotConfirmed(String message) implements Outcome {}
  }

  /** Why a write is refused. */
  public enum Reason {
    /** The name is that of an Org file, or of a file that goes with one. */
    ORG_NAME,
    /** Windows, macOS and Linux do not all take this name. */
    FILE_NAME,
    /** The path is longer than what most programs of Windows open. */
    PATH_TOO_LONG,
    WORKSPACE_FILE,
    /** The file does not start with the mark. */
    FOREIGN_FILE,
    SYMBOLIC_LINK,
    DIRECTORY,
    /** A pipe, a socket or a device. */
    NOT_A_FILE,
    /** The directory that should hold the file does not exist. */
    DIRECTORY_NOT_FOUND,
    /** Another program made, changed or removed the file during the write. */
    CHANGED_MEANWHILE
  }

  /** A shorter mark could be the start of a file that orgami did not make. */
  static final int MIN_MARK = 16;

  /** {@code x.org}, {@code x.org_archive}, {@code x.org~}, {@code x.org.~1~}, {@code #x.org#}… */
  private static final Pattern ORG_NAME =
      Pattern.compile(
          ".*\\.org(_archive.*)?(~|\\.~[0-9]+~|#)?\\s*",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);

  private static final Log LOG = Log.of(ExportFile.class);

  /** Tells which names are kept for the files of a workspace. */
  private interface Reserved {
    boolean has(Path given, Path real) throws FileOpsException;
  }

  /** What may become of a file that exists already. */
  private enum Existing {
    REPLACED_IF_MARKED,
    REPLACED,
    KEPT
  }

  private final FileOps ops;
  private final Path path;
  private final byte[] mark;
  private final Existing existing;
  private final Reserved reserved;

  /**
   * Describes a file, which need not exist. Nothing is read or written yet.
   *
   * @param mark what every content of this file starts with, and no other file does
   * @throws IllegalArgumentException if the path is not absolute or names no file, or if the mark
   *     has fewer than 16 bytes
   */
  public ExportFile(Path path, byte[] mark) {
    this(OrderedFileOps.system(), path, mark);
  }

  ExportFile(FileOps ops, Path path, byte[] mark) {
    this(ops, path, mark.clone(), Existing.REPLACED_IF_MARKED, (_, _) -> false);
    if (mark.length < MIN_MARK) {
      throw new IllegalArgumentException("a mark too short to tell a file");
    }
  }

  private ExportFile(FileOps ops, Path path, byte[] mark, Existing existing, Reserved reserved) {
    if (!path.isAbsolute() || path.getFileName() == null) {
      throw new IllegalArgumentException("not the absolute path of a file: " + path);
    }
    this.ops = ops;
    this.path = path;
    this.mark = mark;
    this.existing = existing;
    this.reserved = reserved;
  }

  /**
   * Describes a file without mark that the user has just chosen for one export. Nothing is read or
   * written yet.
   *
   * @param replace whether the file existed and the user agreed to lose it. Without that, a file
   *     that is there was made since, and is left alone.
   * @param workspace the files that a workspace takes, none of which is ever written
   * @throws IllegalArgumentException if the path is not absolute or names no file
   */
  public static ExportFile chosen(Path path, boolean replace, WorkspaceSettings workspace) {
    return chosen(OrderedFileOps.system(), path, replace, workspace);
  }

  static ExportFile chosen(FileOps ops, Path path, boolean replace, WorkspaceSettings workspace) {
    return new ExportFile(
        ops,
        path,
        new byte[0],
        replace ? Existing.REPLACED : Existing.KEPT,
        new WorkspaceScanner(ops, workspace)::takesByAnyName);
  }

  /**
   * Creates the file or replaces it as a whole.
   *
   * @param workspace the files that must not be written, as they were last loaded
   * @throws IllegalArgumentException if the content does not start with the mark
   */
  public Outcome write(byte[] content, WorkspaceSnapshot workspace) {
    byte[] intended = content.clone();
    if (!isMarked(intended)) {
      throw new IllegalArgumentException("content without the mark of its file");
    }
    Outcome outcome;
    try {
      outcome = attempt(intended, workspace);
    } catch (FileOpsException e) {
      outcome = new Outcome.NotWritten(e.getMessage(), Optional.empty());
    }
    log(outcome, intended);
    return outcome;
  }

  private Outcome attempt(byte[] content, WorkspaceSnapshot workspace) throws FileOpsException {
    if (!FileNames.fit(ops, path)) {
      return refused(Reason.FILE_NAME);
    }
    if (ORG_NAME.matcher(path.getFileName().toString()).matches()) {
      return refused(Reason.ORG_NAME);
    }
    Path directory;
    try {
      directory = ops.realPath(path.getParent());
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return refused(Reason.DIRECTORY_NOT_FOUND);
      }
      throw e;
    }
    // Links above the file are followed once, so that every step is about the same place.
    Path file = directory.resolve(path.getFileName());
    Optional<FileStat> before = stat(file);
    if (isLoaded(workspace, file, before) || reserved.has(path, file)) {
      return refused(Reason.WORKSPACE_FILE);
    }
    if (before.isEmpty()) {
      if (PortableName.problem(path.getFileName().toString()).isPresent()) {
        return refused(Reason.FILE_NAME);
      }
      if (!FileNames.reachable(ops, path)) {
        return refused(Reason.PATH_TOO_LONG);
      }
      return finish(new AtomicReplace(ops).prepareNew(file, content), file, before, content);
    }
    switch (before.get().type()) {
      case SYMBOLIC_LINK -> {
        return refused(Reason.SYMBOLIC_LINK);
      }
      case DIRECTORY -> {
        return refused(Reason.DIRECTORY);
      }
      case OTHER -> {
        return refused(Reason.NOT_A_FILE);
      }
      case FILE -> {}
    }
    if (existing == Existing.KEPT) {
      return refused(Reason.CHANGED_MEANWHILE);
    }
    byte[] found = ops.read(file);
    if (!isMarked(found)) {
      return refused(Reason.FOREIGN_FILE);
    }
    return finish(new AtomicReplace(ops).prepare(file, content), file, before, found);
  }

  /**
   * @param found the content of the file to replace, of no use if there is none
   */
  private Outcome finish(
      AtomicReplace.Preparation preparation, Path file, Optional<FileStat> before, byte[] found) {
    switch (preparation) {
      case NotReplaced(_, String reason, Optional<Path> leftover) -> {
        return new Outcome.NotWritten(reason, leftover);
      }
      case AtomicReplace.Prepared prepared -> {
        try (FileOps.Turn _ = ops.alone(prepared.file())) {
          boolean same;
          try {
            same = isUnchanged(prepared.file(), file, before, found);
          } catch (FileOpsException e) {
            return new Outcome.NotWritten(e.getMessage(), prepared.discard());
          }
          if (!same) {
            return prepared
                .discard()
                .<Outcome>map(temp ->
                    new Outcome.NotWritten(
                        file + " was changed by another program", Optional.of(temp)))
                .orElseGet(() -> refused(Reason.CHANGED_MEANWHILE));
          }
          return switch (prepared.commit()) {
            case Replaced() -> new Outcome.Written();
            case NotReplaced(_, String reason, Optional<Path> leftover) ->
                new Outcome.NotWritten(reason, leftover);
            case Unconfirmed(_, String reason) -> new Outcome.NotConfirmed(reason);
          };
        }
      }
    }
  }

  /**
   * @param replaced the file that the commit replaces: the same one, unless a link took the name
   */
  private boolean isUnchanged(Path replaced, Path file, Optional<FileStat> before, byte[] found)
      throws FileOpsException {
    if (before.isEmpty()) {
      return stat(file).isEmpty();
    }
    try {
      // The content alone shows a change that kept size and time. What the file system says comes
      // last, so that a change made during the reading is seen.
      return Arrays.equals(ops.read(replaced), found)
          && stat(replaced).equals(before)
          && stat(file).equals(before);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
  }

  private Optional<FileStat> stat(Path file) throws FileOpsException {
    try {
      return Optional.of(ops.stat(file));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return Optional.empty();
      }
      throw e;
    }
  }

  /**
   * The identity tells a file by any name: another letter case, a hard link. Without one, its real
   * path has the letters of the file system; a hard link is not recognised then, and the export
   * takes its name, not the content of the workspace.
   */
  private boolean isLoaded(WorkspaceSnapshot workspace, Path file, Optional<FileStat> stat)
      throws FileOpsException {
    if (stat.isPresent() && !stat.get().hasIdentity()) {
      Optional<Path> real =
          stat.get().type() == FileStat.Type.FILE
              ? Optional.of(ops.realPath(file))
              : Optional.empty();
      return workspace.files().values().stream()
          .anyMatch(loaded ->
              loaded.path().equals(path)
                  || real.isPresent() && loaded.realPath().equals(real)
                  || loaded.realPath().equals(Optional.of(file)));
    }
    Optional<String> identity = stat.map(FileStat::identity);
    return workspace.files().values().stream()
        .anyMatch(loaded ->
            loaded.path().equals(path)
                || loaded.realPath().equals(Optional.of(file))
                || identity.isPresent() && loaded.stat().map(FileStat::identity).equals(identity));
  }

  private boolean isMarked(byte[] content) {
    return content.length >= mark.length
        && Arrays.equals(content, 0, mark.length, mark, 0, mark.length);
  }

  private static Outcome refused(Reason reason) {
    return new Outcome.Refused(reason);
  }

  private void log(Outcome outcome, byte[] content) {
    switch (outcome) {
      case Outcome.Written _ ->
          LOG.debug(
              "export: wrote {0}, {1} bytes", LogValue.hash(path), LogValue.number(content.length));
      case Outcome.Refused(Reason reason) ->
          LOG.warning(
              "export: refused, {0} untouched: {1}", LogValue.hash(path), LogValue.code(reason));
      case Outcome.NotWritten _ -> LOG.warning("export: {0} not written", LogValue.hash(path));
      case Outcome.NotConfirmed _ -> LOG.warning("export: {0} not confirmed", LogValue.hash(path));
    }
  }
}
