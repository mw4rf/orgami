package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.Motion;
import orgami.app.editor.text.TextPoint;
import orgami.app.history.Against;
import orgami.app.history.PastView;
import orgami.app.history.Sight;
import orgami.app.note.TextCommand;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.history.Version;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** The versions of a note in the window, from a real repository. */
@ExtendWith(HeadlessFx.class)
class NoteHistoryTest {
  private static final String OLD =
      """
      * TODO Walk
      Take the long way to [[*Read][the pages]].
      - [ ] Boots
      | a | b |
      * Read
      Page é.
      """;
  private static final String MIDDLE = OLD.replace("TODO Walk", "DONE Walk");
  private static final String NEW = MIDDLE + "* Rest\nNow.\n";
  private static final String EDITOR = "[editor]\nautosave_seconds = 1\nkeymap = \"%s\"\n";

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
  }

  private void commit(String text, String author) {
    files.write("a.org", text);
    repositories.git(
        files.root(), "-c", "user.name=" + author, "commit", "--quiet", "-am", "change");
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private PastView past() {
    return note.workbench.notes().past();
  }

  /** Opens the window with the entry Walk in the editor, and something typed in it. */
  private void type(Keymap keymap) {
    note = new NoteWindow(files, NEW, EDITOR.formatted(keymap.word()));
    note.edit("Walk");
    HeadlessFx.run(() -> note.editor().requestFocus());
  }

  private void awaitVersions(int count) {
    HeadlessFx.waitUntil(
        "versions", () -> past().versions().size() == count && !past().loadingProperty().get());
    HeadlessFx.awaitLayout(note.scene);
  }

  private void open(int index) {
    note.run(CommandId.SHOW_HISTORY);
    awaitVersions(3);
    Version version = NoteWindow.fx(() -> past().versions().get(index));
    HeadlessFx.run(
        () -> past().open(note.file, version.id(), new Sight.Nothing(), new Against.Before()));
    HeadlessFx.waitUntil("the past", () -> past().shownProperty().get().isPresent());
    HeadlessFx.awaitLayout(note.scene);
  }

  private void settle() {
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.waitUntil("nothing is saved any more", () -> !note.workbench.notes().isBusy());
    HeadlessFx.awaitLayout(note.scene);
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  private String textOfThePast() {
    return NoteWindow.fx(() -> past().reader().text());
  }

  private void assertNothingWritten() {
    settle();
    note.assertFile(NEW);
    assertEquals(0, note.saves());
    assertEquals(0, note.backups());
    assertEquals(List.of(), note.banners());
  }

  // --- Its text ------------------------------------------------------------------

  @Test
  void theTextIsThatOfTheVersionByteForByte() {
    type(Keymap.MACOS);
    String today = note.text();
    for (int index = 0; index < 3; index++) {
      open(index);
      byte[] committed =
          repositories
              .git(files.root(), "show", "HEAD~" + index + ":a.org")
              .concat("\n")
              .getBytes(StandardCharsets.UTF_8);
      assertArrayEquals(committed, textOfThePast().getBytes(StandardCharsets.UTF_8));
    }
    HeadlessFx.run(past()::backToNow);
    assertEquals(today, note.text());
    assertNothingWritten();
  }

  @Test
  void theOriginsAreSaid() {
    type(Keymap.MACOS);
    open(1);
    assertTrue(note.says("Another"));
    open(0);
    assertTrue(note.says("this machine"));
    HeadlessFx.waitUntil("changes", () -> note.says("1 entry added"));
    open(1);
    HeadlessFx.waitUntil("changes", () -> note.says("1 task done"));
  }

  /** What is read leaves no trace: not in the folder, nor in the data of orgami. */
  @Test
  void theTextOfAVersionIsInNoFile() throws Exception {
    type(Keymap.MACOS);
    note.run(CommandId.SHOW_HISTORY);
    awaitVersions(3);
    List<Path> before = everyFile();
    open(2);
    HeadlessFx.run(past()::close);
    settle();
    assertEquals(before, everyFile());
  }

  private List<Path> everyFile() throws Exception {
    try (Stream<Path> all = Files.walk(directory)) {
      return all.filter(Files::isRegularFile).sorted().toList();
    }
  }

  // --- Nothing changes -----------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void noKeyChangesTheText(Keymap keymap) {
    type(keymap);
    open(2);
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString("pasted");
      Clipboard.getSystemClipboard().setContent(content);
      past().reader().requestFocus();
    });
    HeadlessFx.waitUntil("focus", () -> past().reader().focusedProperty().get());
    // In Vim these are deletions, changes and insertions; in the others they are letters.
    note.typeKeys("xddpPJ~ccnew");
    if (keymap == Keymap.VIM) {
      // It leaves the text in the others.
      key(KeyCode.ESCAPE, false, false, false);
      note.typeKeys("onew");
    }
    for (KeyCode code :
        List.of(
            KeyCode.ENTER,
            KeyCode.BACK_SPACE,
            KeyCode.DELETE,
            KeyCode.TAB,
            KeyCode.D,
            KeyCode.K,
            KeyCode.O,
            KeyCode.T,
            KeyCode.U,
            KeyCode.V,
            KeyCode.X,
            KeyCode.Y,
            KeyCode.Z)) {
      for (int held = 0; held < 8; held++) {
        if (code != KeyCode.TAB || held == 0) {
          key(code, (held & 1) != 0, (held & 2) != 0, (held & 4) != 0);
        }
      }
    }
    assertTrue(NoteWindow.fx(() -> past().pastProperty().get()));
    assertEquals(OLD, textOfThePast());
    assertFalse(NoteWindow.fx(() -> past().reader().isModified()));
    assertNothingWritten();
  }

  private void key(KeyCode code, boolean shift, boolean control, boolean alt) {
    HeadlessFx.run(() -> {
      if (past().reader().node().getScene() != null) {
        note.control()
            .fireEvent(
                new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, alt, false));
      }
    });
  }

  @Test
  void noGestureChangesTheText() {
    type(Keymap.MACOS);
    open(2);
    EditorControl control = note.control();
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString("pasted");
      Clipboard.getSystemClipboard().setContent(content);
      control.select(new TextPoint(1, 0), new TextPoint(1, 4));
      control.type("typed");
      control.paste();
      control.cut();
      control.delete(Motion.CHARACTER_FORWARD);
      control.undo();
      control.redo();
      control.replace(new TextPoint(0, 0), new TextPoint(1, 0), "");
      control.fireEvent(
          new InputMethodEvent(
              InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, List.of(), "composed", 0));
      for (TextCommand command : TextCommand.values()) {
        past().reader().run(command);
      }
      past().reader().cycleState();
      past().reader().insertTimestamp(true);
      past().reader().insertDrawer();
      past().reader().insertLink();
      past().reader().undo();
    });
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(OLD, textOfThePast());
    assertNothingWritten();
  }

  /** Every command of the application, so that none can be forgotten here. */
  @Test
  void noCommandThatWritesRunsInThePast() {
    type(Keymap.MACOS);
    note.replace("long", "short");
    List<CommandId> writing =
        Stream.of(CommandId.values())
            .filter(CommandId::mayWrite)
            // They change the note as it is now, and are for nothing else than the past.
            .filter(id -> !id.isFromThePast())
            .toList();
    List<CommandId> before = writing.stream().filter(note::isEnabled).toList();
    assertTrue(
        before.containsAll(
            List.of(
                CommandId.SAVE,
                CommandId.UNDO,
                CommandId.CAPTURE,
                CommandId.INSERT_TIMESTAMP,
                CommandId.TOGGLE_HEADING,
                CommandId.MARK_DONE)),
        before::toString);
    open(1);
    List<CommandId> left = new ArrayList<>();
    for (boolean inText : new boolean[] {false, true}) {
      HeadlessFx.run(() -> {
        if (inText) {
          past().reader().requestFocus();
        }
        for (CommandId id : writing) {
          Command command = note.window.commands().get(id);
          if (!command.disabled().get()) {
            left.add(id);
          }
          assertTrue(
              command.disabledReason().orElse("").endsWith("read only"),
              () -> id + ": " + command.disabledReason());
          command.run();
        }
      });
      settle();
      assertFalse(NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
    }
    assertEquals(List.of(), left);
    assertEquals(MIDDLE, textOfThePast());
    assertNothingWritten();

    HeadlessFx.run(past()::backToNow);
    HeadlessFx.run(() -> note.editor().requestFocus());
    assertTrue(note.text().contains("short"));
    assertEquals(before, writing.stream().filter(note::isEnabled).toList());
  }

  /**
   * The commands of the entry and of the text are those that write, but for a few: one that is
   * added there and said to change nothing has to be named here.
   */
  @Test
  void theCommandsOfTheTextAreSaidToWrite() {
    List<CommandId> harmless =
        Stream.of(CommandId.values())
            .filter(id -> !id.mayWrite())
            .filter(id -> id.name().matches("(INSERT|DELETE|MOVE|SET|REMOVE|RENAME|NEW|ADD)_.*"))
            .toList();
    // Pins are in the preferences; the tag is one that a list is filtered by.
    assertEquals(
        List.of(CommandId.ADD_TAG, CommandId.MOVE_PIN_DOWN, CommandId.MOVE_PIN_UP),
        harmless.stream().sorted((a, b) -> a.name().compareTo(b.name())).toList());
  }

  @Test
  void aVisitSavesNothingAndWhatWasTypedIsThereAgain() {
    type(Keymap.MACOS);
    note.replace("long", "short");
    TextPoint caret = note.caret();
    String typed = note.text();
    // At once: the pause in typing is a second.
    open(1);
    HeadlessFx.run(note.workbench.notes()::leaveWindow);
    HeadlessFx.run(note.workbench.notes()::saveByItself);
    HeadlessFx.run(note.workbench.notes()::save);
    HeadlessFx.run(() -> note.list().requestFocus());
    settle();
    sleep(1500);
    assertNothingWritten();
    assertTrue(NoteWindow.fx(() -> past().pastProperty().get()));

    HeadlessFx.run(past()::backToNow);
    assertEquals(typed, note.text());
    assertEquals(caret, note.caret());
    // It is saved as after the last change, once it is in sight again.
    note.awaitFile(NEW.replace("long", "short"));
  }

  @Test
  void undoGoesOnAfterAVisit() {
    type(Keymap.MACOS);
    String before = note.text();
    note.replace("long", "short");
    open(2);
    HeadlessFx.run(past()::close);
    HeadlessFx.run(() -> note.editor().requestFocus());
    HeadlessFx.waitUntil("focus", () -> note.editor().focusedProperty().get());
    note.run(CommandId.UNDO);
    assertEquals(before, note.text());
  }

  // --- What can be done ----------------------------------------------------------

  @Test
  void aTextOfThePastIsSelectedCopiedFoldedAndItsLinksAreFollowed() {
    type(Keymap.MACOS);
    open(2);
    HeadlessFx.run(() -> {
      past().reader().requestFocus();
      note.control().select(new TextPoint(1, 0), new TextPoint(1, 8));
      note.control().copy();
    });
    assertEquals("Take the", NoteWindow.fx(() -> Clipboard.getSystemClipboard().getString()));
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 0)));
    int lines = NoteWindow.fx(() -> note.control().document().lineCount());
    note.typeKeys("");
    HeadlessFx.run(() ->
        note.control()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, false, false, false)));
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(lines, NoteWindow.fx(() -> note.control().document().lineCount()));
    assertTrue(NoteWindow.fx(() -> note.control().document().isHidden(1)));
    assertEquals(OLD, textOfThePast());

    int link = OLD.indexOf("the pages");
    HeadlessFx.run(() -> {
      past().reader().moveTo(link);
      past().reader().requestFocus();
    });
    HeadlessFx.waitUntil("focus", () -> past().reader().focusedProperty().get());
    assertTrue(note.isEnabled(CommandId.FOLLOW_LINK));
    note.run(CommandId.FOLLOW_LINK);
    assertNothingWritten();
  }

  @Test
  void theTextOfThePastIsSearched() {
    type(Keymap.VIM);
    open(2);
    HeadlessFx.run(() -> {
      past().reader().requestFocus();
      past().reader().moveTo(0);
    });
    note.typeKeys("/Page");
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("found", () -> note.control().selection().caret().line() == 5);
  }

  @Test
  void theCommandOpensTheFileInSightAndItsKeyGoesToTheBar() {
    note = new NoteWindow(files, NEW, "");
    note.select("Walk");
    note.run(CommandId.SHOW_HISTORY);
    HeadlessFx.waitUntil("editor", note::isEditing);
    awaitVersions(3);
    assertTrue(NoteWindow.fx(() -> past().node().lookup(".version-strip").isFocused()));
    HeadlessFx.run(() -> note.editor().requestFocus());
    note.run(CommandId.SHOW_HISTORY);
    assertFalse(NoteWindow.fx(() -> note.editor().focusedProperty().get()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(NoteWindow.fx(() -> past().isShowing()));
    assertTrue(NoteWindow.fx(() -> note.editor().focusedProperty().get()));
  }

  @Test
  void aChangeOfTheFileComesIntoTheListButNotUnderAVersion() {
    type(Keymap.MACOS);
    open(1);
    files.write("a.org", NEW + "* Later\n");
    repositories.git(files.root(), "commit", "--quiet", "-am", "later");
    files.refresh(note.session, note.file);
    settle();
    assertEquals(3, NoteWindow.fx(() -> past().versions().size()));
    assertEquals(MIDDLE, textOfThePast());
    HeadlessFx.run(past()::backToNow);
    awaitVersions(4);
  }

  @Test
  void leavingTheNoteClosesTheBar() {
    type(Keymap.MACOS);
    open(1);
    note.run(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil("left", () -> !note.isEditing());
    assertFalse(NoteWindow.fx(() -> past().isShowing()));
    assertEquals(0, NoteWindow.fx(() -> past().versions().size()));
    assertNothingWritten();
  }

  /**
   * The whole path with a thousand commits. Durations are printed for the report; a busy machine
   * must not fail the test.
   */
  @Test
  void aThousandCommitsAreListedAndShown() {
    StringBuilder stream = new StringBuilder();
    for (int i = 0; i < 1000; i++) {
      byte[] text = (NEW + "Line " + i + "\n").getBytes(StandardCharsets.UTF_8);
      stream
          .append("commit refs/heads/main\ncommitter Test <test@example.invalid> ")
          .append(1_700_000_000L + i * 20_000L)
          .append(" +0000\ndata 1\nx\n")
          .append(i == 0 ? "from refs/heads/main^0\n" : "")
          .append("M 100644 inline a.org\ndata ")
          .append(text.length)
          .append('\n')
          .append(new String(text, StandardCharsets.UTF_8));
    }
    files.write(directory.resolve("stream"), stream.toString().getBytes(StandardCharsets.UTF_8));
    repositories.git(files.root(), "-c", "alias.take=!git fast-import --quiet < ../stream", "take");
    repositories.git(files.root(), "reset", "--quiet", "--hard");
    note = new NoteWindow(files, NEW + "Line 999\n", "");
    note.edit("Walk");
    long start = System.nanoTime();
    HeadlessFx.run(note.window.commands().get(CommandId.SHOW_HISTORY)::run);
    HeadlessFx.waitUntil("first", () -> !past().versions().isEmpty());
    long first = System.nanoTime();
    HeadlessFx.waitUntil("all", () -> !past().loadingProperty().get());
    long all = System.nanoTime();
    HeadlessFx.type(KeyCode.HOME);
    HeadlessFx.waitUntil("oldest", () -> past().shownProperty().get().isPresent());
    long shown = System.nanoTime();
    System.out.printf(
        "History: 1000 commits, first versions %d ms, all %d ms, the oldest shown in %d ms%n",
        (first - start) / 1_000_000, (all - first) / 1_000_000, (shown - all) / 1_000_000);
    assertEquals(1003, NoteWindow.fx(() -> past().versions().size()));
    assertEquals(OLD, textOfThePast());
  }
}
