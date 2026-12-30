package orgami.store;

import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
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
  /**
   * Tells whether files have POSIX permissions and an identity, and directories can be flushed.
   * Otherwise the system is taken for Windows, with its rules for names, and {@link Guarantee} says
   * what the calls below do not do. Asks nothing of the file system.
   */
  boolean posix();

  /** What {@link #alone} gives, until it is closed. */
  interface Turn extends AutoCloseable {
    @Override
    void close();
  }

  /**
   * Keeps the other threads of this program from looking at a file until the turn is closed, having
   * waited for those that do. For a check and the replacement that must follow it at once: the
   * replacement then waits for nothing. Does nothing where an open file can be replaced. See {@link
   * OrderedFileOps}.
   *
   * @param file its real path
   */
  default Turn alone(Path file) {
    return () -> {};
  }

  /** Reads a whole file, following links. */
  byte[] read(Path file) throws FileOpsException;

  /**
   * Reads a part of a file, following links: for one that may be too large to be read whole.
   *
   * @return less than what is asked for at the end of the file only, and nothing beyond it
   */
  byte[] read(Path file, long position, int length) throws FileOpsException;

  /** Describes what {@code path} names. A symbolic link is described itself, never its target. */
  FileStat stat(Path path) throws FileOpsException;

  /**
   * Returns when what {@code path} names was first made; when it was changed last, where the system
   * does not tell. A replacement makes another file. It is no part of {@link FileStat}, which says
   * whether a file is still the same.
   */
  Instant created(Path path) throws FileOpsException;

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

  /**
   * Creates a directory that only its owner can use. Its parent must exist.
   *
   * <p>Without POSIX, this and {@link #create} set an access list of the owner alone; where the
   * volume has no access lists, see {@link #keepsAccess}, whoever can use the volume has access.
   */
  void createDirectory(Path directory) throws FileOpsException;

  /**
   * Creates a symbolic link that holds this, whatever it leads to. Fails as {@link #create} when
   * the name is taken. Windows may refuse it to whoever is no administrator.
   *
   * @param target as {@link #readLink} returns it
   */
  void createSymbolicLink(Path link, String target) throws FileOpsException;

  /**
   * Creates an empty file with the owner and the access list of another file, both confirmed. For a
   * system without POSIX, where {@link #setPermissions} does nothing; where the volume has no
   * access lists, the same as {@link #create}. A failure to give them is a failure of the call.
   */
  void createLike(Path file, Path model) throws FileOpsException;

  /** Tells whether the files of a directory have permissions or an access list of their own. */
  boolean keepsAccess(Path directory) throws FileOpsException;

  /** Adds bytes at the end of an existing file. Refuses a symbolic link. */
  void append(Path file, byte[] bytes) throws FileOpsException;

  /**
   * Gives a file exactly these permissions; the process's umask does not apply. Does nothing
   * without POSIX.
   */
  void setPermissions(Path file, Set<PosixFilePermission> permissions) throws FileOpsException;

  /**
   * Gives a file the time that {@link #created} tells, and leaves its content and what {@link
   * #stat} tells of it alone. A system that cannot do it fails or does nothing, and one that can
   * may round the time to the second.
   */
  void setCreated(Path file, Instant created) throws FileOpsException;

  /**
   * Flushes the content and attributes of a file with the strongest primitive the platform offers.
   */
  void force(Path file) throws FileOpsException;

  /**
   * Flushes the names of a directory: creations, moves and deletions done directly in it. Same
   * strength as {@link #force}. Without POSIX there is no such call, and only the directory is
   * looked up: a rename then reaches the drive when the system decides.
   */
  void forceDirectory(Path directory) throws FileOpsException;

  /**
   * Renames a file inside its directory, atomically replacing the target if it exists. A target
   * that is a symbolic link is replaced itself; resolve it first with {@link #realPath} to keep it.
   * Refuses two different directories and refuses to move a directory. Without POSIX, fails with
   * {@link FileOpsException.Kind#IN_USE} if another program holds the target open.
   */
  void move(Path source, Path target) throws FileOpsException;

  /**
   * Gives a file a second name, in the same directory or in another one of the same volume: a hard
   * link. Never replaces anything, whatever made it and whenever: the file system itself fails with
   * {@link FileOpsException.Kind#ALREADY_EXISTS} when the name is taken, also by the file itself
   * where two letter cases are one name.
   *
   * <p>With {@link #delete} of the first name, this is the way to give a file another name without
   * ever replacing one. In between, the file is under both, and {@link #sameFile} tells so. Many
   * volumes have no such links (FAT, exFAT, some of a network or of a cloud), which fails with
   * {@link FileOpsException.Kind#OTHER}: {@link #rename} is what is left there.
   */
  void link(Path file, Path name) throws FileOpsException;

  /**
   * Tells whether two names are of one and the same file, and not of two with the same content. A
   * symbolic link is the same as nothing else; nor is a directory.
   */
  boolean sameFile(Path one, Path other) throws FileOpsException;

  /**
   * Gives a file or a directory another name, in the same directory or in another one of the same
   * volume, in one step. Fails with {@link FileOpsException.Kind#ALREADY_EXISTS} when the name is
   * taken, and with {@link FileOpsException.Kind#OTHER_VOLUME} between two volumes. A name that the
   * file system takes for the present one, in other letters, is free.
   *
   * <p>The name is looked at just before the call, and the two are not one step: a file that
   * another program makes in between is replaced. {@link #link} has no such moment. This is for
   * what it cannot do: directories, a change of the letter case only, the volumes without hard
   * links, and Windows, where a file that another program holds open can get a second name and then
   * lose neither of them.
   *
   * <p>What is moved is under one of the two names at any moment. A power loss leaves it under one
   * of them too where the file system keeps a journal of its names (APFS, ext4, NTFS); a volume
   * without one, such as FAT, promises nothing.
   */
  void rename(Path source, Path target) throws FileOpsException;

  /** Tells whether two existing files or directories are on the same volume. */
  boolean sameVolume(Path one, Path other) throws FileOpsException;

  /** Deletes a file or a symbolic link, never a directory. */
  void delete(Path file) throws FileOpsException;

  /** Deletes a directory that has nothing in it. Fails on any other, and on a link. */
  void deleteDirectory(Path directory) throws FileOpsException;
}
