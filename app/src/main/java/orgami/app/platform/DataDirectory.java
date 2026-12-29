package orgami.app.platform;

import java.nio.file.Path;

/** Where the system keeps the files of an application (plan/ARCHITECTURE.md §9). */
public final class DataDirectory {
  private static final String NAME = "orgami";

  private DataDirectory() {}

  /** Returns the directory of this application, which may not exist. */
  public static Path current() {
    return of(System.getProperty("os.name"), home());
  }

  /** Returns the home directory of the user. */
  public static Path home() {
    return Path.of(System.getProperty("user.home"));
  }

  static Path of(String osName, Path home) {
    return osName.startsWith("Mac")
        ? home.resolve("Library").resolve("Application Support").resolve(NAME)
        : home.resolve(".local").resolve("share").resolve(NAME);
  }
}
