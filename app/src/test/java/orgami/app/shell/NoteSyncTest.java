package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.note.DiscardSheet;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.WrittenPath;
import orgami.engine.sync.GitSync;

/** The text of the editor while the real git works on its file, and after it. */
@ExtendWith(HeadlessFx.class)
class NoteSyncTest {
  private static final String FILE = "* Walk\nTake the long way.\n* Read\nA page.\n* Rest\nNow.\n";
  private static final String TYPED = FILE.replace("long", "short");

  @TempDir private Path directory;
  private TestWorkspace files;
  private TestRepositories repositories;
  private NoteWindow note;

  /**
   * Opens the entry and has git wait before it commits, with something of another file to commit.
   */
  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    repositories = new TestRepositories(directory, files.root(), FILE);
    files.git =
        new GitSync(
            repositories.starter(),
            new GitSync.Limits(Duration.ofSeconds(50), Duration.ofSeconds(50)));
    note =
        new NoteWindow(
            files,
            FILE,
            "[git]\nenabled = true\ncommit = \"manual\"\nsync = \"manual\"\ncommit_message = \"x\"\nrepository = "
                + TestWorkspace.quoted(files.root())
                + "\n");
    files.write("other.org", "* Other\n");
    repositories.hook(
        "pre-commit",
        "touch '"
            + WrittenPath.of(directory.resolve("held"))
            + "'\ni=0\nwhile [ ! -e '"
            + WrittenPath.of(directory.resolve("go"))
            + "' ] && [ $i -lt 900 ]; do sleep 0.05; i=$((i+1)); done");
    note.edit("Walk");
    note.replace("long", "short");
  }

  @AfterEach
  void close() {
    letGo();
    note.close();
    files.close();
  }

  private void startSync() {
    HeadlessFx.run(note.window.commands().get(CommandId.SYNC)::run);
    HeadlessFx.waitUntil("git waits", () -> Files.exists(directory.resolve("held")));
  }

  private void letGo() {
    files.write(directory.resolve("go"), new byte[0]);
  }

  private void endSync() {
    letGo();
    HeadlessFx.waitUntil(
        "end",
        () -> {
          var sync = note.session.syncProperty().get();
          return sync.running().isEmpty() && !sync.records().isEmpty();
        });
    assertTrue(note.session.syncProperty().get().records().getFirst().isGood());
  }

  private void settle() {
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.waitUntil("nothing is saved any more", () -> !note.workbench.notes().isBusy());
    HeadlessFx.awaitLayout(note.scene);
  }

  private void leaveWindow() {
    HeadlessFx.run(note.workbench.notes()::leaveWindow);
    settle();
  }

  private boolean isModified() {
    return NoteWindow.fx(() -> note.editor().isModified());
  }

  private boolean asks() {
    return NoteWindow.fx(
        () -> NoteWindow.all(note.scene.getRoot()).anyMatch(DiscardSheet.class::isInstance));
  }

  @Test
  void aSaveDuringARunIsRefusedWithTheReasonAndTheTextStays() {
    startSync();
    note.run(CommandId.SAVE);
    note.awaitSaid("write.blocked.synchronising");
    settle();
    assertTrue(isModified());
    note.assertFile(FILE);
    endSync();
    settle();
    // The user was told, and has not asked again.
    note.assertFile(FILE);
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(TYPED);
    assertEquals(List.of(), note.banners());
    assertEquals(1, note.saves());
  }

  @Test
  void aSaveThatNobodyAskedForIsMadeAgainWhenTheRunHasEnded() {
    startSync();
    leaveWindow();
    leaveWindow();
    note.assertFile(FILE);
    assertTrue(isModified());
    assertFalse(asks());
    endSync();
    note.awaitSaved();
    note.assertFile(TYPED);
    assertEquals(1, note.saves());
    assertEquals(List.of(), note.banners());
  }

  /** The same text was refused before, which must not count. */
  @Test
  void aSaveThatTheUserAskedForDoesNotStopTheOneThatIsMadeAgain() {
    startSync();
    note.run(CommandId.SAVE);
    note.awaitSaid("write.blocked.synchronising");
    leaveWindow();
    endSync();
    note.awaitSaved();
    note.assertFile(TYPED);
    assertEquals(1, note.saves());
  }

  @Test
  void whatIsTypedAfterTheRefusalIsSavedToo() {
    startSync();
    leaveWindow();
    note.replace("way", "path");
    endSync();
    note.awaitSaved();
    note.assertFile(TYPED.replace("way", "path"));
    assertEquals(1, note.saves());
  }

  @Test
  void leavingTheEditorDuringARunAsks() {
    startSync();
    note.press("note-editor.close");
    HeadlessFx.waitUntil("question", this::asks);
    assertTrue(note.says(note.messages.text("write.blocked.synchronising")));
    note.press("note-editor.leave.keep");
    assertTrue(note.isEditing());
    endSync();
    note.awaitSaved();
    note.assertFile(TYPED);
  }

  /** Nothing is written behind a question that says that the text is not saved. */
  @Test
  void aTextThatIsGivenUpAfterTheRunIsNotWritten() {
    startSync();
    note.press("note-editor.close");
    HeadlessFx.waitUntil("question", this::asks);
    endSync();
    settle();
    note.assertFile(FILE);
    note.press("note-editor.leave.discard");
    settle();
    assertFalse(note.isEditing());
    note.assertFile(FILE);
    assertEquals(0, note.saves());
  }

  @Test
  void aTextThatIsKeptAfterTheRunIsWrittenOnceTheQuestionIsGone() {
    startSync();
    note.press("note-editor.close");
    HeadlessFx.waitUntil("question", this::asks);
    endSync();
    settle();
    note.assertFile(FILE);
    note.press("note-editor.leave.keep");
    note.awaitSaved();
    note.assertFile(TYPED);
  }

  @Test
  void aPullThatChangedTheTextIsAConflict() {
    String pulled = FILE.replace("Take", "Always take");
    repositories.pushFromThere("a.org", pulled);
    startSync();
    leaveWindow();
    endSync();
    note.awaitSaid("note-editor.conflict.title");
    settle();
    note.assertFile(pulled);
    assertEquals(0, note.saves());
    assertTrue(note.text().contains("short"));
    note.press("note-editor.conflict.both");
    note.awaitSaved();
    note.assertFile(pulled.replace("way.\n", "way.\n\nTake the short way.\n"));
    assertEquals(1, note.saves());
  }

  @Test
  void aPullThatChangedTheRestOfTheFileIsNone() {
    String pulled = "* New\n" + FILE.replace("A page", "Two pages");
    repositories.pushFromThere("a.org", pulled);
    startSync();
    leaveWindow();
    endSync();
    note.awaitSaved();
    note.assertFile(pulled.replace("long", "short"));
    assertEquals(1, note.saves());
  }
}
