import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;

/** Fingerprints (size, modification time, inode) of the regular files of one directory. */
final class Scan {

  record Print(long size, long modifiedNanos, Object fileKey) {}

  private final Path directory;
  private Map<String, Print> last;

  Scan(Path directory) {
    this.directory = directory;
    this.last = read();
  }

  /** Reports every difference with the previous call. */
  synchronized void compare(Detector.Sink sink) {
    Map<String, Print> now = read();
    now.forEach(
        (name, print) -> {
          Print before = last.get(name);
          if (before == null) {
            sink.event(name, "create");
          } else if (!before.equals(print)) {
            sink.event(name, "modify");
          }
        });
    for (String name : last.keySet()) {
      if (!now.containsKey(name)) {
        sink.event(name, "delete");
      }
    }
    last = now;
  }

  private Map<String, Print> read() {
    Map<String, Print> prints = new HashMap<>();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
      for (Path file : files) {
        try {
          // Follows symbolic links, as the store does (SAFETY.md §6).
          BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
          if (attributes.isRegularFile()) {
            prints.put(
                file.getFileName().toString(),
                new Print(
                    attributes.size(),
                    attributes.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS),
                    attributes.fileKey()));
          }
        } catch (NoSuchFileException e) {
          // Deleted between the listing and the stat, or a dangling link.
        }
      }
    } catch (NoSuchFileException | NotDirectoryException e) {
      return prints; // The directory is gone: everything is reported deleted.
    } catch (DirectoryIteratorException | IOException e) {
      System.err.println("scan failed: " + e);
      return last == null ? prints : last;
    }
    return prints;
  }
}
