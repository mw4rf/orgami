package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;
import orgami.store.FaultyDrive;
import orgami.store.FaultyDrive.Fault;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FilePreview;
import orgami.store.FileResult;
import orgami.store.Refusal;
import orgami.store.WriteResult;

/** Undo and Redo of what is done with a file as a whole, among the other steps. */
@ExtendWith(HeadlessFx.class)
class WriterFilesTest {
  private static final Path FILE = FaultyDrive.ORG.resolve("a.org");
  private static final Path RENAMED = FaultyDrive.ORG.resolve("new.org");

  private final WriterDesk desk = desk();

  private static WriterDesk desk() {
    return new WriterDesk(FaultyDrive.of(Map.of("a.org", "* A\n", "b.org", "* B\n")));
  }

  private static FileOperation renaming(WriterDesk desk) {
    return FileOperation.move(desk.current(FILE), RENAMED).orElseThrow();
  }

  private FileResult submit(FileOperation operation) {
    return submit(desk, operation);
  }

  private static FileResult submit(WriterDesk desk, FileOperation operation) {
    FilesOutcome outcome =
        desk.ask(done -> desk.writer.submitFiles(FileCommand.of(operation), done));
    return assertInstanceOf(FilesOutcome.Finished.class, outcome).result();
  }

  @Test
  void aRenameIsUndoneAndMadeAgain() {
    assertInstanceOf(FileResult.Done.class, submit(renaming(desk)));
    assertEquals(Map.of("new.org", "* A\n", "b.org", "* B\n"), desk.shown());

    desk.undo();
    assertEquals(Set.of("a.org", "b.org"), desk.shown().keySet());
    assertFalse(desk.canUndo());
    desk.redo();
    assertEquals(Set.of("new.org", "b.org"), desk.shown().keySet());
    desk.undo();
    assertEquals(Set.of("a.org", "b.org"), desk.shown().keySet());
    assertTrue(desk.canRedo());
  }

  @Test
  void aFileComesBackFromTheTrash() {
    FileOperation trash = FileOperation.trash(desk.current(FILE)).orElseThrow();
    assertInstanceOf(FileResult.Done.class, submit(trash));
    assertEquals(Set.of("b.org"), desk.shown().keySet());

    desk.undo();
    assertEquals("* A\n", desk.shown().get("a.org"));
  }

  @Test
  void aWriteBeforeARenameIsUndoneAfterIt() {
    Change change = Change.tags(desk.entries("A").getFirst(), List.of("x"));
    desk.<Outcome>ask(done -> desk.writer.submit(change, done));
    String tagged = desk.shown().get("a.org");
    assertInstanceOf(FileResult.Done.class, submit(renaming(desk)));
    assertEquals(tagged, desk.shown().get("new.org"));

    desk.undo();
    assertEquals(tagged, desk.shown().get("a.org"));
    desk.undo();
    assertEquals("* A\n", desk.shown().get("a.org"));
    desk.redo();
    desk.redo();
    assertEquals(tagged, desk.shown().get("new.org"));
  }

  @Test
  void theUndoGoesBackThroughNamesThatWereTakenAgain() {
    submit(renaming(desk));
    submit(FileOperation.move(desk.current(FaultyDrive.ORG.resolve("b.org")), FILE).orElseThrow());
    assertEquals("* B\n", desk.shown().get("a.org"));

    desk.undo();
    desk.undo();
    assertEquals(Map.of("a.org", "* A\n", "b.org", "* B\n"), desk.shown());
  }

  @Test
  void aQuestionAndARefusalLeaveNoStep() {
    FileCommand command =
        FileCommand.of(
            FileOperation.move(desk.current(FILE), FaultyDrive.ORG.resolve("B.org")).orElseThrow());
    FilePreview preview = desk.ask(done -> desk.writer.rehearseFiles(command, done));
    assertInstanceOf(FilePreview.Refused.class, preview);

    FileResult.NothingDone refused =
        assertInstanceOf(FileResult.NothingDone.class, submit(command.operation()));
    assertEquals(
        List.of(Refusal.Plain.FILE_EXISTS),
        assertInstanceOf(WriteResult.Refused.class, refused.why()).reasons());
    assertFalse(desk.canUndo());
  }

  /** Whatever fails once during an undo, the file is under one name, and the steps agree. */
  @Test
  void anUndoThatFailsLeavesAStep() {
    int calls;
    int from;
    int retried = 0;
    {
      WriterDesk whole = desk();
      submit(whole, renaming(whole));
      from = whole.drive.calls();
      whole.undo();
      calls = whole.drive.calls();
    }
    assertTrue(calls - from > 20, "nothing was tried");
    for (int call = from; call < calls; call++) {
      WriterDesk one = desk();
      submit(one, renaming(one));
      one.drive.fail(call, Fault.WITHOUT_EFFECT);
      one.undo();
      one.drive.heal();
      one.look();
      one.settle();

      String story = one.drive.describe(call);
      assertEquals(2, one.drive.texts().size(), story);
      assertTrue(one.drive.texts().containsValue("* A\n"), story);
      boolean undone = one.drive.texts().containsKey("a.org");
      assertTrue(undone ? one.canRedo() : !one.told.isEmpty(), story);
      if (undone) {
        one.redo();
      } else {
        one.undo();
      }
      // A backup or a journal that failed once stops every write until the next start, and an undo
      // that was made leads back.
      assertEquals(2, one.drive.texts().size(), story);
      assertTrue(one.drive.texts().containsValue("* A\n"), story);
      retried += undone == one.drive.texts().containsKey("new.org") ? 1 : 0;
    }
    assertTrue(retried > 10, retried + " were made at the second attempt");
  }
}
