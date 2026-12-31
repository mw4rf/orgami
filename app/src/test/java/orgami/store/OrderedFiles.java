package orgami.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Reads the files of a test in turn with the writes of the application. A test that waits for a
 * write looks at the file again and again, and on Windows a look is enough to have the write
 * refused. It is in the package of the store, whose turns no program can reach.
 */
public final class OrderedFiles {
  private OrderedFiles() {}

  /** Returns the bytes of a file, links followed. */
  public static byte[] read(Path file) {
    FileOps ops = OrderedFileOps.system();
    try {
      return ops.read(ops.realPath(file));
    } catch (FileOpsException e) {
      throw new UncheckedIOException(new IOException(e));
    }
  }
}
