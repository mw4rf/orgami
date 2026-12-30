package orgami.store;

import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** For the tests on the real file system, which run on macOS, Linux and Windows. */
final class Systems {
  static final boolean POSIX = new RealFileOps().posix();

  private Systems() {}

  /** Leaves the test out on Windows, and says why. */
  static void needPosix() {
    assumeTrue(
        POSIX,
        "Windows has no POSIX permissions, no identity of a file and no pipe, and replaces no open file");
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
