package orgami.engine.ical;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Optional;

/**
 * {@link CalendarStorage} on the disk of the tests. In the application only the store may write a
 * file, so this cannot be production code of the engine (rule A4).
 */
final class DiskStorage implements CalendarStorage {
  @Override
  public Found look(Path path) throws IOException {
    BasicFileAttributes attributes;
    try {
      attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    } catch (NoSuchFileException e) {
      return new Found.Nothing();
    }
    if (attributes.isSymbolicLink()) {
      return new Found.Link();
    }
    if (attributes.isDirectory()) {
      return new Found.Directory();
    }
    return attributes.isRegularFile()
        ? new Found.File(Files.readAllBytes(path))
        : new Found.Other();
  }

  @Override
  public void write(Path path, byte[] content, Optional<byte[]> expected) throws IOException {
    Path temp = Files.createTempFile(path.getParent(), ".orgami-", ".tmp");
    try {
      Files.write(temp, content);
      try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
        channel.force(true);
      }
      boolean same =
          switch (look(path)) {
            case Found.Nothing _ -> expected.isEmpty();
            case Found.File(byte[] found) ->
                expected.filter(before -> Arrays.equals(before, found)).isPresent();
            default -> false;
          };
      if (!same) {
        throw new IOException(path + " was changed by another program");
      }
      Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
