package orgami.store;

import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/** For the tests on the real file system, which run on macOS, Linux and Windows. */
final class Systems {
  static final boolean POSIX = new RealFileOps().posix();

  private Systems() {}

  /**
   * Leaves the test out on Windows.
   *
   * @param missing what the test is about and cannot exist there
   */
  static void needPosix(String missing) {
    assumeTrue(POSIX, "Windows has " + missing);
  }

  /** What a test needs that takes from a directory the right to change its names. */
  static final String NO_PROTECTED_DIRECTORY =
      "no effect of the attribute \"read-only\" on what a directory takes";

  /** Makes a file read-only as the system has it, by permissions or by the attribute. */
  static void protect(Path file, boolean readOnly) throws IOException {
    if (POSIX) {
      Files.setPosixFilePermissions(
          file, PosixFilePermissions.fromString(readOnly ? "r--------" : "rw-------"));
    } else {
      Files.setAttribute(file, "dos:readonly", readOnly);
    }
  }

  /**
   * What the lock of Emacs holds, as the target of a link. A path of Windows has no colon: there it
   * has the character by which other systems replace it.
   */
  static Path lockTarget(String content) {
    return Path.of(POSIX ? content : content.replace(':', '\uF022'));
  }

  /** A path as the tests write it: with slashes, and without the drive of Windows. */
  static String name(Path path) {
    String text = path.toString().replace(path.getFileSystem().getSeparator(), "/");
    return path.isAbsolute() ? text.substring(text.indexOf('/')) : text;
  }

  /**
   * Plays another program that replaces a file. Windows refuses it while the file is being read,
   * and such a program tries again.
   */
  static void replace(Path source, Path target) throws IOException, InterruptedException {
    for (int attempt = 1; ; attempt++) {
      try {
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        return;
      } catch (FileSystemException e) {
        if (POSIX || attempt == 100) {
          throw e;
        }
        Thread.sleep(20);
      }
    }
  }

  /** Makes a symbolic link, or leaves the test out if this account may not on Windows. */
  static Path link(Path link, Path target) throws IOException {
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
