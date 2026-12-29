package orgami.app.shell;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.DiffView;
import orgami.app.controls.NoteSheet;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DiffRows.TextRow;
import orgami.app.note.DiscardSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.BackupSheet;
import orgami.orgcore.edit.LineDiff;
import orgami.store.WritePolicy;

/**
 * Saving in the note editor, by the user and by itself, and what another program does meanwhile.
 */
@ExtendWith(HeadlessFx.class)
class NoteSavingTest {
  private static final String FILE =
      """
      * TODO Walk
      :PROPERTIES:
      :CUSTOM_ID: walk
      :END:
      Take the long way.

      Bring water.
      ** Shoes
      The old ones.
      * Read
      A page.
      """;

  private static final String TYPED = FILE.replace("long", "short");

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  private void edit(String title) {
    edit(title, "");
  }

  private void edit(String title, String settings) {
    note = new NoteWindow(files, FILE, settings);
    note.edit(title);
  }

  /** Another program writes the file, and the application notices. */
  private void writeOutside(String text) {
    files.write(note.file, text.getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, note.file);
    HeadlessFx.awaitLayout(note.scene);
  }

  private boolean asks() {
    return NoteWindow.fx(
        () -> NoteWindow.all(note.scene.getRoot()).anyMatch(DiscardSheet.class::isInstance));
  }

  private void awaitQuestion() {
    HeadlessFx.waitUntil("question", this::asks);
  }

  /**
   * What the window asks for when it loses the keyboard. It never does on the headless platform,
   * which lets every window have it at once.
   */
  private void leaveWindow() {
    HeadlessFx.run(note.workbench.notes()::leaveWindow);
  }

  /** Lets everything that has been asked for happen. */
  private void settle() {
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.waitUntil("nothing is saved any more", () -> !note.workbench.notes().isBusy());
    HeadlessFx.awaitLayout(note.scene);
  }

  // --- Saving ----------------------------------------------------------------

  @Test
  void aSaveIsOneRecordOneBackupAndOneStep() {
    edit("Walk");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(TYPED);
    assertEquals(1, note.saves());
    assertEquals(1, note.backups());
    HeadlessFx.run(() -> note.scene.getRoot().requestFocus());
    note.run(CommandId.UNDO);
    note.awaitFile(FILE);
    HeadlessFx.waitUntil("one step", () -> !note.isEnabled(CommandId.UNDO));
  }

  @Test
  void theBaseIsRenewedByASave() {
    edit("Walk");
    for (String word : List.of("short", "wide", "steep")) {
      note.replace(word.equals("short") ? "long" : word.equals("wide") ? "short" : "wide", word);
      note.run(CommandId.SAVE);
      note.awaitSaved();
      note.assertFile(FILE.replace("long", word));
    }
    assertEquals(3, note.saves());
    assertEquals(List.of(), note.banners());
  }

  @Test
  void aSaveKeepsTheCaretTheSelectionTheFoldsAndTheHistory() {
    edit("Walk");
    note.replace("The old ones.\n", "The old ones.\nAnd socks.");
    HeadlessFx.run(() -> {
      note.control().fold(3, 4);
      note.control().select(new TextPoint(0, 2), new TextPoint(2, 5));
    });
    var before = NoteWindow.fx(() -> note.control().selection());
    Set<Integer> folds = NoteWindow.fx(() -> Set.copyOf(note.control().document().foldHeaders()));
    assertFalse(folds.isEmpty());
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(FILE.replace("The old ones.\n", "The old ones.\nAnd socks.\n"));
    assertTrue(note.text().endsWith("And socks.\n"), "as it is in the file");
    assertEquals(before, NoteWindow.fx(() -> note.control().selection()));
    assertEquals(folds, NoteWindow.fx(() -> Set.copyOf(note.control().document().foldHeaders())));
    note.run(CommandId.UNDO);
    note.run(CommandId.UNDO);
    assertTrue(note.text().endsWith("The old ones.\n"));
  }

