package orgami.app.platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import orgami.store.Log;
import orgami.store.LogValue;

/** Shows a file or a folder in the file manager of the system, which opens nothing of it. */
@FunctionalInterface
public interface FileRevealer {
  /**
   * Shows it, and returns whether the file manager could be asked.
   *
   * @param path absolute
   * @param isFolder whether it is a folder
   */
  boolean reveal(Path path, boolean isFolder);

  /** Shows nothing, as long as the application has set no other one. */
  FileRevealer NONE = (_, _) -> false;

  /** That of the system. No test may use it, as it starts another program. */
  FileRevealer SYSTEM =
      (path, isFolder) -> {
        try {
          new ProcessBuilder(command(OperatingSystem.current(), path, isFolder))
              .redirectOutput(ProcessBuilder.Redirect.DISCARD)
              .redirectError(ProcessBuilder.Redirect.DISCARD)
              .start();
          return true;
        } catch (IOException e) {
          // Its message has the path.
          Log.of(FileRevealer.class)
              .warning("The file manager was not started: {0}", LogValue.type(e));
          return false;
        }
      };

  /**
   * Returns the program and its arguments. No shell reads them, and an absolute path begins with no
   * hyphen. On Linux nothing common to all desktops selects a file: its folder is shown.
   */
  static List<String> command(OperatingSystem system, Path path, boolean isFolder) {
    return switch (system) {
      case MACOS -> List.of("/usr/bin/open", "-R", path.toString());
      case WINDOWS -> List.of("explorer.exe", "/select,", path.toString());
      case LINUX -> List.of("xdg-open", (isFolder ? path : path.getParent()).toString());
    };
  }
}
