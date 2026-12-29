package orgami.engine.ical;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The file that the export writes. It is created, or replaced if a former export made it, which its
 * first lines tell: {@link CalendarExport#MARKER}, byte for byte. Any other file, a directory and a
 * symbolic link are left alone, and so is everything with the name of an Org file, of an archive,
 * or of what Emacs keeps beside them, whether it exists or not.
 */
public final class CalendarFile {
  /** How a write ended. */
  public sealed interface Result {
    record Written() implements Result {}

    /** Nothing was written, as it is not allowed. */
    record Refused(Reason reason) implements Result {}

    /**
     * The file system failed, or another program changed the file meanwhile.
     *
     * @param message holds paths, never content
     */
    record Failed(String message) implements Result {}
  }

  /** Why a path is refused. */
  public enum Reason {
    /** Only the write gate writes Org files (plan/SAFETY.md). */
    ORG_FILE("ical.refused.org-file"),
    /** A file that no export of orgami made. */
    FOREIGN_FILE("ical.refused.foreign-file"),
    DIRECTORY("ical.refused.directory"),
    SYMBOLIC_LINK("ical.refused.symbolic-link"),
    /** A pipe, a socket or a device. */
    NOT_A_FILE("ical.refused.not-a-file");

    private final String key;

    Reason(String key) {
      this.key = key;
    }

    /** Returns the key of the message that explains it. */
    public String key() {
      return key;
    }
  }

  /** {@code x.org}, {@code x.org_archive}, {@code x.org_archive_2026}, {@code x.org~}, … */
  private static final Pattern ORG_NAME =
      Pattern.compile(
          ".*\\.org(_archive.*)?(~|\\.~[0-9]+~|#)?\\s*",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);

  private static final byte[] MARKER = CalendarExport.MARKER.getBytes(StandardCharsets.US_ASCII);

  private final CalendarStorage storage;

  public CalendarFile(CalendarStorage storage) {
    this.storage = storage;
  }

  /**
   * Writes a calendar at a path, if it may.
   *
   * @throws IllegalArgumentException if the path is not absolute or names no file
   */
  public Result write(Path path, CalendarExport.Calendar calendar) {
    if (!path.isAbsolute() || path.getFileName() == null) {
      throw new IllegalArgumentException("not the absolute path of a file: " + path);
    }
    byte[] content = calendar.text().getBytes(StandardCharsets.UTF_8);
    if (!isOurs(content)) {
      throw new IllegalArgumentException("a calendar without the mark of orgami");
    }
    if (ORG_NAME.matcher(path.getFileName().toString()).matches()) {
      return new Result.Refused(Reason.ORG_FILE);
    }
    try {
      Optional<byte[]> expected;
      switch (storage.look(path)) {
        case CalendarStorage.Found.Nothing _ -> expected = Optional.empty();
        case CalendarStorage.Found.File(byte[] found) -> {
          if (!isOurs(found)) {
            return new Result.Refused(Reason.FOREIGN_FILE);
          }
          expected = Optional.of(found);
        }
        case CalendarStorage.Found.Directory _ -> {
          return new Result.Refused(Reason.DIRECTORY);
        }
        case CalendarStorage.Found.Link _ -> {
          return new Result.Refused(Reason.SYMBOLIC_LINK);
        }
        case CalendarStorage.Found.Other _ -> {
          return new Result.Refused(Reason.NOT_A_FILE);
        }
      }
      storage.write(path, content, expected);
      return new Result.Written();
    } catch (IOException e) {
      return new Result.Failed(e.getMessage());
    }
  }

  private static boolean isOurs(byte[] content) {
    return content.length >= MARKER.length
        && Arrays.equals(content, 0, MARKER.length, MARKER, 0, MARKER.length);
  }
}
