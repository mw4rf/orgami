package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.store.WorkspaceFolder;

/** What keeps the session from creating a folder, whoever asks. */
@ExtendWith(HeadlessFx.class)
class FolderSessionTest {
  private static final LocalDate DAY = LocalDate.of(2026, 12, 2);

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
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
    return files.open();
  }

  private static FolderOutcome create(Session session, Path folder) {
    AtomicReference<FolderOutcome> end = new AtomicReference<>();
    session.createFolder(folder, DAY, end::set);
    HeadlessFx.waitUntil("end", () -> end.get() != null);
    return end.get();
  }

  @Test
  void aFolderThatIsNamedIsCreatedWithWhatIsMissingOnTheWay() {
    Path folder = files.root().resolve("a/b/notes");
    assertEquals(
        new FolderOutcome.Present(folder),
        create(open("[notes]\nroots = [\"a/b/notes\"]\n"), folder));
    assertTrue(Files.isDirectory(folder));
  }

  @Test
  void toKeepAFolderCreatesNone() throws IOException {
    Path folder = files.root().resolve("notes");
    Session session = open("[notes]\nroots = [\"notes\"]\n");
    AtomicReference<FolderOutcome> end = new AtomicReference<>();
    session.keepFolder(folder, DAY, end::set);
    HeadlessFx.waitUntil("end", () -> end.get() != null);
    assertEquals(new FolderOutcome.Missing(), end.getAndSet(null));
    assertFalse(Files.exists(folder));

    Files.createDirectory(folder);
    session.keepFolder(folder, DAY, end::set);
    HeadlessFx.waitUntil("end", () -> end.get() != null);
    assertEquals(new FolderOutcome.Present(folder), end.get());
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
  void aFolderOutsideIsRefusedAlsoIfItIsNamed() {
    Path folder = directory.resolve("elsewhere");
    assertEquals(
        new FolderOutcome.Refused(WorkspaceFolder.Reason.OUTSIDE_WORKSPACE),
        create(open("[notes.daily]\ndirectory = \"../elsewhere\"\n"), folder));
    assertFalse(Files.exists(folder));
  }

  @ParameterizedTest
  @ValueSource(strings = {"a/b/other", "a/b", "a", "a/b/notes/deeper", "log/deeper", "2026"})
  void aFolderThatIsNotNamedIsRefused(String name) {
    Session session =
        open("[notes]\nroots = [\"a/b/notes\"]\n[notes.daily]\ndirectory = \"log\"\n");
    assertEquals(new FolderOutcome.NotNamed(), create(session, files.root().resolve(name)));
    for (String none : List.of("a", "log", "2026")) {
      assertFalse(Files.exists(files.root().resolve(none)));
    }
  }

  /**
   * Where the paths of the system ignore the case, as on Windows, it is the folder that is named.
   */
  @Test
  void aNameInOtherLettersIsTheFolderOnlyWhereTheSystemSaysSo() {
    Path named = files.root().resolve("a/b/notes");
    Path asked = files.root().resolve("A/b/notes");
    boolean same = asked.equals(named);
    assertEquals(
        same ? new FolderOutcome.Present(asked) : new FolderOutcome.NotNamed(),
        create(open("[notes]\nroots = [\"a/b/notes\"]\n"), asked));
    assertEquals(same, Files.exists(named));
  }

  @ParameterizedTest
  @CsvSource({
    "'mode = \"file-per-day\"',                                   journal",
    "'mode = \"datetree\"\ndatetree_file = \"desk/log/d.org\"',   desk/log",
    "'file_name = \"{yyyy}/{MM}/{dd}.org\"',                       journal/2026/12"
  })
  void theFolderOfTheNoteOfADayIsNamed(String settings, String name) {
    Path folder = files.root().resolve(name);
    assertEquals(
        new FolderOutcome.Present(folder),
        create(open("[notes.daily]\n" + settings + "\n"), folder));
    assertTrue(Files.isDirectory(folder));
  }

  @ParameterizedTest
  @CsvSource({
    "weekly,  'mode = \"file\"\ndirectory = \"w/{x}\"',              'w/{x}'",
    "weekly,  'mode = \"file\"\nfile_name = \"{xxxx}/{ww}.org\"',    journal/2026",
    "monthly, 'mode = \"datetree\"\ndatetree_file = \"m/d.org\"',  m",
    "yearly,  'mode = \"file\"\ndirectory = \"y\"',                  y"
  })
  void theFolderOfTheNoteOfAPeriodIsNamed(String period, String settings, String name) {
    Path folder = files.root().resolve(name);
    String table = "[notes." + period + "]\n" + settings + "\n";
    assertEquals(new FolderOutcome.Present(folder), create(open(table), folder));
  }

  @Test
  void withoutDailyNotesTheirFolderIsNotNamed() {
    Path folder = files.root().resolve("journal");
    assertEquals(
        new FolderOutcome.NotNamed(), create(open("[notes.daily]\nmode = \"off\"\n"), folder));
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

  /** The folder of orgami itself may be in the workspace; none is made in it, however named. */
  @ParameterizedTest
  @ValueSource(strings = {"data", "data/notes", "data/a/b", "link/notes"})
  void noFolderIsMadeAmongTheFilesOfOrgami(String name) throws IOException {
    Path root = files.root().getParent();
    Path data = files.preferencesFile().getParent();
    // Windows makes a link to a folder only if the folder is there.
    Files.createDirectories(data);
    Systems.link(root.resolve("link"), data);
    files.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(root)
            + "]\n[notes]\nroots = [\""
            + name
            + "\"]\n");
    Session session = files.open();

    assertEquals(
        new FolderOutcome.NotStarted(ReportOutcome.Reason.OWN_FOLDER),
        create(session, root.resolve(name)));
    assertFalse(Files.exists(data.resolve("notes")));
    assertFalse(Files.exists(data.resolve("a")));
  }
}
