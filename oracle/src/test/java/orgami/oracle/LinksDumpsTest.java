package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The dumps of the links family are complete; the engine compares them. Needs no Emacs. */
class LinksDumpsTest {
  private static final String DUMP = ".links";
  private static final String DEMO = "demo";

  /** Where Org opens a link, which has a dump of its own (oracle/README.md). */
  private static final String PLACES = "places";

  @Test
  void everyWorkspaceHasOneDumpAndEveryDumpHasAWorkspace() throws IOException {
    TreeSet<String> workspaces = new TreeSet<>(workspaces());
    workspaces.add(DEMO);
    List<String> dumps =
        list().stream()
            .map(path -> path.getFileName().toString())
            .filter(name -> name.endsWith(DUMP))
            .map(name -> name.substring(0, name.length() - DUMP.length()))
            .toList();

    assertEquals(workspaces, new TreeSet<>(dumps), "run ./og oracle --update (oracle/README.md)");
  }

  @Test
  void theDumpOfPlacesNamesLinksOfItsWorkspace() throws IOException {
    List<String> places =
        Files.readAllLines(directory().resolve(PLACES + ".places")).stream()
            .filter(line -> line.startsWith("place: "))
            .toList();

    assertFalse(places.isEmpty());
    for (String place : places) {
      String file = place.split(" ")[1];
      assertTrue(Files.isRegularFile(directory().resolve(PLACES).resolve(file)), place);
    }
  }

  /** The files are all there, but for those that are outside the workspace on purpose. */
  @ParameterizedTest
  @MethodSource("workspaces")
  void aDumpNamesTheFilesOfItsWorkspace(String name) throws IOException {
    List<String> named =
        Files.readAllLines(directory().resolve(name + DUMP)).stream()
            .filter(line -> line.startsWith("file: "))
            .map(line -> line.substring("file: ".length()))
            .sorted()
            .toList();
    Path workspace = directory().resolve(name);
    try (Stream<Path> files = Files.walk(workspace)) {
      assertEquals(
          files
              .filter(Files::isRegularFile)
              .map(file -> workspace.relativize(file).toString().replace('\\', '/'))
              .filter(file -> !file.startsWith("outside/"))
              .sorted()
              .toList(),
          named);
    }
  }

  /** The demo stands for a real file: its dump has no text of it. */
  @Test
  void theDumpOfTheDemoHasNoText() throws IOException {
    for (String line : Files.readAllLines(directory().resolve(DEMO + DUMP))) {
      assertTrue(
          line.matches(
              "|#.*|workspace: demo|profile: \\S+|file: demo\\.org|asks: create"
                  + "|link: demo\\.org \\d+:\\d+ \\w+ \\S+|(system|external): yes"
                  + "|opens: (demo\\.org|another) (unmoved|new-file|directory|occur \\d+|\\d+:\\d+ \\w+)"
                  + "|fails: (No match for (fuzzy expression|custom ID|coderef)"
                  + "|Cannot find entry with ID|No such file|Invalid search string)"),
          "a line of another form");
    }
  }

  static List<String> workspaces() throws IOException {
    return list().stream()
        .filter(Files::isDirectory)
        .map(path -> path.getFileName().toString())
        .filter(name -> !name.equals(PLACES))
        .toList();
  }

  private static List<Path> list() throws IOException {
    try (Stream<Path> entries = Files.list(directory())) {
      return entries.toList();
    }
  }

  private static Path directory() {
    return OracleFiles.directory().resolve(OracleFiles.LINKS);
  }
}
