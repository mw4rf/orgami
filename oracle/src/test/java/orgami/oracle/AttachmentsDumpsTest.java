package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The dumps of the attachments family are complete; the engine compares them. Needs no Emacs. */
class AttachmentsDumpsTest {
  private static final String DUMP = ".attachments";

  @Test
  void everyWorkspaceHasOneDumpAndEveryDumpHasAWorkspace() throws IOException {
    try (Stream<Path> entries = Files.list(directory())) {
      List<String> dumps =
          entries
              .map(path -> path.getFileName().toString())
              .filter(name -> name.endsWith(DUMP))
              .map(name -> name.substring(0, name.length() - DUMP.length()))
              .sorted()
              .toList();

      assertEquals(workspaces(), dumps, "run ./og oracle --update (oracle/README.md)");
    }
  }

  @ParameterizedTest
  @MethodSource("workspaces")
  void aDumpNamesTheOrgFilesOfItsWorkspace(String name) throws IOException {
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
              .map(file -> workspace.relativize(file).toString().replace('\\', '/'))
              .filter(file -> file.endsWith(".org"))
              .sorted()
              .toList(),
          named);
    }
  }

  static List<String> workspaces() throws IOException {
    try (Stream<Path> entries = Files.list(directory())) {
      return entries
          .filter(Files::isDirectory)
          .map(path -> path.getFileName().toString())
          .sorted()
          .toList();
    }
  }

  private static Path directory() {
    return OracleFiles.directory().resolve(OracleFiles.ATTACHMENTS);
  }
}