  @Test
  void whatIsTypedDuringASaveIsKept() {
    edit("Walk");
    note.replace("long", "short");
    HeadlessFx.run(() -> {
      note.window.commands().get(CommandId.SAVE).run();
      note.control().moveTo(TextPoint.START);
      note.control().type("Now: ");
    });
    note.awaitFile(TYPED);
    settle();
    assertTrue(note.text().startsWith("Now: Take the short"));
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(TYPED.replace("Take", "Now: Take"));
  }

  @Test
  void aDryRunWritesNothingAndShowsTheChange() {
    edit("Walk", "[safety]\ndry_run = true");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    note.awaitSaid("write.dry-run.title");
    note.assertFile(FILE);
    assertEquals(0, note.saves());
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
  }

  @Test
  void aRefusalSaysWhyAndPutsTheCaretThere() {
    edit("Walk");
    note.replace("Bring water.", "Bring water.\n* Higher\nmore");
    HeadlessFx.run(() -> note.control().moveTo(TextPoint.START));
    note.run(CommandId.SAVE);
    note.awaitSaid("note-editor.refused.title", "4");
    assertTrue(note.says(note.messages.text("operation.body-has-headline")));
    assertEquals(new TextPoint(3, 0), note.caret());
    note.assertFile(FILE);
    // The place follows the text, and is found again.
    HeadlessFx.run(() -> {
      note.control().moveTo(TextPoint.START);
      note.control().type("First.\n");
    });
    assertTrue(note.says(note.messages.text("note-editor.refused.title", "5")));
    note.press("note-editor.refused.show");
    assertEquals(new TextPoint(4, 0), note.caret());
    // Corrected, it is saved.
    note.replace("* Higher\n", "");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    assertFalse(note.says(note.messages.text("note-editor.refused.show")));
  }

  @Test
  void aHeadlineInTheTextOfAnEntryAloneIsRefused() {
    note = new NoteWindow(files, FILE, "");
    note.select("Walk");
    note.press("inspector.source.show");
    note.press("inspector.source.open");
    HeadlessFx.waitUntil("editor", note::isEditing);
    note.replace("Bring water.", "* Another\n** Below");
    note.run(CommandId.SAVE);
    note.awaitSaid("note-editor.refused.title", "3");
    assertEquals(new TextPoint(2, 0), note.caret());
    note.assertFile(FILE);
    assertEquals(0, note.saves());
  }

  /** With a lock as Emacs makes it, and the policy of the application. */
  @Test
  void aTextThatTheLockOfEmacsStopsCanBeWrittenAnywayOnce() throws IOException {
    Files.createDirectories(files.root());
    Files.createSymbolicLink(
        files.root().toRealPath().resolve(".#a.org"), Path.of("zoltan@elsewhere.invalid.7:1"));
    edit("Walk", "emacs.lock_files = \"refuse\"");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    HeadlessFx.waitUntil("refusal", () -> note.button("write.anyway").isPresent());
    note.assertFile(FILE);
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
    // What is typed after the refusal is not what was asked to be written.
    HeadlessFx.run(() -> {
      note.control().moveTo(TextPoint.START);
      note.control().type("Now: ");
    });
    note.press("write.anyway");
    note.awaitFile(TYPED);
    settle();
    assertTrue(note.text().startsWith("Now: Take the short"));
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    note.run(CommandId.UNDO);
    note.awaitSaved();
    assertEquals(1, note.saves());
    assertEquals(1, note.backups());
  }

  // --- By itself -------------------------------------------------------------

  @Test
  void anotherWindowSavesTheText() {
    edit("Walk");
    note.replace("long", "short");
    leaveWindow();
    note.awaitFile(TYPED);
    note.awaitSaved();
    assertTrue(note.isEditing());
    assertEquals(1, note.saves());
  }

  @Test
  void anotherWindowSavesNothingThatHasNotChanged() {
    edit("Walk");
    note.replace("long", "short");
    note.replace("short", "long");
    leaveWindow();
    assertFalse(NoteWindow.fx(() -> note.workbench.notes().isBusy()));
    note.assertFile(FILE);
    assertEquals(0, note.saves());
    assertEquals(0, note.backups());
  }

