package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.store.WorkspaceFolder;

/** What keeps the session from creating a folder, whoever asks. */
@ExtendWith(HeadlessFx.class)
class FolderSessionTest {
  @TempDir private Path directory;
  private TestWorkspace files;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.write("a.org", "* One\n");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private Session open(String settings) {
    files.preferences("[workspace]\nroots = [\"" + files.root() + "\"]\n" + settings);
    return files.open();
  }

  private static FolderOutcome create(Session session, Path folder) {
    AtomicReference<FolderOutcome> end = new AtomicReference<>();
    session.createFolder(folder, end::set);
    HeadlessFx.waitUntil("end", () -> end.get() != null);
    return end.get();
  }

  @Test
  void aFolderOfTheWorkspaceIsCreated() {
    Path folder = files.root().resolve("a/notes");
    assertEquals(new FolderOutcome.Present(folder), create(open(""), folder));
    assertTrue(Files.isDirectory(folder));
  }

  @Test
  void aDryRunCreatesNothing() {
    Path folder = files.root().resolve("notes");
    assertEquals(
        new FolderOutcome.NotStarted(ReportOutcome.Reason.DRY_RUN),
        create(open("[safety]\ndry_run = true\n"), folder));
    assertFalse(Files.exists(folder));
  }

  @Test
  void aFolderElsewhereIsRefused() {
    Path folder = directory.resolve("elsewhere");
    assertEquals(
        new FolderOutcome.Refused(WorkspaceFolder.Reason.OUTSIDE_WORKSPACE),
        create(open(""), folder));
    assertFalse(Files.exists(folder));
  }

  @Test
  void aClosedSessionCreatesNothing() {
    Session session = open("");
    session.close();
    Path folder = files.root().resolve("notes");
    assertEquals(
        new FolderOutcome.NotStarted(ReportOutcome.Reason.CLOSED), create(session, folder));
    assertFalse(Files.exists(folder));
  }
}
