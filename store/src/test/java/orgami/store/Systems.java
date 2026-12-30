package orgami.store;

import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;

/** For the tests on the real file system, which run on macOS, Linux and Windows. */
final class Systems {
  static final boolean POSIX = new RealFileOps().posix();

  private Systems() {}

  /** Leaves the test out on Windows, and says why. */
  static void needPosix() {
    assumeTrue(POSIX, "Windows has no POSIX permissions, no identity of a file and no pipe");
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
