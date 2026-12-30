package orgami.app.links;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import orgami.app.session.SessionState;
import orgami.engine.preferences.AttachPreferences;

/**
 * Says which files a link may have the system open: regular files of the workspace with one of the
 * extensions that are allowed. orgami never runs code from a link, and a list of what runs code is
 * never complete, so whatever is not known to be a document is refused.
 *
 * @param roots the folders of the workspace
 * @param preferences which extensions the user has added
 */
public record AttachedFile(List<Path> roots, AttachPreferences preferences) {
  /** What becomes of a file. */
  public sealed interface Look {
    /**
     * It may be opened.
     *
     * @param real its path without symbolic links, which is the one to open
     */
    record Allowed(Path real) implements Look {}

    /**
     * It may not.
     *
     * @param extension that of its name if this is the reason, or an empty text
     */
    record Refused(Reason reason, String extension) implements Look {}
  }

  /** Why a file is not opened. */
  public enum Reason {
    /** A folder, a device, or nothing. */
    NO_FILE,
    /** It is not in the workspace, whatever leads to it. */
    OUTSIDE,
    /** Its name has a hidden character that makes a program look like a document. */
    MISLEADING_NAME,
    /** Its name does not end with a plain extension. */
    NO_EXTENSION,
    /** Its extension is that of a program, which no preference allows. */
    PROGRAM,
    /** Its extension is not an allowed one, but the user may allow it. */
    NOT_ALLOWED
  }

  public AttachedFile {
    roots = List.copyOf(roots);
  }

  /** The rule for the workspace and the preferences of a state. */
  public static AttachedFile of(SessionState state) {
    return new AttachedFile(state.content().roots(), state.preferences().attach());
  }

  /** Looks at a file, and at the one that it leads to if it is a symbolic link. */
  public Look look(Path file) {
    try {
      Path real = file.toRealPath();
      if (!Files.isRegularFile(real)) {
        return refused(Reason.NO_FILE);
      }
      if (!LinkedFiles.isReallyInside(roots, real)) {
        return refused(Reason.OUTSIDE);
      }
      if (isMisleading(file) || isMisleading(real)) {
        return refused(Reason.MISLEADING_NAME);
      }
      return byExtension(real);
    } catch (IOException e) {
      return refused(Reason.NO_FILE);
    }
  }

  private Look byExtension(Path real) {
    String name = real.getFileName().toString();
    // Of several extensions the last one counts, as for the systems. A dot or a blank at the end is
    // no part of one: Windows leaves it out of the name, and what is before it would count.
    int dot = name.lastIndexOf('.');
    String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
    if (dot <= 0 || !AttachPreferences.isExtension(extension)) {
      return refused(Reason.NO_EXTENSION);
    }
    if (preferences.opens(extension)) {
      return new Look.Allowed(real);
    }
    return new Look.Refused(
        AttachPreferences.PROGRAMS.contains(extension) ? Reason.PROGRAM : Reason.NOT_ALLOWED,
        extension);
  }

  private static Look refused(Reason reason) {
    return new Look.Refused(reason, "");
  }

  /** Whether a name has a character that changes the direction of the text and is not seen. */
  private static boolean isMisleading(Path file) {
    return file.getFileName()
        .toString()
        .chars()
        .anyMatch(c ->
            c == 0x061C
                || c == 0x200E
                || c == 0x200F
                || c >= 0x202A && c <= 0x202E
                || c >= 0x2066 && c <= 0x2069);
  }
}