  @Test
  void aMenuAndASheetDoNotSave() {
    edit("Walk");
    note.replace("long", "short");
    ContextMenu menu = NoteWindow.fx(() -> new ContextMenu(new MenuItem("x")));
    HeadlessFx.run(() -> menu.show(note.control(), 100, 100));
    settle();
    HeadlessFx.run(menu::hide);
    Pane sheet = NoteWindow.fx(Pane::new);
    HeadlessFx.run(() -> note.window.sheets().open(sheet));
    settle();
    HeadlessFx.run(() -> note.window.sheets().close(sheet));
    settle();
    note.assertFile(FILE);
    assertEquals(0, note.saves());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void closingTheEditorSavesTheText(boolean escape) {
    edit("Walk");
    note.replace("long", "short");
    if (escape) {
      HeadlessFx.type(KeyCode.ESCAPE);
    } else {
      note.press("note-editor.close");
    }
    HeadlessFx.waitUntil("closed", () -> !note.isEditing());
    note.assertFile(TYPED);
    assertEquals(1, note.saves());
    assertFalse(asks());
  }

  @Test
  void anotherEntrySavesTheText() {
    edit("Walk");
    note.replace("long", "short");
    HeadlessFx.run(() ->
        note.workbench.edit(
            Passage.wholeFile(
                note.session.stateProperty().get().content().outline(note.file).orElseThrow())));
    HeadlessFx.waitUntil("whole file", () -> note.text().startsWith("* TODO Walk"));
    note.assertFile(TYPED);
    assertEquals(1, note.saves());
  }

  @Test
  void aDryRunNeverSavesByItselfAndAsksBeforeTheTextIsLost() {
    edit("Walk", "[safety]\ndry_run = true");
    note.replace("long", "short");
    leaveWindow();
    settle();
    assertFalse(note.says(note.messages.text("write.dry-run.title")));
    note.press("note-editor.close");
    awaitQuestion();
    assertTrue(note.says(note.messages.text("note-editor.leave.dry-run")));
    note.press("note-editor.leave.discard");
    assertFalse(note.isEditing());
    note.assertFile(FILE);
    assertEquals(0, note.saves());
  }

  @Test
  void aRefusedTextStaysInTheEditorUntilTheUserDiscardsIt() {
    edit("Walk");
    note.replace("Bring water.", "* Higher");
    note.press("note-editor.close");
    awaitQuestion();
    assertTrue(note.isEditing());
    note.press("note-editor.leave.keep");
    assertTrue(note.isEditing());
    assertEquals(new TextPoint(2, 0), note.caret());
    assertTrue(note.text().contains("* Higher"));
    note.press("note-editor.close");
    awaitQuestion();
    note.press("note-editor.leave.discard");
    assertFalse(note.isEditing());
    note.assertFile(FILE);
  }

  @Test
  void aRefusalInAnotherWindowIsSaidOnceAndDoesNotMoveTheCaret() {
    edit("Walk");
    note.replace("Bring water.", "* Higher");
    HeadlessFx.run(() -> note.control().moveTo(TextPoint.START));
    leaveWindow();
    note.awaitSaid("note-editor.refused.title", "3");
    assertEquals(TextPoint.START, note.caret());
    note.assertFile(FILE);
    leaveWindow();
    assertFalse(NoteWindow.fx(() -> note.workbench.notes().isBusy()));
    note.typeKeys("x");
    leaveWindow();
    assertTrue(NoteWindow.fx(() -> note.workbench.notes().isBusy()));
    settle();
  }

  // --- Ending ----------------------------------------------------------------

  @Test
  void closingTheWindowSavesTheText() {
    edit("Walk");
    note.replace("long", "short");
    HeadlessFx.run(this::askToClose);
    HeadlessFx.waitUntil("closed", () -> !note.window.stage().isShowing());
    note.assertFile(TYPED);
  }

  /** What the close button of the window does. */
  private void askToClose() {
    Stage stage = note.window.stage();
    WindowEvent event = new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST);
    stage.fireEvent(event);
    if (!event.isConsumed()) {
      stage.hide();
    }
  }

  @Test
  void aWindowWhoseTextIsRefusedStaysAndSaysWhy() {
    edit("Walk");
    note.replace("Bring water.", "* Higher");
    HeadlessFx.run(this::askToClose);
    awaitQuestion();
    assertTrue(note.window.stage().isShowing());
    note.press("note-editor.leave.keep");
    assertTrue(note.window.stage().isShowing());
    HeadlessFx.run(this::askToClose);
    awaitQuestion();
    HeadlessFx.run(note.button("note-editor.leave.discard").orElseThrow()::fire);
    HeadlessFx.waitUntil("closed", () -> !note.window.stage().isShowing());
    note.assertFile(FILE);
  }

