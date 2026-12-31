package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.history.PastView;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;

/** The versions of a note in the window, from a real repository. */
@ExtendWith(HeadlessFx.class)
class NoteHistoryTest {
  private static final String OLD = "* TODO Walk\nTake the long way.\n* Read\nA page.\n";
  private static final String MIDDLE = "* DONE Walk\nTake the long way.\n* Read\nA page.\n";
  private static final String NEW = MIDDLE + "* Rest\nNow.\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private TestRepositories repositories;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    repositories = new TestRepositories(directory, files.root(), OLD);
    commit(MIDDLE, "Another");
    commit(NEW, "Test");
    files.history =
        where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited());
    note = new NoteWindow(files, NEW, "");
  }

  private void commit(String text, String author) {
    files.write("a.org", text);
    repositories.git(
        files.root(), "-c", "user.name=" + author, "commit", "--quiet", "-am", "change");
  }

  @AfterEach
  void close() {
    note.close();
    files.close();
  }

  private PastView past() {
    return note.workbench.notes().past();
  }

  private void showHistory() {
    note.edit("Read");
    note.run(CommandId.SHOW_HISTORY);
    HeadlessFx.waitUntil(
        "versions", () -> past().versions().size() == 3 && !past().loadingProperty().get());
    HeadlessFx.awaitLayout(note.scene);
  }

  @Test
  void aVersionTakesThePlaceOfTheTextAndGivesItBack() {
    showHistory();
    assertFalse(NoteWindow.fx(() -> past().pastProperty().get()));
    HeadlessFx.run(() ->
        past()
            .open(
                note.file,
                past().versions().get(2).id(),
                new orgami.app.history.Sight.Nothing(),
                new orgami.app.history.Against.Before()));
    HeadlessFx.waitUntil("the past", () -> past().pastProperty().get());
    assertEquals(OLD, NoteWindow.fx(() -> past().reader().text()));
    assertEquals(OLD, NoteWindow.fx(() -> past().textProperty().get().orElseThrow().text()));
    assertTrue(note.says("read only"));
    HeadlessFx.run(past()::backToNow);
    assertEquals("A page.\n", note.text());
    note.assertFile(NEW);
  }
}
