package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceFilesTest {
  /** A folder has such a name while it goes to another volume. */
  @Test
  void whatIsInATransientFolderIsNoFileOfTheWorkspace(@TempDir Path directory) throws IOException {
    WorkspaceFiles files =
        new WorkspaceFiles(directory, directory.toRealPath(), Repositories.workspace(directory));
    String name = ".orgami-" + "0a".repeat(16) + ".tmp";
    assertEquals(Optional.empty(), files.inWorkspace(name + "/a.org"));
    assertEquals(Optional.empty(), files.inWorkspace("notes/" + name + "/deep/a.org"));
  }

  /**
   * Another system may have put into the repository a name that this one cannot give: no system has
   * the character of these, and Windows has no colon either.
   */
  @Test
  void aNameThatTheSystemDoesNotHaveIsLeftAlone(@TempDir Path directory) throws IOException {
    Path real = directory.toRealPath();
    Files.createDirectory(real.resolve("notes"));
    WorkspaceFiles files = new WorkspaceFiles(directory, real, Repositories.workspace(directory));

    assertEquals(Optional.of(directory.resolve("notes/a.org")), files.inWorkspace("notes/a.org"));
    assertEquals(Optional.empty(), files.inWorkspace("notes/a\0b.org"));
    assertEquals(directory.resolve("notes"), files.name("notes/a\0b.org"));
    assertEquals(directory, files.name("a\0b/c.org"));
    assertEquals(directory.resolve("readme.txt"), files.name("readme.txt"));
  }
}
