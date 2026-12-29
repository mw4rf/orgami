package orgami.orgcore.bench;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes a workspace of synthetic files, of the size in the budget of plan/ARCHITECTURE.md §8, in
 * the directory that it is given. Always the same bytes.
 */
public final class SyntheticWorkspace {
  static final int FILES = 200;
  static final int LINES = 1_000;

  private SyntheticWorkspace() {}

  public static void main(String[] arguments) throws IOException {
    write(Path.of(arguments[0]), FILES, LINES);
  }

  static void write(Path directory, int files, int lines) throws IOException {
    Files.createDirectories(directory);
    for (int number = 1; number <= files; number++) {
      Files.writeString(
          directory.resolve("bench" + number + ".org"), SyntheticAgenda.ofLines(lines, number));
    }
  }
}
