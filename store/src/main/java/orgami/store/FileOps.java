package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;

/**
 * The only way the store touches the file system (plan/ARCHITECTURE.md §3).
 *
 * <p>Each call is one observable step: it holds no state and no open file between two calls, so
 * that an implementation can be wrapped to fail or to stop between any two of them.
 *
 * <p>There is deliberately no call that truncates or overwrites a file in place. The content of an
 * existing file changes only as a whole, by {@link #move} over it, or grows by {@link #append}.
 *
 * <p>Every failure of the file system is reported as a {@link FileOpsException}. After a failure,
 * the effect of the call may be absent, partial (for {@link #append}) or complete: the caller finds
 * out by looking, not by assuming.
 *
 * <p>Nothing survives a power loss for certain until it is forced: {@link #force} for the content
 * and permissions of a file, {@link #forceDirectory} for the names in a directory.
 */
interface FileOps {
  /** Reads a whole file, following links. */
  byte[] read(Path file) throws FileOpsException;

  /** Describes what {@code path} names. A symbolic link is described itself, never its target. */
  FileStat stat(Path path) throws FileOpsException;

  /** Returns the absolute path of an existing file with every symbolic link resolved. */
  Path realPath(Path path) throws FileOpsException;

  /**
   * Returns what a symbolic link holds, as it was written: a path, or anything else, since the
   * target need not exist. Follows nothing. Fails on what is not a link.
   */
  String readLink(Path link) throws FileOpsException;

  /**
   * Tells whether the system would let this process write to the file, links followed. False when
   * the file does not exist or when the answer cannot be obtained.
   */
  boolean isWritable(Path path);

  /** Lists the entries of a directory in path order, hidden ones included, without recursion. */
  List<Path> list(Path directory) throws FileOpsException;

  /**
   * Creates an empty file that only its owner can read and write. Fails with {@link
   * FileOpsException.Kind#ALREADY_EXISTS} when the name is taken, even by a dangling link.
   */
  void create(Path file) throws FileOpsException;

  /** Creates a directory that only its owner can use. Its parent must exist. */
  void createDirectory(Path directory) throws FileOpsException;

  /** Adds bytes at the end of an existing file. Refuses a symbolic link. */
  void append(Path file, byte[] bytes) throws FileOpsException;

  /** Gives a file exactly these permissions; the process's umask does not apply. */
  void setPermissions(Path file, Set<PosixFilePermission> permissions) throws FileOpsException;

  /**
   * Flushes the content and attributes of a file with the strongest primitive the platform offers.
   */
  void force(Path file) throws FileOpsException;

  /**
   * Flushes the names of a directory: creations, moves and deletions done directly in it. Same
   * strength as {@link #force}.
   */
  void forceDirectory(Path directory) throws FileOpsException;

  /**
   * Renames a file inside its directory, atomically replacing the target if it exists. A target
   * that is a symbolic link is replaced itself; resolve it first with {@link #realPath} to keep it.
   * Refuses two different directories and refuses to move a directory.
   */
  void move(Path source, Path target) throws FileOpsException;

  /** Deletes a file or a symbolic link, never a directory. */
  void delete(Path file) throws FileOpsException;
}
