package orgami.cli;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;

/**
 * What the commands do with the names of files: read what an argument names, and print a path. A
 * wrong argument is an {@link IllegalArgumentException} whose message is for the user. Only reads.
 */
public final class CommandFiles {
  private CommandFiles() {}

  /** Says where the first error is and not what it is, since the message quotes the file. */
  public static Preferences preferences(Path base, String argument) {
    PreferencesResult result;
    try {
      result = new PreferencesReader().read(Files.readAllBytes(base.resolve(argument)));
    } catch (InvalidPathException | IOException e) {
      throw new IllegalArgumentException(
          "the preferences cannot be read: " + e.getClass().getSimpleName());
    }
    if (result.hasErrors()) {
      PreferenceProblem first = result.errors().getFirst();
      throw new IllegalArgumentException(
          "the preferences are invalid at line " + first.line() + ", column " + first.column());
    }
    return result.preferences();
  }

  /** The directory itself may be a symbolic link. */
  public static Path directory(Path base, String argument) {
    try {
      Path path = base.resolve(argument);
      if (Files.isDirectory(path)) {
        return path.toRealPath();
      }
    } catch (InvalidPathException | IOException e) {
      // Reported below.
    }
    throw new IllegalArgumentException("not a directory: " + argument);
  }

  /** Writes a path on one line, with {@code /} on every system. */
  public static String printable(Path path) {
    StringBuilder text = new StringBuilder();
    for (Path name : path) {
      text.append(text.isEmpty() ? "" : "/");
      for (char c : name.toString().toCharArray()) {
        if (Character.isISOControl(c)) {
          text.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
        } else {
          text.append(c);
        }
      }
    }
    return text.toString();
  }
}
