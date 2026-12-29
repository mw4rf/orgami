package orgami.engine.ical;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The file system as {@link CalendarFile} needs it. Only the store may write files (plan/SAFETY.md
 * §10), so an implementation goes through it.
 *
 * <p>The messages of the exceptions hold paths and reasons, never content.
 */
public interface CalendarStorage {
  /** What a path names, a symbolic link being described itself. */
  sealed interface Found {
    /** Nothing has this name. */
    record Nothing() implements Found {}

    /** A regular file. */
    record File(byte[] content) implements Found {
      /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
      @Override
      public String toString() {
        return "File[size=" + content.length + "]";
      }
    }

    record Directory() implements Found {}

    /** A symbolic link, wherever it leads. */
    record Link() implements Found {}

    /** A pipe, a socket or a device. */
    record Other() implements Found {}
  }

  Found look(Path path) throws IOException;

  /**
   * Creates or replaces a file as a whole: the content goes to a new file of the same directory,
   * which is flushed and then renamed. The directory must exist.
   *
   * @param expected the content of the file to replace; nothing if there must be none
   * @throws IOException if the path does not name, just before the rename, a regular file with this
   *     content, or nothing if none is expected, and then the file is as it was; or if the file was
   *     not written, or that could not be confirmed
   */
  void write(Path path, byte[] content, Optional<byte[]> expected) throws IOException;
}
