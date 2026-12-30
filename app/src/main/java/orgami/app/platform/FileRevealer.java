package orgami.app.platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.store.FileLook;
import orgami.store.Log;
import orgami.store.LogValue;

/** Shows a file or a folder in the file manager of the system, which opens nothing of it. */
@FunctionalInterface
public interface FileRevealer {
  /** What became of it. */
  enum Answer {
    SHOWN,
    /** Nothing has this name any more, or a file has that of the folder; nothing was asked. */
    GONE,
    /** The file manager could not be started. */
    NOT_STARTED
  }

  /**
   * Shows it. Not on the JavaFX Application Thread, as the disk is looked at.
   *
   * @param path absolute
   * @param isFolder whether it was a folder when it was seen last
   */
  Answer reveal(Path path, boolean isFolder);

  /** Shows nothing, as long as the application has set no other one. */
  FileRevealer NONE = (_, _) -> Answer.NOT_STARTED;

  /** That of the system. No test may use it, as it starts another program. */
  FileRevealer SYSTEM = checked(OperatingSystem.current(), FileRevealer::start);

  /** Starts a program, or fails to. */
  @FunctionalInterface
  interface Starter {
    void start(List<String> command) throws IOException;
  }

  /**
   * Returns a revealer that looks at the disk just before it asks: the sidebar may show what was
   * there a moment ago, and a system that is given a file in the place of a folder opens it with
   * the program of that file.
   */
  static FileRevealer checked(OperatingSystem system, Starter starter) {
    return (path, isFolder) -> {
      Optional<List<String>> command = command(system, path, isFolder);
      if (command.isEmpty()) {
        return Answer.GONE;
      }
      try {
        starter.start(command.get());
        return Answer.SHOWN;
      } catch (IOException e) {
        // Its message has the path.
        Log.of(FileRevealer.class)
            .warning("The file manager was not started: {0}", LogValue.type(e));
        return Answer.NOT_STARTED;
      }
    };
  }

  private static void start(List<String> command) throws IOException {
    new ProcessBuilder(command)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /**
   * Returns the program and its arguments, or nothing if what was seen is not there. No shell reads
   * them, and an absolute path begins with no hyphen. On Linux nothing common to all desktops
   * selects a file: its folder is shown, by its real path, which is that of a folder and of no
   * link.
   */
  private static Optional<List<String>> command(
      OperatingSystem system, Path path, boolean isFolder) {
    if (isFolder ? FileLook.folder(path).isEmpty() : !FileLook.isThere(path)) {
      return Optional.empty();
    }
    return switch (system) {
      case MACOS -> Optional.of(List.of("/usr/bin/open", "-R", path.toString()));
      case WINDOWS -> Optional.of(List.of("explorer.exe", "/select,", path.toString()));
      case LINUX ->
          FileLook.folder(isFolder ? path : path.getParent())
              .map(folder -> List.of("xdg-open", folder.toString()));
    };
  }
}
