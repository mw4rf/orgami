package orgami.store;

import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * The names of new files. Windows gives some of them to devices, and drops the dots and blanks at
 * the end of others, so that a file would get another name than the one that was asked for, or
 * none. Such a name is refused there, and only there: elsewhere they are names like any other.
 */
final class FileNames {
  /** A device has its name with any extension, in any letter case. */
  private static final Pattern DEVICE =
      Pattern.compile(
          "(CON|PRN|AUX|NUL|CONIN\\$|CONOUT\\$|(COM|LPT)[0-9\u00b9\u00b2\u00b3]) *([.:].*)?",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  /** The colon is among them: behind it is the name of a hidden stream of the file. */
  private static final Pattern FORBIDDEN = Pattern.compile("[\\x00-\\x1f<>:\"/\\\\|?*]");

  private FileNames() {}

  /** Tells whether the system of these files can have a new one of this name. */
  static boolean fit(FileOps ops, Path file) {
    return ops.posix() || fitWindows(file.getFileName().toString());
  }

  static boolean fitWindows(String name) {
    return !name.isEmpty()
        && !name.endsWith(".")
        && !name.endsWith(" ")
        && !FORBIDDEN.matcher(name).find()
        && !DEVICE.matcher(name).matches();
  }
}