  @Test
  void quittingSavesTheTextFirst() {
    edit("Walk");
    note.replace("long", "short");
    AtomicBoolean ended = new AtomicBoolean();
    HeadlessFx.run(() ->
        note.workbench.quit(() -> {
          note.assertFile(TYPED);
          ended.set(true);
        }));
    HeadlessFx.waitUntil("quit", ended::get);
  }

  @Test
  void quittingWithARefusedTextEndsWhenItIsDiscarded() {
    edit("Walk");
    note.replace("Bring water.", "* Higher");
    AtomicBoolean ended = new AtomicBoolean();
    HeadlessFx.run(() -> note.workbench.quit(() -> ended.set(true)));
    awaitQuestion();
    assertFalse(ended.get());
    note.press("note-editor.leave.keep");
    assertFalse(ended.get());
    HeadlessFx.run(() -> note.workbench.quit(() -> ended.set(true)));
    awaitQuestion();
    note.press("note-editor.leave.discard");
    HeadlessFx.waitUntil("quit", ended::get);
    note.assertFile(FILE);
  }

  // --- Another program -------------------------------------------------------

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aChangeOutsideTheTextDoesNotStopTheSave(boolean noticed) {
    edit("Walk");
    note.replace("long", "short");
    String outside =
        "#+TITLE: New\n* Before\n" + FILE.replace("TODO", "DONE").replace("A page.", "Two pages.");
    if (noticed) {
      writeOutside(outside);
    } else {
      files.write(note.file, outside.getBytes(StandardCharsets.UTF_8));
    }
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(outside.replace("long", "short"));
    assertEquals(1, note.saves());
  }

