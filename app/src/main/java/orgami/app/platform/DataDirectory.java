package orgami.app.platform;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Where the system keeps the files of an application (plan/ARCHITECTURE.md §9): one directory for
 * the preferences, the backups, the journal and the log, on every system.
 */
public final class DataDirectory {
  private static final String NAME = "orgami";

  private DataDirectory() {}

  /** Returns the directory of this application, which may not exist. */
  public static Path current() {
    return of(OperatingSystem.current(), home(), System::getenv);
  }

  /** Returns the home directory of the user. */
  public static Path home() {
    return Path.of(System.getProperty("user.home"));
  }

  /**
   * @param environment gives the value of a variable, or null if it is not set
   */
  static Path of(OperatingSystem system, Path home, UnaryOperator<String> environment) {
    Path parent =
        switch (system) {
          case MACOS -> home.resolve("Library").resolve("Application Support");
          case WINDOWS ->
              directory(environment.apply("APPDATA"))
                  .orElseGet(() -> home.resolve("AppData").resolve("Roaming"));
          case LINUX ->
              directory(environment.apply("XDG_DATA_HOME"))
                  .orElseGet(() -> home.resolve(".local").resolve("share"));
        };
    return parent.resolve(NAME);
  }

  /** The XDG specification has a path that is not absolute ignored; so is one that is no path. */
  private static Optional<Path> directory(String value) {
    try {
      return Optional.ofNullable(value).map(Path::of).filter(Path::isAbsolute);
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }
}
