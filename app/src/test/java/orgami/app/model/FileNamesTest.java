package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class FileNamesTest {
  private static final Path WORK = Path.of("/x/work").toAbsolutePath();
  private static final Path HOME = Path.of("/x/home").toAbsolutePath();

  /** A path as the system writes it. */
  private static String written(String path) {
    return Path.of(path).toString();
  }

  /** On Windows with the letter of a drive. */
  private static String rooted(String path) {
    return Path.of(path).toAbsolutePath().toString();
  }

  @Test
  void aFileHasItsPathInItsFolder() {
    assertEquals(written("a.org"), FileNames.of(List.of(WORK), WORK.resolve("a.org")));
    assertEquals(written("deep/a.org"), FileNames.of(List.of(WORK), WORK.resolve("deep/a.org")));
    assertEquals(
        rooted("/y/a.org"), FileNames.of(List.of(WORK), Path.of("/y/a.org").toAbsolutePath()));
    assertEquals(rooted("/y/a.org"), FileNames.of(List.of(), Path.of("/y/a.org").toAbsolutePath()));
  }

  @Test
  void severalFoldersAreNamedAndTwoOfOneNameAreToldApart() {
    List<Path> two = List.of(WORK, HOME, WORK.resolve("inner"));
    assertEquals(written("work/a.org"), FileNames.of(two, WORK.resolve("a.org")));
    assertEquals(written("home/a.org"), FileNames.of(two, HOME.resolve("a.org")));
    assertEquals(written("inner/a.org"), FileNames.of(two, WORK.resolve("inner/a.org")));

    Path other = Path.of("/y/work").toAbsolutePath();
    assertEquals(
        rooted("/x/work/a.org"), FileNames.of(List.of(WORK, other), WORK.resolve("a.org")));
    assertEquals(
        rooted("/y/work/a.org"), FileNames.of(List.of(WORK, other), other.resolve("a.org")));
  }
}