  @Test
  void anUnmodifiedTextIsReadAgainAndTheCaretStaysOnItsLine() {
    edit("Walk");
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(4, 4)));
    writeOutside(FILE.replace("Take the", "Now\ntake the").replace("old", "new"));
    assertEquals("Now\ntake the long way.\n\nBring water.\n** Shoes\nThe new ones.\n", note.text());
    assertEquals(new TextPoint(5, 4), note.caret());
    assertFalse(NoteWindow.fx(() -> note.editor().isModified()));
    assertEquals(0, note.saves());
  }

  private static final String THEIRS =
      FILE.replace("Bring water.", "Bring tea.").replace("The old ones.", "The new ones.");

  private void conflict() {
    edit("Walk");
    note.replace("long", "short");
    writeOutside(THEIRS);
    note.awaitSaid("note-editor.conflict.title");
  }

  @Test
  void aChangeOfTheTextItselfIsNeverWrittenOver() {
    conflict();
    HeadlessFx.typeShortcut(KeyCode.S);
    settle();
    leaveWindow();
    assertFalse(NoteWindow.fx(() -> note.workbench.notes().isBusy()));
    settle();
    note.assertFile(THEIRS);
    assertEquals(0, note.saves());
    assertTrue(note.text().contains("short"));
    note.press("note-editor.close");
    awaitQuestion();
    assertTrue(note.says(note.messages.text("note-editor.leave.changed")));
    note.press("note-editor.leave.keep");
    assertTrue(note.isEditing());
  }

  @Test
  void aChangeThatOnlyTheSaveFindsIsNotWrittenOverEither() {
    edit("Walk");
    note.replace("long", "short");
    files.write(note.file, THEIRS.getBytes(StandardCharsets.UTF_8));
    note.run(CommandId.SAVE);
    note.awaitSaid("note-editor.conflict.title");
    note.assertFile(THEIRS);
    assertEquals(0, note.saves());
  }

  @Test
  void keepingBothPutsMineBelowInsideTheEntry() {
    conflict();
    note.press("note-editor.conflict.both");
    note.awaitSaved();
    note.assertFile(
        """
        * TODO Walk
        :PROPERTIES:
        :CUSTOM_ID: walk
        :END:
        Take the long way.

        Bring tea.

        Take the short way.

        Bring water.
        ** Shoes
        The new ones.
        ** Shoes
        The old ones.
        * Read
        A page.
        """);
    assertEquals(1, note.saves());
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    // The text of before is a step away, and still not lost.
    note.run(CommandId.UNDO);
    assertTrue(note.text().startsWith("Take the short way.\n\nBring water."));
  }

  @Test
  void discardingMineTakesTheTextOfTheFile() {
    conflict();
    note.press("note-editor.conflict.discard");
    assertEquals("Take the long way.\n\nBring tea.\n** Shoes\nThe new ones.\n", note.text());
    assertFalse(NoteWindow.fx(() -> note.editor().isModified()));
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    note.assertFile(THEIRS);
    assertEquals(0, note.saves());
  }

  @Test
  void comparingShowsBothAndLeavesTheChoice() {
    conflict();
    note.press("note-editor.conflict.compare");
    List<String> lines =
        List.of(
            "-Take the long way.",
            "+Take the short way.",
            "-Bring tea.",
            "+Bring water.",
            "-The new ones.",
            "+The old ones.");
    assertEquals(lines, changed(compared().orElseThrow()));
    assertTrue(note.says("\u2212 " + note.messages.text("note-editor.compare.file")));
    assertTrue(note.says("+ " + note.messages.text("note-editor.compare.mine")));
    assertEquals(
        Set.of("In the file, line 1, Take the long way.", "Your text, line 1, Take the short way."),
        NoteWindow.fx(() ->
            NoteWindow.all(note.scene.getRoot())
                .map(Node::getAccessibleText)
                .filter(text -> text != null && text.contains(", line 1, "))
                .collect(Collectors.toSet())));
    note.press("note-editor.conflict.edit");
    assertTrue(compared().isEmpty());
    note.press("note-editor.conflict.compare");
    note.press("note-editor.conflict.discard");
    assertTrue(compared().isEmpty());
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
    note.assertFile(THEIRS);
  }

  private Optional<DiffView> compared() {
    return NoteWindow.fx(() -> sheet(DiffView.class));
  }

  /** The lines take the keyboard, and Escape is no less than in the text. */
  @Test
  void escapeLeavesTheComparisonAsItLeavesTheText() {
    conflict();
    note.press("note-editor.conflict.compare");
    HeadlessFx.run(compared().orElseThrow()::requestFocus);
    HeadlessFx.type(KeyCode.DOWN, KeyCode.ESCAPE);
    awaitQuestion();
    assertTrue(note.says(note.messages.text("note-editor.leave.changed")));
  }

  /** Another program may write again while the texts are compared. */
  @Test
  void theComparisonFollowsTheFile() {
    conflict();
    note.press("note-editor.conflict.compare");
    writeOutside(FILE.replace("Bring water.", "Bring milk."));
    assertEquals(
        List.of("-Take the long way.", "+Take the short way.", "-Bring milk.", "+Bring water."),
        changed(compared().orElseThrow()));
  }

  @Test
  void aConflictEndsWhenTheOtherProgramTakesItsChangeBack() {
    conflict();
    writeOutside(FILE);
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(TYPED);
  }

  @Test
  void theSameChangeOnBothSidesIsNoConflict() {
    edit("Walk");
    note.replace("long", "short");
    writeOutside(TYPED);
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    assertFalse(NoteWindow.fx(() -> note.editor().isModified()));
    assertEquals(0, note.saves());
  }

  @Test
  void aWholeFileThatHasChangedCannotBeThereTwice() {
    edit("Walk");
    HeadlessFx.run(() ->
        note.workbench.edit(
            Passage.wholeFile(
                note.session.stateProperty().get().content().outline(note.file).orElseThrow())));
    note.replace("long", "short");
    writeOutside(THEIRS);
    note.awaitSaid("note-editor.conflict.title");
    assertTrue(note.button("note-editor.conflict.both").isEmpty());
    note.press("note-editor.conflict.discard");
    assertEquals(THEIRS, note.text());
    note.assertFile(THEIRS);
  }

  @Test
  void anEntryThatIsGoneIsWrittenNowhere() {
    edit("Walk");
    note.replace("long", "short");
    String without = FILE.substring(FILE.indexOf("* Read"));
    writeOutside(without);
    note.awaitSaid("note-editor.gone.title");
    HeadlessFx.typeShortcut(KeyCode.S);
    leaveWindow();
    settle();
    note.assertFile(without);
    note.press("note-editor.gone.copy");
    assertEquals(
        "Take the short way.\n\nBring water.\n** Shoes\nThe old ones.\n",
        NoteWindow.fx(() -> Clipboard.getSystemClipboard().getString()));
    note.press("note-editor.close");
    awaitQuestion();
    assertTrue(note.says(note.messages.text("note-editor.leave.gone")));
    note.press("note-editor.leave.keep");
    note.press("note-editor.gone.discard");
    HeadlessFx.waitUntil("closed", () -> !note.isEditing());
    note.assertFile(without);
    assertEquals(0, note.saves());
  }

  @Test
  void anEntryThatComesBackCanBeSaved() {
    edit("Walk");
    note.replace("long", "short");
    writeOutside(FILE.substring(FILE.indexOf("* Read")));
    note.awaitSaid("note-editor.gone.title");
    writeOutside(FILE);
    assertFalse(note.says(note.messages.text("note-editor.gone.title")));
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(TYPED);
  }

  @Test
  void aFileThatIsGoneIsNotMadeAgain() throws Exception {
    edit("Walk");
    note.replace("long", "short");
    Files.delete(note.file);
    files.refresh(note.session, note.file);
    note.awaitSaid("note-editor.gone.title");
    leaveWindow();
    settle();
    assertFalse(Files.exists(note.file));
  }

  /** The lines that differ are replaced, not the text: what comes out must be the text still. */
  @Test
  void anyTextIsTakenAsItIsInTheFileAndIsOneStepToUndo() {
    edit("Walk");
    List<String> parts = List.of("a\n", "b\n", "\n", "** c\n", ":X:\n", ":END:\n", "a", "b\r\n");
    HeadlessFx.run(() -> {
      Passage passage = note.editor().passage().orElseThrow();
      for (int seed = 0; seed < 300; seed++) {
        Random random = new Random(seed);
        String before = note.editor().text();
        String after =
            random
                .ints(random.nextInt(9), 0, parts.size())
                .mapToObj(parts::get)
                .collect(Collectors.joining());
        note.editor().take(passage, after);
        assertEquals(after, note.editor().text(), "seed " + seed);
        if (!after.equals(before)) {
          note.editor().undo();
          assertEquals(before, note.editor().text(), "seed " + seed);
          note.editor().redo();
        }
      }
    });
  }

  @Test
  void theUndoOfTheFilesIsAnotherChangeToWhatIsTyped() {
    edit("Walk");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.replace("short", "wide");
    HeadlessFx.run(() -> note.scene.getRoot().requestFocus());
    note.run(CommandId.UNDO);
    note.awaitFile(FILE);
    note.awaitSaid("note-editor.conflict.title");
    assertTrue(note.text().contains("wide"));
  }

  // --- With the safety states ------------------------------------------------

  private <T extends Node> T awaitSheet(Class<T> type) {
    HeadlessFx.waitUntil(type.getSimpleName(), () -> sheet(type).isPresent());
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() -> sheet(type)).orElseThrow();
  }

  private <T extends Node> Optional<T> sheet(Class<T> type) {
    return NoteWindow.all(note.scene.getRoot())
        .filter(type::isInstance)
        .map(type::cast)
        .findFirst();
  }

  private void awaitNoSheet() {
    HeadlessFx.waitUntil("no sheet", () -> !note.window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(note.scene);
  }

  private static List<String> changed(DiffView view) {
    return NoteWindow.fx(() ->
        view.rows().rows().stream()
            .filter(TextRow.class::isInstance)
            .map(TextRow.class::cast)
            .filter(line -> line.kind() != LineDiff.Kind.KEPT)
            .map(line -> (line.kind() == LineDiff.Kind.ADDED ? "+" : "-") + line.text())
            .toList());
  }

  private boolean isModified() {
    return NoteWindow.fx(() -> note.editor().isModified());
  }

  @Test
  void aRehearsedSaveIsShownAsAnyOtherChangeAndTheTextStays() {
    edit("Walk", "[safety]\ndry_run = true");
    HeadlessFx.run(note.editor()::requestFocus);
    note.replace("long", "short");
    Map<Path, String> before = files.disk();
    for (int time = 0; time < 2; time++) {
      HeadlessFx.typeShortcut(KeyCode.S);
      ChangeSheet sheet = awaitSheet(ChangeSheet.class);
      assertEquals(List.of("-Take the long way.", "+Take the short way."), changed(sheet.diff()));
      assertEquals(1, NoteWindow.fx(() -> sheet.pages().size()));
      assertEquals(List.of(), note.banners());
      HeadlessFx.type(KeyCode.ESCAPE);
      awaitNoSheet();
      assertTrue(note.isEditing());
      assertTrue(isModified());
      assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
    }
    settle();
    assertEquals(before, files.disk());
  }

  /** A key that is held down asks for the same save again before the first one has ended. */
  @Test
  void aSaveAskedForTwiceIsRehearsedOnce() {
    edit("Walk", "[safety]\ndry_run = true");
    note.replace("long", "short");
    HeadlessFx.run(() -> {
      note.workbench.notes().save();
      note.workbench.notes().save();
    });
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    settle();
    assertEquals(1, NoteWindow.fx(() -> sheet.pages().size()));
    // Another text is another save.
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    HeadlessFx.run(() -> {
      note.workbench.notes().save();
      note.control().moveTo(TextPoint.START);
      note.control().type("Now. ");
      note.workbench.notes().save();
    });
    ChangeSheet both = awaitSheet(ChangeSheet.class);
    HeadlessFx.waitUntil("two pages", () -> both.pages().size() == 2);
    note.assertFile(FILE);
  }

  @Test
  void aDryRunShowsBothTextsAndWritesNeither() {
    edit("Walk", "[safety]\ndry_run = true");
    note.replace("long", "short");
    writeOutside(THEIRS);
    note.press("note-editor.conflict.both");
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    assertTrue(changed(sheet.diff()).contains("+Take the short way."));
    assertTrue(changed(sheet.diff()).stream().noneMatch(line -> line.startsWith("-")));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    assertTrue(isModified());
    assertTrue(note.text().contains("Bring tea.") && note.text().contains("Bring water."));
    note.assertFile(THEIRS);
  }

  @Test
  void theLastChangeShowsWhatTheEditorHasSaved() {
    edit("Walk");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.run(CommandId.SHOW_LAST_CHANGE);
    ChangeSheet sheet = awaitSheet(ChangeSheet.class);
    assertEquals(List.of("-Take the long way.", "+Take the short way."), changed(sheet.diff()));
    assertTrue(note.says(note.messages.text("operation.name.edit-body")));
  }

  /** Restores the newest backup, from the editor; it changes these lines. */
  private void restore(String... lines) {
    note.run(CommandId.SHOW_BACKUPS);
    BackupSheet sheet = awaitSheet(BackupSheet.class);
    HeadlessFx.waitUntil("compared", () -> changed(sheet.diff()).equals(List.of(lines)));
    note.press("backups.restore");
    awaitNoSheet();
    settle();
  }

  /** Saves the first change, so that there is a backup of the file as it was. */
  private void editTwice() {
    edit("Walk");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    note.awaitSaved();
  }

  @Test
  void aRestorationIsAConflictWithWhatIsTyped() {
    editTwice();
    note.replace("Bring water.", "Bring much water.");
    restore("-Take the short way.", "+Take the long way.");
    note.assertFile(FILE);
    note.awaitSaid("note-editor.conflict.title");
    assertTrue(isModified());
    assertTrue(note.text().contains("short") && note.text().contains("much"));
    // Neither the user nor the window writes over it.
    note.run(CommandId.SAVE);
    leaveWindow();
    settle();
    note.assertFile(FILE);
    note.press("note-editor.conflict.discard");
    assertTrue(note.text().startsWith("Take the long way.\n\nBring water."));
    note.assertFile(FILE);
  }

  /** The file has a text again that the editor has saved once; it is still not what it shows. */
  @Test
  void aRestorationOfAnEarlierSaveIsAConflictToo() {
    editTwice();
    restore("-Take the short way.", "+Take the long way.");
    note.assertFile(FILE);
    HeadlessFx.waitUntil("taken", () -> note.editor().text().startsWith("Take the long"));
    note.replace("Bring water.", "Bring much water.");
    restore("-Take the long way.", "+Take the short way.");
    note.assertFile(TYPED);
    note.awaitSaid("note-editor.conflict.title");
    leaveWindow();
    settle();
    note.assertFile(TYPED);
    assertTrue(isModified());
  }

  @Test
  void aRestorationElsewhereInTheFileLeavesTheTextAlone() {
    edit("Read");
    note.replace("A page.", "Two pages.");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.press("note-editor.close");
    HeadlessFx.waitUntil("closed", () -> !note.isEditing());
    note.edit("Walk");
    note.replace("long", "short");
    restore("-Two pages.", "+A page.");
    note.assertFile(FILE);
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
    assertTrue(isModified());
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile(TYPED);
  }

  /** What was selected before the editor may be of another file. */
  @Test
  void theBackupsAreThoseOfTheFileThatIsEdited() {
    files.write(files.root().resolve("b.org"), "* Swim\n".getBytes(UTF_8));
    note = new NoteWindow(files, FILE, "");
    note.select("Swim");
    HeadlessFx.run(() ->
        note.workbench.edit(
            Passage.wholeFile(
                note.session.stateProperty().get().content().outline(note.file).orElseThrow())));
    HeadlessFx.waitUntil("whole file", () -> note.text().startsWith("* TODO Walk"));
    note.run(CommandId.SHOW_BACKUPS);
    awaitSheet(BackupSheet.class);
    assertTrue(note.says(note.messages.text("backups.title", "a.org")));
  }

  /**
   * A refused text stays in the editor, a refused note in its sheet: each is in one place, and
   * asked about once.
   */
  @Test
  void aRefusedTextAndARefusedNoteAreKeptApart() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    edit("Walk");
    note.replace("long", "short");
    note.run(CommandId.SAVE);
    HeadlessFx.waitUntil("refused", () -> note.window.banners().banners().size() == 1);
    assertFalse(NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
    assertTrue(isModified());

    note.run(CommandId.ADD_NOTE);
    NoteSheet first = awaitSheet(NoteSheet.class);
    HeadlessFx.run(() -> first.text().setText("On foot."));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "asked again", () -> sheet(NoteSheet.class).filter(now -> now != first).isPresent());
    NoteSheet again = awaitSheet(NoteSheet.class);
    assertEquals("On foot.", NoteWindow.fx(() -> again.text().getText()));
    assertTrue(note.text().contains("short") && !note.text().contains("On foot."));
    note.assertFile(FILE);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
    assertTrue(isModified());

    // The banner still writes the text, and the editor has it as saved.
    note.press("write.anyway");
    note.awaitSaved();
    note.assertFile(TYPED);
    assertFalse(note.says(note.messages.text("note-editor.conflict.title")));
  }

  // --- Appearance ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void snapshots(Language language) {
    String name = "-" + language.name().toLowerCase(Locale.ROOT);
    note = new NoteWindow(files, FILE.getBytes(StandardCharsets.UTF_8), "", language);
    note.edit("Walk");
    note.replace("Bring water.", "* Higher");
    note.run(CommandId.SAVE);
    HeadlessFx.waitUntil("refusal", () -> note.button("note-editor.refused.show").isPresent());
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("note-refused" + name, note.scene);
    note.press("note-editor.close");
    awaitQuestion();
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("note-leave" + name, note.scene);
    note.press("note-editor.leave.keep");
    note.replace("* Higher", "Bring much water.");
    writeOutside(THEIRS);
    HeadlessFx.waitUntil("conflict", () -> note.button("note-editor.conflict.both").isPresent());
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("note-conflict" + name, note.scene);
    note.press("note-editor.conflict.compare");
    Snapshots.save("note-comparison" + name, note.scene);
    writeOutside("* Read\n");
    HeadlessFx.waitUntil("gone", () -> note.button("note-editor.gone.copy").isPresent());
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("note-gone" + name, note.scene);
  }
}
