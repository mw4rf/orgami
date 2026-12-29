package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class FileNamesTest {
  private static final Path WORK = Path.of("/x/work");
  private static final Path HOME = Path.of("/x/home");

  @Test
  void aFileHasItsPathInItsFolder() {
    assertEquals("a.org", FileNames.of(List.of(WORK), WORK.resolve("a.org")));
    assertEquals("deep/a.org", FileNames.of(List.of(WORK), WORK.resolve("deep/a.org")));
    assertEquals("/y/a.org", FileNames.of(List.of(WORK), Path.of("/y/a.org")));
    assertEquals("/y/a.org", FileNames.of(List.of(), Path.of("/y/a.org")));
  }

  @Test
  void severalFoldersAreNamedAndTwoOfOneNameAreToldApart() {
    List<Path> two = List.of(WORK, HOME, WORK.resolve("inner"));
    assertEquals("work/a.org", FileNames.of(two, WORK.resolve("a.org")));
    assertEquals("home/a.org", FileNames.of(two, HOME.resolve("a.org")));
    assertEquals("inner/a.org", FileNames.of(two, WORK.resolve("inner/a.org")));

    Path other = Path.of("/y/work");
    assertEquals("/x/work/a.org", FileNames.of(List.of(WORK, other), WORK.resolve("a.org")));
    assertEquals("/y/work/a.org", FileNames.of(List.of(WORK, other), other.resolve("a.org")));
  }
}
