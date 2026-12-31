package orgami.engine.git;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Looks for a program in the directories of the search path. The system would do it too, but
 * Windows looks first where orgami is and where it was started, and a program of that name there
 * must not run.
 */
final class SearchPath {
  private SearchPath() {}

  /**
   * Returns the program of this machine that a name stands for.
   *
   * @param path directories, or null for none
   */
  static Optional<String> find(String name, String path) {
    return find(name, path, File.pathSeparator, SearchPath::isProgram);
  }

  /** Whether a text is the whole path of a program. */
  static boolean isProgram(String file) {
    try {
      Path path = Path.of(file);
      // What is not absolute depends on the directory.
      return path.isAbsolute() && Files.isRegularFile(path) && Files.isExecutable(path);
    } catch (InvalidPathException e) {
      return false;
    }
  }

  /**
   * @param path directories, or null for none
   * @param program whether a file is a program
   */
  static Optional<String> find(
      String name, String path, String separator, Predicate<String> program) {
    if (path == null) {
      return Optional.empty();
    }
    return Pattern.compile(Pattern.quote(separator))
        .splitAsStream(path)
        // Windows allows quotation marks around a directory.
        .map(directory -> directory.replace("\"", ""))
        .filter(directory -> !directory.isBlank())
        .flatMap(
            directory -> List.of(name, name + ".exe").stream().map(file -> directory + "/" + file))
        .filter(program)
        .findFirst();
  }
}
