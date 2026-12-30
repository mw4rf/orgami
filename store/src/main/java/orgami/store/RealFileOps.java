package orgami.store;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * {@link FileOps} on the file system of the machine. The only class of the application allowed to
 * use a file-writing API (plan/SAFETY.md §10).
 *
 * <p>Where files have no POSIX permissions, which is Windows, {@link Guarantee} says what is
 * missing: a new file has the access list that its directory gives, a file has no identity, and the
 * names of a directory cannot be flushed. Everything else is the same, and nothing of this applies
 * where there are POSIX permissions: there, what fails is a failure.
 *
 * <p>Flushing goes through {@link FileChannel#force} and nothing else: on macOS it asks the drive
 * itself to flush ({@code F_FULLFSYNC}), which {@link java.io.FileDescriptor#sync} does not. Where
 * the volume does not support that request, the JDK reports a failure on a local volume and
 * silently uses the weaker {@code fsync} on a network one.
 */
final class RealFileOps implements FileOps {
  private static final Set<PosixFilePermission> PRIVATE_FILE =
      PosixFilePermissions.fromString("rw-------");
  private static final Set<PosixFilePermission> READ_ONLY =
      PosixFilePermissions.fromString("r--------");
  private static final Set<PosixFilePermission> PRIVATE_DIRECTORY =
      PosixFilePermissions.fromString("rwx------");

  private final boolean posix;

  /** For the system this program runs on. */
  RealFileOps() {
    this(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
  }

  /**
   * @param posix false to do without what Windows does not have, on any system
   */
  RealFileOps(boolean posix) {
    this.posix = posix;
  }

  @Override
  public boolean posix() {
    return posix;
  }

  @Override
  public byte[] read(Path file) throws FileOpsException {
    return call("read", file, () -> Files.readAllBytes(file));
  }

  @Override
  public FileStat stat(Path path) throws FileOpsException {
    return call(
        "stat",
        path,
        () -> {
          if (!posix) {
            return describe(path);
          }
          PosixFileAttributes attributes =
              Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
          return new FileStat(
              typeOf(attributes),
              attributes.size(),
              attributes.lastModifiedTime().toInstant(),
              String.valueOf(attributes.fileKey()),
              attributes.permissions());
        });
  }

  /** Without identity. The attribute "read-only" of Windows is all there is of permissions. */
  private static FileStat describe(Path path) throws IOException {
    Class<? extends BasicFileAttributes> view =
        path.getFileSystem().supportedFileAttributeViews().contains("dos")
            ? DosFileAttributes.class
            : BasicFileAttributes.class;
    BasicFileAttributes attributes = Files.readAttributes(path, view, LinkOption.NOFOLLOW_LINKS);
    boolean readOnly = attributes instanceof DosFileAttributes its && its.isReadOnly();
    return new FileStat(
        typeWithoutPosix(attributes),
        attributes.size(),
        attributes.lastModifiedTime().toInstant(),
        FileStat.NO_IDENTITY,
        readOnly ? READ_ONLY : PRIVATE_FILE);
  }

  /**
   * A junction of Windows is a directory that leads elsewhere, maybe to one above it: it is
   * followed like a link, or a scan would not end.
   */
  static FileStat.Type typeWithoutPosix(BasicFileAttributes attributes) {
    return attributes.isDirectory() && attributes.isOther()
        ? FileStat.Type.SYMBOLIC_LINK
        : typeOf(attributes);
  }

  private static FileStat.Type typeOf(BasicFileAttributes attributes) {
    if (attributes.isRegularFile()) {
      return FileStat.Type.FILE;
    }
    if (attributes.isDirectory()) {
      return FileStat.Type.DIRECTORY;
    }
    return attributes.isSymbolicLink() ? FileStat.Type.SYMBOLIC_LINK : FileStat.Type.OTHER;
  }

  @Override
  public Path realPath(Path path) throws FileOpsException {
    return call("resolve", path, () -> path.toRealPath());
  }

  @Override
  public String readLink(Path link) throws FileOpsException {
    return call("read link", link, () -> Files.readSymbolicLink(link).toString());
  }

  @Override
  public boolean isWritable(Path path) {
    return Files.isWritable(path);
  }

  @Override
  public List<Path> list(Path directory) throws FileOpsException {
    return call(
        "list",
        directory,
        () -> {
          List<Path> entries = new ArrayList<>();
          try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            stream.forEach(entries::add);
          } catch (DirectoryIteratorException e) {
            throw e.getCause();
          }
          Collections.sort(entries);
          return List.copyOf(entries);
        });
  }

  @Override
  public void create(Path file) throws FileOpsException {
    call("create", file, () -> Files.createFile(file, permissions(PRIVATE_FILE)));
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    call(
        "create directory",
        directory,
        () -> Files.createDirectory(directory, permissions(PRIVATE_DIRECTORY)));
  }

  private FileAttribute<?>[] permissions(Set<PosixFilePermission> permissions) {
    return posix
        ? new FileAttribute<?>[] {PosixFilePermissions.asFileAttribute(permissions)}
        : new FileAttribute<?>[0];
  }

  @Override
  public void append(Path file, byte[] bytes) throws FileOpsException {
    call(
        "append to",
        file,
        () -> {
          try (FileChannel channel =
              FileChannel.open(file, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
              channel.write(buffer);
            }
          }
          return file;
        });
  }

  @Override
  public void setPermissions(Path file, Set<PosixFilePermission> permissions)
      throws FileOpsException {
    if (!posix) {
      return;
    }
    call("set permissions of", file, () -> Files.setPosixFilePermissions(file, permissions));
  }

  @Override
  public void force(Path file) throws FileOpsException {
    // Windows flushes only what is open for writing, and the JDK does not say that it did not.
    forceChannel("flush", file, posix ? StandardOpenOption.READ : StandardOpenOption.WRITE);
  }

  @Override
  public void forceDirectory(Path directory) throws FileOpsException {
    if (stat(realPath(directory)).type() != FileStat.Type.DIRECTORY) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "flush directory", directory, "not a directory");
    }
    if (posix) {
      forceChannel("flush directory", directory, StandardOpenOption.READ);
    }
  }

  /** Flushing needs a descriptor, not the right to write: a directory opens for reading only. */
  private static void forceChannel(String operation, Path path, StandardOpenOption access)
      throws FileOpsException {
    call(
        operation,
        path,
        () -> {
          try (FileChannel channel = FileChannel.open(path, access)) {
            channel.force(true);
          }
          return path;
        });
  }

  @Override
  public void move(Path source, Path target) throws FileOpsException {
    Path directory = source.toAbsolutePath().getParent();
    if (directory == null || !directory.equals(target.toAbsolutePath().getParent())) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "move", source, "the target is in another directory");
    }
    refuseDirectory("move", source);
    if (!posix && exists(target)) {
      refuseDirectory("move", target);
    }
    call(
        "move",
        source,
        () -> {
          try {
            return Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
          } catch (IOException e) {
            if (!posix && mayBeInUse(e)) {
              throw new FileInUseException(target, e);
            }
            throw e;
          }
        });
  }

  /**
   * Tells whether a move of Windows failed as it does when another program holds one of the files
   * open. The JDK gives no number for it, and the words are those of the system in its language. A
   * folder that may not be written, which gives the same failure, was looked for before.
   */
  static boolean mayBeInUse(IOException failure) {
    return failure instanceof AccessDeniedException
        || failure.getClass() == FileSystemException.class;
  }

  private static final class FileInUseException extends IOException {
    private static final long serialVersionUID = 1L;

    FileInUseException(Path file, IOException cause) {
      super(file + " may be open in another program", cause);
    }
  }

  @Override
  public void delete(Path file) throws FileOpsException {
    refuseDirectory("delete", file);
    call(
        "delete",
        file,
        () -> {
          Files.delete(file);
          return file;
        });
  }

  private boolean exists(Path path) throws FileOpsException {
    try {
      stat(path);
      return true;
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
  }

  private void refuseDirectory(String operation, Path path) throws FileOpsException {
    if (stat(path).type() == FileStat.Type.DIRECTORY) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, operation, path, "this is a directory");
    }
  }

  private interface Call<T> {
    T run() throws IOException;
  }

  private static <T> T call(String operation, Path path, Call<T> call) throws FileOpsException {
    try {
      return call.run();
    } catch (NoSuchFileException e) {
      throw new FileOpsException(
          FileOpsException.Kind.NOT_FOUND, operation, path, "no such file", e);
    } catch (FileAlreadyExistsException e) {
      throw new FileOpsException(
          FileOpsException.Kind.ALREADY_EXISTS, operation, path, "the name is taken", e);
    } catch (AccessDeniedException e) {
      throw new FileOpsException(
          FileOpsException.Kind.ACCESS_DENIED, operation, path, "access denied", e);
    } catch (FileInUseException e) {
      throw new FileOpsException(
          FileOpsException.Kind.IN_USE, operation, path, e.getMessage(), e.getCause());
    } catch (IOException | UnsupportedOperationException e) {
      throw new FileOpsException(FileOpsException.Kind.OTHER, operation, path, e.toString(), e);
    }
  }
}
