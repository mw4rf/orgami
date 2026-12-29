package orgami.store;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * {@link FileOps} on the file system of the machine. The only class of the application allowed to
 * use a file-writing API (plan/SAFETY.md §10). Needs a file system with POSIX permissions.
 *
 * <p>Flushing goes through {@link FileChannel#force} and nothing else: on macOS it asks the drive
 * itself to flush ({@code F_FULLFSYNC}), which {@link java.io.FileDescriptor#sync} does not. Where
 * the volume does not support that request, the JDK reports a failure on a local volume and
 * silently uses the weaker {@code fsync} on a network one.
 */
final class RealFileOps implements FileOps {
  private static final Set<PosixFilePermission> PRIVATE_FILE =
      PosixFilePermissions.fromString("rw-------");
  private static final Set<PosixFilePermission> PRIVATE_DIRECTORY =
      PosixFilePermissions.fromString("rwx------");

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

  private static FileStat.Type typeOf(PosixFileAttributes attributes) {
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
    call(
        "create",
        file,
        () -> Files.createFile(file, PosixFilePermissions.asFileAttribute(PRIVATE_FILE)));
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    call(
        "create directory",
        directory,
        () ->
            Files.createDirectory(
                directory, PosixFilePermissions.asFileAttribute(PRIVATE_DIRECTORY)));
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
    call("set permissions of", file, () -> Files.setPosixFilePermissions(file, permissions));
  }

  @Override
  public void force(Path file) throws FileOpsException {
    forceChannel("flush", file);
  }

  @Override
  public void forceDirectory(Path directory) throws FileOpsException {
    if (stat(realPath(directory)).type() != FileStat.Type.DIRECTORY) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "flush directory", directory, "not a directory");
    }
    forceChannel("flush directory", directory);
  }

  /** Flushing needs a descriptor, not the right to write: a directory opens for reading only. */
  private static void forceChannel(String operation, Path path) throws FileOpsException {
    call(
        operation,
        path,
        () -> {
          try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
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
    call(
        "move",
        source,
        () ->
            Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING));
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
    } catch (IOException | UnsupportedOperationException e) {
      throw new FileOpsException(FileOpsException.Kind.OTHER, operation, path, e.toString(), e);
    }
  }
}
