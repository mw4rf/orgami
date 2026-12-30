package orgami.app.testing;

import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** For the tests on the real file system, which run on macOS, Linux and Windows. */
public final class Systems {
  private static final boolean POSIX =
      FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

  private Systems() {}

  /**
   * Leaves the test out on Windows.
   *
   * @param missing what the test is about and cannot exist there
   */
  public static void needPosix(String missing) {
    assumeTrue(POSIX, "Windows has " + missing);
  }

  /** Makes a file read-only as the system has it, by permissions or by the attribute. */
  public static void protect(Path file, boolean readOnly) throws IOException {
    if (POSIX) {
      Files.setPosixFilePermissions(
          file, PosixFilePermissions.fromString(readOnly ? "r--r--r--" : "rw-r--r--"));
    } else {
      Files.setAttribute(file, "dos:readonly", readOnly);
    }
  }

  /**
   * Takes from this account the right to read a file or a directory; closing gives it back. Leaves
   * the test out if the account reads it all the same, as an administrator may.
   */
  public static Closeable closed(Path path) throws IOException {
    Closeable open = close(path);
    if (isReadable(path)) {
      open.close();
      return abort("this account reads what nobody has the right to read");
    }
    return open;
  }

  /** Reads it, as the rights that a system tells are not always those that it applies. */
  private static boolean isReadable(Path path) {
    try {
      if (Files.isDirectory(path)) {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
          entries.iterator().hasNext();
        }
      } else {
        try (InputStream in = Files.newInputStream(path)) {
          in.read();
        }
      }
      return true;
    } catch (IOException | DirectoryIteratorException e) {
      return false;
    }
  }

  private static Closeable close(Path path) throws IOException {
    if (POSIX) {
      Set<PosixFilePermission> before = Files.getPosixFilePermissions(path);
      Files.setPosixFilePermissions(path, Set.of());
      return () -> Files.setPosixFilePermissions(path, before);
    }
    AclFileAttributeView view = Files.getFileAttributeView(path, AclFileAttributeView.class);
    List<AclEntry> before = view.getAcl();
    List<AclEntry> without = new ArrayList<>(before);
    // What is denied comes before what is allowed.
    without.addFirst(
        AclEntry.newBuilder()
            .setType(AclEntryType.DENY)
            .setPrincipal(view.getOwner())
            .setPermissions(AclEntryPermission.READ_DATA)
            .build());
    view.setAcl(without);
    return () -> view.setAcl(before);
  }

  /**
   * Puts the lock of Emacs beside a file: a link, or on Windows a regular file, as Emacs does
   * itself where it can make no link.
   *
   * @param content who holds it, as {@code USER@HOST.PID:BOOT}
   */
  public static Path lock(Path file, String content) throws IOException {
    Path lock = file.getParent().toRealPath().resolve(".#" + file.getFileName());
    // The target of a link has no colon on Windows.
    return FileSystems.getDefault().getSeparator().equals("/")
        ? Files.createSymbolicLink(lock, Path.of(content))
        : Files.writeString(lock, content);
  }

  /** Makes a symbolic link, or leaves the test out if this account may not on Windows. */
  public static Path link(Path link, Path target) throws IOException {
    try {
      return Files.createSymbolicLink(link, target);
    } catch (FileSystemException e) {
      if (POSIX) {
        throw e;
      }
      return abort("Windows lets only some accounts make symbolic links");
    }
  }
}
