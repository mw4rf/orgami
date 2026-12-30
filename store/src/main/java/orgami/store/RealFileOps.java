package orgami.store;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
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
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * {@link FileOps} on the file system of the machine. The only class of the application allowed to
 * use a file-writing API (plan/SAFETY.md §10).
 *
 * <p>Where files have no POSIX permissions, which is Windows, {@link Guarantee} says what is
 * missing: a file has no identity, the names of a directory cannot be flushed, and a volume may
 * have no access lists. Where it has them, they do what the permissions do elsewhere. Nothing of
 * this applies where there are POSIX permissions: there, what fails is a failure.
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
  public byte[] read(Path file, long position, int length) throws FileOpsException {
    return call(
        "read",
        file,
        () -> {
          try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            ByteBuffer buffer =
                ByteBuffer.allocate(Math.clamp(channel.size() - position, 0, length));
            while (buffer.hasRemaining()
                && channel.read(buffer, position + buffer.position()) >= 0) {
              // The next part.
            }
            return Arrays.copyOf(buffer.array(), buffer.position());
          }
        });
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

  private static FileStat describe(Path path) throws IOException {
    return describe(
        () -> Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS),
        path.getFileSystem().supportedFileAttributeViews().contains("dos")
            ? Optional.of(() ->
                Files.readAttributes(path, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS))
            : Optional.empty());
  }

  /**
   * Without identity. The attribute "read-only" of Windows is all there is of permissions, and it
   * says something of regular files alone: of nothing else is it asked. Linux has it too, and
   * cannot give it of a link.
   */
  static FileStat describe(
      Call<BasicFileAttributes> basic, Optional<Call<DosFileAttributes>> withReadOnly)
      throws IOException {
    BasicFileAttributes attributes = basic.run();
    if (attributes.isRegularFile() && withReadOnly.isPresent()) {
      // All of the description is of one moment.
      attributes = withReadOnly.get().run();
    }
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
  public Instant created(Path path) throws FileOpsException {
    return call(
        "stat",
        path,
        () ->
            Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                .creationTime()
                .toInstant());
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
    if (posix) {
      call("create", file, () -> Files.createFile(file, permissions(PRIVATE_FILE)));
    } else {
      createWithAccess("create", file, () -> Files.createFile(file), RealFileOps::makePrivate);
    }
  }

  @Override
  public void createDirectory(Path directory) throws FileOpsException {
    if (posix) {
      call(
          "create directory",
          directory,
          () -> Files.createDirectory(directory, permissions(PRIVATE_DIRECTORY)));
    } else {
      createWithAccess(
          "create directory",
          directory,
          () -> Files.createDirectory(directory),
          RealFileOps::makePrivateDirectory);
    }
  }

  @Override
  public void createSymbolicLink(Path link, String target) throws FileOpsException {
    call(
        "create link",
        link,
        () -> Files.createSymbolicLink(link, link.getFileSystem().getPath(target)));
  }

  private static FileAttribute<?> permissions(Set<PosixFilePermission> permissions) {
    return PosixFilePermissions.asFileAttribute(permissions);
  }

  @Override
  public void createLike(Path file, Path model) throws FileOpsException {
    if (posix) {
      create(file);
      return;
    }
    createWithAccess(
        "create", file, () -> Files.createFile(file), made -> copyAccess(accessOf(model), made));
  }

  @Override
  public boolean keepsAccess(Path directory) throws FileOpsException {
    return posix || call("look at the volume of", directory, () -> hasAccessLists(directory));
  }

  private static boolean hasAccessLists(Path path) throws IOException {
    return Files.getFileStore(path).supportsFileAttributeView(AclFileAttributeView.class);
  }

  // Access lists, where there are no POSIX permissions.

  private interface AccessRule {
    void apply(AclFileAttributeView made) throws IOException;
  }

  /** What was created without the access that it should have is removed: it is still empty. */
  private static void createWithAccess(
      String operation, Path path, Call<Path> creation, AccessRule rule) throws FileOpsException {
    call(
        operation,
        path,
        () -> {
          boolean lists = hasAccessLists(path.toAbsolutePath().getParent());
          creation.run();
          if (lists) {
            try {
              rule.apply(accessOf(path));
            } catch (IOException | RuntimeException e) {
              try {
                Files.deleteIfExists(path);
              } catch (IOException again) {
                e.addSuppressed(again);
              }
              throw e;
            }
          }
          return path;
        });
  }

  private static AclFileAttributeView accessOf(Path path) throws IOException {
    AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
    if (view == null) {
      throw new IOException("the access list cannot be read");
    }
    return view;
  }

  static void makePrivate(AclFileAttributeView file) throws IOException {
    setAccess(file, List.of(everythingFor(file.getOwner()).build()));
  }

  /** What other programs create in it is as private. */
  static void makePrivateDirectory(AclFileAttributeView directory) throws IOException {
    setAccess(
        directory,
        List.of(
            everythingFor(directory.getOwner())
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                .build()));
  }

  private static AclEntry.Builder everythingFor(UserPrincipal owner) {
    return AclEntry.newBuilder()
        .setType(AclEntryType.ALLOW)
        .setPrincipal(owner)
        .setPermissions(EnumSet.allOf(AclEntryPermission.class));
  }

  /**
   * Gives a file the access list and the owner of another one. If its directory has given it the
   * same, nothing is set, and it goes on following its directory. The owner comes last: who gives a
   * file away may no longer be allowed to change its list.
   */
  static void copyAccess(AclFileAttributeView model, AclFileAttributeView made) throws IOException {
    List<AclEntry> list = model.getAcl();
    if (!made.getAcl().equals(list)) {
      setAccess(made, list);
    }
    UserPrincipal owner = model.getOwner();
    if (!made.getOwner().equals(owner)) {
      made.setOwner(owner);
      if (!made.getOwner().equals(owner) || !made.getAcl().equals(list)) {
        throw new IOException("the owner of the file could not be kept");
      }
    }
  }

  /** A system may add to a list what the directory hands on: it is read again. */
  private static void setAccess(AclFileAttributeView view, List<AclEntry> list) throws IOException {
    view.setAcl(list);
    if (!view.getAcl().equals(list)) {
      throw new IOException("the access list was not set as asked");
    }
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

  /** The JDK does it on macOS and Windows; on Linux it does nothing and does not say so. */
  @Override
  public void setCreated(Path file, Instant created) throws FileOpsException {
    call(
        "set creation time of",
        file,
        () -> {
          Files.getFileAttributeView(file, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS)
              .setTimes(null, null, FileTime.from(created));
          return file;
        });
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

  @Override
  public void link(Path file, Path name) throws FileOpsException {
    if (!isFile(file)) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "link", file, "this is not a regular file");
    }
    call("link", name, () -> Files.createLink(name, file));
  }

  @Override
  public boolean sameFile(Path one, Path other) throws FileOpsException {
    // Files.isSameFile follows links: a symbolic link would be the same as its target.
    return isFile(one) && isFile(other) && call("compare", one, () -> Files.isSameFile(one, other));
  }

  private boolean isFile(Path path) throws FileOpsException {
    return stat(path).type() == FileStat.Type.FILE;
  }

  @Override
  public void rename(Path source, Path target) throws FileOpsException {
    stat(source);
    if (target.startsWith(source) && !target.equals(source)) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "rename", source, "the target is inside it");
    }
    if (exists(target) && !isSameName(source, target)) {
      throw new FileOpsException(
          FileOpsException.Kind.ALREADY_EXISTS, "rename", target, "the name is taken");
    }
    call(
        "rename",
        source,
        () -> {
          try {
            // Without this option, the JDK copies between two volumes, where a stop shows.
            return Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
          } catch (AtomicMoveNotSupportedException e) {
            throw e;
          } catch (IOException e) {
            if (!posix && mayBeInUse(e)) {
              throw new FileInUseException(source, e);
            }
            throw e;
          }
        });
  }

  /** The same file under two names of the same directory that differ by their letter case only. */
  private static boolean isSameName(Path source, Path target) throws FileOpsException {
    return FileNames.alike(source, target)
        && call("compare", source, () -> Files.isSameFile(source, target));
  }

  @Override
  public boolean sameVolume(Path one, Path other) throws FileOpsException {
    return call(
        "look at the volume of",
        one,
        () -> Files.getFileStore(one).equals(Files.getFileStore(other)));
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

  @Override
  public void deleteDirectory(Path directory) throws FileOpsException {
    if (stat(directory).type() != FileStat.Type.DIRECTORY) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER, "delete directory", directory, "not a directory");
    }
    call(
        "delete directory",
        directory,
        () -> {
          Files.delete(directory);
          return directory;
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

  interface Call<T> {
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
    } catch (AtomicMoveNotSupportedException e) {
      throw new FileOpsException(
          FileOpsException.Kind.OTHER_VOLUME,
          operation,
          path,
          "the target is on another volume",
          e);
    } catch (FileInUseException e) {
      throw new FileOpsException(
          FileOpsException.Kind.IN_USE, operation, path, e.getMessage(), e.getCause());
    } catch (IOException | UnsupportedOperationException e) {
      throw new FileOpsException(FileOpsException.Kind.OTHER, operation, path, e.toString(), e);
    }
  }
}
