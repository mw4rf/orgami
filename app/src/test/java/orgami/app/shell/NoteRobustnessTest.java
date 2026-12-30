package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.note.Passage;
import orgami.app.note.TextCommand;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * What must not lose or change a byte of a file: line endings, long lines, text of any script, the
 * undo history, folded text and input methods, from the keys to the file.
 */
@ExtendWith(HeadlessFx.class)
class NoteRobustnessTest {
  private static final String CARET = "|>";
  private static final String ANCHOR = "<|";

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

  // --- The window ------------------------------------------------------------

  private static String keymap(Keymap keymap) {
    return "[editor]\nkeymap = \"" + keymap.word() + "\"\n";
  }

  private void open(String text, String settings, Extent extent) {
    note = new NoteWindow(files, text, settings);
    openPassage(extent);
  }

  private void openPassage(Extent extent) {
    FileOutline outline = note.session.stateProperty().get().content().outline(note.file).get();
    HeadlessFx.run(() ->
        note.workbench.edit(
            switch (extent) {
              case SECTION -> Passage.section(new SelectedEntry(outline.entries().getFirst()));
              case SUBTREE -> Passage.subtree(new SelectedEntry(outline.entries().getFirst()));
              case BEFORE_FIRST_HEADLINE -> Passage.beforeFirstHeadline(outline);
              case WHOLE_FILE -> Passage.wholeFile(outline);
            }));
    HeadlessFx.awaitLayout(note.scene);
  }

  /** Puts a text in the editor, as if it was typed, with its caret. */
  private void put(String marked) {
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      TextDocument document = control.document();
      String plain = plain(marked);
      control.replace(TextPoint.START, document.end(), plain);
      Selection selection = selection(document, marked);
      control.select(selection.anchor(), selection.caret());
    });
  }

  private static String plain(String marked) {
    return marked.replace(CARET, "").replace(ANCHOR, "");
  }

  private static int caret(String marked) {
    return marked.replace(ANCHOR, "").indexOf(CARET);
  }

  private static int anchor(String marked) {
    int anchor = marked.replace(CARET, "").indexOf(ANCHOR);
    return anchor < 0 ? caret(marked) : anchor;
  }

  private static Selection selection(TextDocument document, String marked) {
    return new Selection(document.pointAt(anchor(marked)), document.pointAt(caret(marked)));
  }

  private String state() {
    return NoteWindow.fx(() -> {
      TextDocument document = note.control().document();
      Selection selection = note.control().selection();
      return marked(
          document.text(),
          document.offsetOf(selection.anchor()),
          document.offsetOf(selection.caret()));
    });
  }

  private static String marked(String text, int anchor, int caret) {
    StringBuilder all = new StringBuilder(text);
    if (anchor == caret) {
      return all.insert(caret, CARET).toString();
    }
    all.insert(Math.max(anchor, caret), anchor > caret ? ANCHOR : CARET);
    return all.insert(Math.min(anchor, caret), anchor > caret ? CARET : ANCHOR).toString();
  }

  private void press(KeyCode code, String typed, Modifier... modifiers) {
    NoteWindow.fx(() -> {
      Set<Modifier> held = Set.of(modifiers);
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, held);
      if (!typed.isEmpty()) {
        fire(KeyEvent.KEY_TYPED, typed, KeyCode.UNDEFINED, held);
      }
      return true;
    });
  }

  private void fire(EventType<KeyEvent> type, String character, KeyCode code, Set<Modifier> held) {
    note.control().fireEvent(HostKeys.event(type, character, code, held));
  }

  /**
   * Presses keys by their names, apart by blanks: {@code M-S-Left}, {@code C-c}, {@code *}. Those
   * of a command of Org are the ones of a Mac, for which others may stand here.
   */
  private void keys(String names) {
    for (String name : HostKeys.ofOrg(names).split(" ")) {
      List<Modifier> held = new ArrayList<>();
      String rest = name;
      while (rest.length() > 2 && rest.charAt(1) == '-') {
        held.add(
            switch (rest.charAt(0)) {
              case 'C' -> Modifier.CONTROL;
              case 'M' -> Modifier.ALT;
              case 'S' -> Modifier.SHIFT;
              case 'D' -> Modifier.SHORTCUT;
              default -> throw new IllegalArgumentException(name);
            });
        rest = rest.substring(2);
      }
      Modifier[] modifiers = held.toArray(Modifier[]::new);
      switch (rest) {
        case "RET" -> press(KeyCode.ENTER, "\r", modifiers);
        case "TAB" -> press(KeyCode.TAB, "\t", modifiers);
        case "ESC" -> press(KeyCode.ESCAPE, "\u001b", modifiers);
        case "Left", "Right", "Up", "Down" ->
            press(KeyCode.valueOf(rest.toUpperCase(Locale.ROOT)), "", modifiers);
        default -> {
          boolean letter = rest.matches("[a-z]");
          press(
              letter
                  ? KeyCode.valueOf(rest.toUpperCase(Locale.ROOT))
                  : rest.equals(";") ? KeyCode.SEMICOLON : KeyCode.UNDEFINED,
              held.contains(Modifier.CONTROL) ? "\u0001" : rest,
              modifiers);
        }
      }
    }
  }

  /** The line under the text; empty if there is none. */
  private String told() {
    return NoteWindow.fx(() ->
        note.control().lookup(".editor-prompt") instanceof javafx.scene.control.Label label
            ? label.getText()
            : "");
  }

  private void compose(String composed, String committed) {
    HeadlessFx.run(() ->
        note.control()
            .fireEvent(
                new InputMethodEvent(
                    InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                    composed.isEmpty()
                        ? List.of()
                        : List.of(
                            new InputMethodTextRun(composed, InputMethodHighlight.UNSELECTED_RAW)),
                    committed,
                    composed.length())));
  }

  private List<String> shownLines() {
    return NoteWindow.fx(() -> {
      TextDocument document = note.control().document();
      return IntStream.range(0, document.rowCount())
          .mapToObj(row -> document.line(document.lineOfRow(row)))
          .toList();
    });
  }

  private void fold(String... lines) {
    for (String line : lines) {
      HeadlessFx.run(() -> {
        TextDocument document = note.control().document();
        for (int i = 0; i < document.lineCount(); i++) {
          if (document.line(i).equals(line) && document.foldOf(i).isEmpty()) {
            note.control().moveTo(new TextPoint(i, 0));
            return;
          }
        }
        throw new AssertionError("no such line");
      });
      keys("TAB");
    }
  }

  private void caretAt(String line) {
    HeadlessFx.run(() -> {
      TextDocument document = note.control().document();
      int at =
          IntStream.range(0, document.lineCount())
              .filter(i -> document.line(i).equals(line))
              .findFirst()
              .orElseThrow();
      note.control().moveTo(document.endOf(at));
    });
  }

  private void save() {
    note.run(CommandId.SAVE);
    note.awaitSaved();
    HeadlessFx.waitUntil("not busy", () -> !note.workbench.notes().isBusy());
  }

  /** Another program writes the file, and the application notices. */
  private void writeOutside(String text) {
    files.write(note.file, text.getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, note.file);
    HeadlessFx.awaitLayout(note.scene);
  }

  private void leaveWindow() {
    HeadlessFx.run(note.workbench.notes()::leaveWindow);
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.waitUntil("not busy", () -> !note.workbench.notes().isBusy());
    HeadlessFx.awaitLayout(note.scene);
  }

  private boolean isModified() {
    return NoteWindow.fx(() -> note.editor().isModified());
  }

  private void undo() {
    HeadlessFx.run(() -> note.control().undo());
  }

  private void redo() {
    HeadlessFx.run(() -> note.control().redo());
  }

  private void clipboard(String text) {
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString(text);
      Clipboard.getSystemClipboard().setContent(content);
    });
  }

  private String clipboard() {
    return NoteWindow.fx(() -> Clipboard.getSystemClipboard().getString());
  }

  // --- Line endings --------------------------------------------------------------

  /** Texts and keys, or the name of a command, of every family that makes lines. */
  private static final List<List<String>> COMMANDS =
      List.of(
          List.of("* a\n- b|>\n- c\n", "RET"),
          List.of("- b|>", "RET"),
          List.of("- b|>", "M-RET"),
          List.of("1. b|>", "M-S-RET"),
          List.of("* a\n- b|>\n  more\n- c\n", "M-Down"),
          List.of("* a\n- b|>\n- c", "M-Down"),
          List.of("* a\n- b\n- c|>\n", "C-M-Right"),
          List.of("| a | b|> |\n| c | d |\n", "RET"),
          List.of("| a | b|> |", "RET"),
          List.of("| a | b|> |", "TAB"),
          List.of("| a | b|> |", "M-S-Down"),
          List.of("| a | b|> |\n| ccc | d |\n", "M-Down"),
          List.of("| a | b|> |", "INSERT_RULE"),
          List.of("* a|>\nx\n* b\ny", "M-Down"),
          List.of("* a\nx\n** b|>\ny\n", "C-M-S-Left"),
          List.of("* a\nli|>ne\n", "D-S-h"),
          List.of("li|>ne", "D-S-h"),
          List.of("* TODO a|>\nx\n", "D-S-k"),
          List.of("* TODO a|>", "D-S-k"),
          List.of("* a|>\nx\n", "INSERT_PROPERTY_DRAWER"),
          List.of("* a|>", "INSERT_PROPERTY_DRAWER"),
          List.of("* a [/]\n- [ ] b|>\n- [ ] c\n", "D-S-u"),
          List.of("o|>ne\ntwo\n\nthree\n", "M-Down"),
          List.of("o|>ne", "RET"));

  private List<String> results(String newLine) {
    // The state DONE writes when it was reached.
    String file = "#+TODO: TODO | DONE(d!)\n* a\nx\n".replace("\n", newLine);
    open(file, "", Extent.SUBTREE);
    note.close();
    List<String> results = new ArrayList<>();
    note = new NoteWindow(files, file, "");
    openPassage(Extent.WHOLE_FILE);
    String head = "#+TODO: TODO | DONE(d!)" + newLine;
    for (List<String> command : COMMANDS) {
      put(head + command.getFirst().replace("\n", newLine));
      run(command.getLast());
      String after = state();
      save();
      assertEquals(
          state().replace(CARET, ""), new String(note.bytes(), StandardCharsets.UTF_8), "saved");
      results.add((after + "\n==\n" + state()).replaceAll("\\[\\d{4}-[^]]*]", "[TIME]"));
      if (!command.getFirst().contains("\n")) {
        results.add(ofOneLine(command, newLine));
      }
    }
    note.close();
    return results;
  }

  /** The same without the line above, so that the text has no line break that tells its kind. */
  private String ofOneLine(List<String> command, String newLine) {
    put(command.getFirst());
    run(command.getLast());
    String after = state();
    save();
    String saved = new String(note.bytes(), StandardCharsets.UTF_8);
    assertEquals(saved.replace("\r\n", "\n").replace("\n", newLine), saved, "one kind of ending");
    // An empty file would have no style: the next text gives it one.
    return after.replaceAll("\\[\\d{4}-[^]]*]", "[TIME]");
  }

  private void run(String command) {
    if (command.contains("_")) {
      HeadlessFx.run(() -> note.editor().run(TextCommand.valueOf(command)));
    } else {
      keys(command);
    }
  }

  @Test
  void aCommandWritesTheLineEndingsOfTheFile() {
    List<String> unix = results("\n");
    List<String> windows = results("\r\n");
    for (int i = 0; i < unix.size(); i++) {
      String expected = unix.get(i).replace("\n", "\r\n").replace("\r\n==\r\n", "\n==\n");
      assertEquals(expected, windows.get(i), "result " + i);
    }
  }

  @ParameterizedTest
  @EnumSource
  void newLinesOfAFileWithCarriageReturnsHaveThem(Keymap keymap) {
    open("* a\r\none\r\ntwo\r\n", keymap(keymap), Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 2)));
    if (keymap == Keymap.VIM) {
      keys("i");
    }
    keys("x RET y");
    clipboard("p\nq\r\nr");
    HeadlessFx.run(() -> note.control().paste());
    compose("", "é\n");
    save();
    note.assertFile("* a\r\nonx\r\nyp\r\nq\r\nré\r\ne\r\ntwo\r\n");
  }

  @ParameterizedTest
  @EnumSource
  void aLineOfAFileWithBothEndingsKeepsItsOwn(Keymap keymap) {
    open("* a\r\none\r\ntwo\nthree\r\nfour\nend", keymap(keymap), Extent.WHOLE_FILE);
    for (int line : new int[] {4, 3, 2, 1}) {
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(line, line == 1 ? 3 : 1)));
      if (keymap == Keymap.VIM) {
        keys("i");
      }
      keys("RET");
      if (keymap == Keymap.VIM) {
        keys("ESC");
      }
    }
    save();
    note.assertFile("* a\r\none\r\n\r\nt\nwo\nt\r\nhree\r\nf\nour\nend\n");
  }

  private static String style(String text, String kind) {
    return switch (kind) {
      case "windows" -> text.replace("\n", "\r\n");
      case "mixed" -> text.replaceFirst("\n", "\r\n");
      default -> text;
    };
  }

  private String file() {
    return new String(note.bytes(), StandardCharsets.UTF_8);
  }

  /** Asks for a save; whether the file has the text now. */
  private boolean saves() {
    HeadlessFx.run(note.workbench.notes()::save);
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.waitUntil("not busy", () -> !note.workbench.notes().isBusy());
    HeadlessFx.awaitLayout(note.scene);
    return !isModified();
  }

  /**
   * What can be done beside a carriage return that is alone, after "x" and before "y": the keys and
   * what the text is after them. The file has the text to the byte, or is as it was.
   */
  @ParameterizedTest
  @ValueSource(strings = {"unix", "windows", "mixed"})
  void aCarriageReturnAloneGoesOnlyWhenItIsDeleted(String kind) {
    record Edit(int column, Runnable action, String line, boolean saved) {}
    String file = style("* a\nx\ry\n- z\n- w\n", kind);
    open(file, "", Extent.WHOLE_FILE);
    Runnable paste = () -> HeadlessFx.run(() -> note.control().paste());
    // After it, a line feed is not put in a file that has them alone.
    String after = kind.equals("windows") ? "x\r\ny" : "x\ry";
    List<Edit> edits =
        List.of(
            new Edit(0, () -> keys("RET"), "\nx\ry", true),
            new Edit(1, () -> keys("RET"), "x\n\ry", false),
            new Edit(2, () -> keys("RET"), after, false),
            new Edit(3, () -> keys("RET"), "x\ry\n", true),
            new Edit(1, () -> keys("b"), "xb\ry", false),
            new Edit(2, () -> keys("b"), "x\rby", false),
            new Edit(2, paste, kind.equals("windows") ? "x\r\npy" : "x\ry", false),
            new Edit(1, paste, "x\np\ry", false),
            new Edit(2, () -> press(KeyCode.DELETE, ""), "x\r", false),
            new Edit(1, () -> press(KeyCode.DELETE, ""), "xy", true),
            new Edit(2, () -> press(KeyCode.BACK_SPACE, ""), "xy", true));
    clipboard("\np");
    for (int i = 0; i < edits.size(); i++) {
      Edit edit = edits.get(i);
      String name = kind + " " + i;
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, edit.column())));
      edit.action().run();
      String line = edit.line();
      boolean refused = kind.equals("windows") ? false : line.equals("x\r") || line.equals("x\ry");
      if (refused) {
        assertEquals(file, note.text(), name);
        assertEquals(note.messages.text("editor.return.refused"), told(), name);
        assertFalse(isModified(), name);
        continue;
      }
      String typed = note.text();
      if (kind.equals("windows")) {
        String own = line.startsWith("x\r\n") ? "x\r\r\n" + line.substring(3) : line;
        own = own.startsWith("x\r\r\n") ? own : own.replace("\n", "\r\n");
        assertEquals(file.replace("x\ry", own), typed, name);
      } else {
        assertEquals(file.replace("x\ry", line), typed, name);
      }
      // The engine refuses any change of a text with one if the file has \r\n.
      boolean saved = edit.saved() && (!kind.equals("windows") || line.equals("xy"));
      assertEquals(saved, saves(), name);
      assertEquals(saved ? typed : file, file(), name);
      undo();
      assertEquals(file, note.text(), name + ", undone");
      if (isModified()) {
        // It was saved: the line comes back in the file only if it is one that it has.
        assertEquals(!line.equals("xy"), saves(), name);
        if (line.equals("xy")) {
          assertEquals(typed, file(), name);
          redo();
          assertFalse(isModified(), name);
          writeOutside(file);
          HeadlessFx.waitUntil("text", () -> note.text().equals(file));
        }
      }
      assertEquals(file, file(), name);
    }
  }

  @ParameterizedTest
  @EnumSource
  void aCarriageReturnAloneIsCutAndPutBackAsItIs(Keymap keymap) {
    open("* a\nx\ry\nz\n", keymap(keymap), Extent.WHOLE_FILE);
    switch (keymap) {
      case MACOS -> {
        HeadlessFx.run(() -> note.control().select(new TextPoint(1, 0), new TextPoint(2, 0)));
        HeadlessFx.run(() -> note.control().cut());
        HeadlessFx.run(() -> note.control().moveTo(note.control().document().end()));
        HeadlessFx.run(() -> note.control().paste());
      }
      case EMACS -> {
        HeadlessFx.run(() -> note.control().select(new TextPoint(1, 0), new TextPoint(2, 0)));
        keys("C-w");
        HeadlessFx.run(() -> note.control().moveTo(note.control().document().end()));
        keys("C-y");
      }
      case VIM -> {
        HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 0)));
        keys("d d p");
      }
    }
    assertEquals("* a\nz\nx\ry\n", note.text());
    save();
    note.assertFile("* a\nz\nx\ry\n");
  }

  /** A text that ends with a carriage return would make a line break of the line feed after it. */
  @ParameterizedTest
  @EnumSource
  void aTextThatEndsWithACarriageReturnIsNotPutBeforeALineFeed(Keymap keymap) {
    for (String file : List.of("* a\nx\ry\nzz\nq\n", "* a\r\nx\ry\nzz\nq\r\n")) {
      if (note != null) {
        note.close();
      }
      open(file, keymap(keymap), Extent.WHOLE_FILE);
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 0)));
      switch (keymap) {
        case MACOS, EMACS -> {
          HeadlessFx.run(() -> note.control().select(new TextPoint(1, 0), new TextPoint(1, 2)));
          if (keymap == Keymap.EMACS) {
            keys("M-w");
          } else {
            HeadlessFx.run(() -> note.control().copy());
          }
        }
        case VIM -> keys("v l y");
      }
      putBack(keymap, 2);
      assertEquals(visible(file), visible(note.text()));
      assertEquals(note.messages.text("editor.return.refused"), told());
      assertFalse(isModified());

      // Inside the line it is made: the clipboard does have the carriage return.
      putBack(keymap, 1);
      assertEquals(visible(file.replace("zz", "zx\rz")), visible(note.text()));
      undo();
      assertEquals(visible(file), visible(note.text()));
      assertEquals(visible(file), visible(file()));
    }
  }

  private void putBack(Keymap keymap, int column) {
    // Vim puts it after the character that the cursor is on.
    int at = keymap == Keymap.VIM ? column - 1 : column;
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(2, at)));
    switch (keymap) {
      case MACOS -> HeadlessFx.run(() -> note.control().paste());
      case EMACS -> keys("C-y");
      case VIM -> keys("p");
    }
  }

  /** The text, the caret and the mode are as before: what is typed next goes where it was to go. */
  @ParameterizedTest
  @CsvSource({
    "VIM, r RET, 2, 1",
    "VIM, x, 2, 1",
    "VIM, c l, 2, 1",
    "VIM, c w, 2, 1",
    "VIM, d l, 2, 1",
    "VIM, v d, 2, 1",
    "VIM, o, 5, 0",
    "VIM, 3 o, 5, 0",
    "VIM, p, 5, 0",
    "EMACS, C-t, 2, 1",
    "EMACS, C-t, 2, 2",
    "EMACS, C-o, 2, 1",
    "EMACS, C-k, 2, 1"
  })
  void aCommandOfTheKeysThatIsRefusedLeavesAllAsItWas(
      Keymap keymap, String names, int line, int column) {
    // The last line ends the text after a carriage return.
    String file = "* a\nb\n\ry\nz\nq\n\r";
    open(file, keymap(keymap), Extent.WHOLE_FILE);
    if (names.equals("p")) {
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(3, 0)));
      keys("y y");
    }
    TextPoint at = new TextPoint(line, column);
    HeadlessFx.run(() -> note.control().moveTo(at));
    keys(names);
    assertEquals(visible(file), visible(note.text()));
    assertEquals(note.messages.text("editor.return.refused"), told());
    assertEquals(at, NoteWindow.fx(() -> note.control().selection().caret()));
    assertFalse(isModified());
    if (keymap == Keymap.VIM) {
      // Still in normal mode: x is a command.
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 0)));
      keys("x");
      assertEquals(visible(file.replace("b", "")), visible(note.text()));
    }
  }

  private static String visible(String text) {
    return text.replace("\r", "[CR]").replace("\n", "[LF]");
  }

  @Test
  void aYankThatIsRefusedIsNotReplacedByAnOlderOne() {
    open("* a\nx\ry\nzz\nq\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().select(new TextPoint(2, 0), new TextPoint(2, 1)));
    keys("M-w");
    HeadlessFx.run(() -> note.control().select(new TextPoint(2, 2), new TextPoint(3, 1)));
    keys("M-w");
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 2)));
    keys("C-y");
    assertEquals(note.messages.text("editor.return.refused"), told());
    keys("M-y");
    assertEquals("* a\nx\ry\nzz\nq\n", note.text());
  }

  /** At random: a save writes what is typed, to the byte, or nothing. */
  @ParameterizedTest
  @ValueSource(strings = {"unix", "windows", "mixed"})
  void aSaveWritesWhatIsTypedOrNothing(String kind) {
    String file = style("* a\nx\ry\n- z\r!\n- w\n\r\r|\n| c | d\re |\n** b\r t\nq\n", kind);
    open(file, "", Extent.WHOLE_FILE);
    List<String> all =
        List.of(
            "RET",
            "RET",
            "x",
            "BACK",
            "DELETE",
            "M-Up",
            "M-Down",
            "C-M-Right",
            "C-M-Left",
            "TAB",
            "M-RET",
            "D-S-u",
            "D-S-h",
            "D-S-k",
            "CUT",
            "PASTE",
            "UNDO",
            "REDO",
            "S-Right",
            "S-Down");
    Random random = new Random(7);
    int written = 0;
    int refused = 0;
    for (int round = 0; round < 60; round++) {
      String before = file();
      StringBuilder pressed = new StringBuilder(kind);
      for (int i = 0; i < 4; i++) {
        String key = all.get(random.nextInt(all.size()));
        HeadlessFx.run(() -> {
          TextDocument document = note.control().document();
          if (random.nextInt(4) > 0) {
            note.control().moveTo(document.pointAt(random.nextInt(document.length() + 1)));
          }
        });
        pressed.append(' ').append(key);
        String text = note.text();
        boolean over = NoteWindow.fx(() -> !note.control().selection().isEmpty());
        long returns = text.chars().filter(c -> c == '\r').count();
        switch (key) {
          case "BACK" -> press(KeyCode.BACK_SPACE, "");
          case "DELETE" -> press(KeyCode.DELETE, "");
          case "CUT" -> HeadlessFx.run(() -> note.control().cut());
          case "PASTE" -> HeadlessFx.run(() -> note.control().paste());
          case "UNDO" -> undo();
          case "REDO" -> redo();
          default -> keys(key);
        }
        if (Set.of("RET", "x", "M-Up", "M-Down", "TAB").contains(key)
            // What is typed over a selection takes the place of what it has.
            && !over
            && NoteWindow.fx(() -> note.control().selection().isEmpty())
            && !kind.equals("mixed")) {
          assertTrue(
              note.text().chars().filter(c -> c == '\r').count() >= returns
                  || note.text().length() < text.length(),
              "a carriage return less:" + pressed);
        }
      }
      String typed = note.text();
      if (kind.equals("unix")) {
        assertFalse(typed.contains("\r\n"), "a line break of two:" + pressed);
      }
      if (typed.equals(before)) {
        continue;
      }
      if (saves()) {
        written++;
        assertEquals(
            visible(typed + (typed.endsWith("\n") ? "" : "\n")),
            visible(file()),
            "saved:" + pressed);
      } else {
        refused++;
        assertEquals(before, file(), "refused:" + pressed);
        while (isModified() && NoteWindow.fx(() -> note.control().undo())) {}
        if (isModified()) {
          // What was saved in an earlier round was undone: the file is taken again.
          HeadlessFx.run(() ->
              note.control().replace(TextPoint.START, note.control().document().end(), before));
        }
      }
    }
    assertTrue(
        (written > 5 || kind.equals("windows")) && refused > 5,
        written + " written, " + refused + " refused");
  }

  /** Lines that end differently, and what a command does with them. */
  @Test
  void aCommandChangesNoEndingInAFileWithBoth() {
    open("* a\r\nx\n", "", Extent.WHOLE_FILE);
    List<String> refused = new ArrayList<>();
    for (int first = 0; first < 2; first++) {
      for (List<String> command : COMMANDS) {
        String[] lines = command.getFirst().split("(?<=\n)");
        StringBuilder mixed = new StringBuilder("#+TITLE: t\r\n#+DATE: d\n");
        for (int i = 0; i < lines.length; i++) {
          mixed.append((i + first) % 2 == 0 ? lines[i].replace("\n", "\r\n") : lines[i]);
        }
        String name = first + " " + command;
        String before = mixed.toString().replace(CARET, "");
        if (isModified()) {
          HeadlessFx.run(() ->
              note.control().replace(TextPoint.START, note.control().document().end(), file()));
        }
        assertFalse(isModified());
        writeOutside(before);
        HeadlessFx.waitUntil("text", () -> note.text().equals(before) && !isModified());
        HeadlessFx.run(() ->
            note.control().moveTo(note.control().document().pointAt(caret(mixed.toString()))));
        run(command.getLast());
        String after = note.text();
        assertEndings(before, after, name);
        if (saves()) {
          assertEquals(visible(after.endsWith("\n") ? after : after + "\n"), visible(file()), name);
        } else {
          refused.add(name + visible(before) + " => " + visible(after));
        }
      }
    }
    assertEquals(List.of(), refused);
  }

  /** The last line has no break: the one that it gets is a line feed, whatever is above it. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "- a\n- b|>/M-RET/- a\n- b\n- ",
        "1. a\n2. b|>/M-RET/1. a\n2. b\n3. ",
        "| a |\n| b|> |/TAB/| a |\n| b |\n|   |",
        "- a|>\n- b/M-Down/- b\n- a",
        "- a\n- b|>/M-Up/- b\n- a",
        "| a|> |\n| b |/M-Down/| b |\n| a |",
        "* a|>\n* b/M-Down/* b\n* a"
      })
  void aLineBelowALastOneWithoutABreakIsOneOfItsOwn(String sample) {
    String[] parts = sample.split("/");
    for (String first : List.of("\n", "\r\n")) {
      if (note != null) {
        note.close();
      }
      // The breaks of the file: the other kind, then the one above the last line.
      String head = "* h" + (first.equals("\n") ? "\r\n" : "\n");
      String text = head + parts[0].replace("\n", first);
      open(text.replace(CARET, ""), "", Extent.WHOLE_FILE);
      HeadlessFx.run(() -> note.control().moveTo(note.control().document().pointAt(caret(text))));
      keys(parts[1]);
      int second = parts[2].indexOf('\n') + 1;
      String wanted =
          head + parts[2].substring(0, second).replace("\n", first) + parts[2].substring(second);
      assertEquals(visible(wanted), visible(note.text().replaceFirst("\n$", "")));
      save();
      assertEquals(visible(wanted + "\n"), visible(file()));
    }
  }

  /** The lines above and below a change end as before, and the breaks between stay in order. */
  private static void assertEndings(String before, String after, String name) {
    List<String> old = List.of(before.split("(?<=\n)"));
    List<String> now = List.of(after.split("(?<=\n)"));
    int limit = Math.min(old.size(), now.size());
    for (int i = 0; i < limit && isSame(old.get(i), now.get(i)); i++) {
      assertEquals(old.get(i), now.get(i), "line " + i + " of " + name);
    }
    for (int i = 1; i <= limit; i++) {
      String line = old.get(old.size() - i);
      if (!isSame(line, now.get(now.size() - i))) {
        break;
      }
      assertEquals(line, now.get(now.size() - i), "line " + i + " from the end of " + name);
    }
    if (old.size() == now.size() && before.endsWith("\n") == after.endsWith("\n")) {
      assertEquals(
          before.replaceAll("[^\r\n]", ""), after.replaceAll("[^\r\n]", ""), "breaks of " + name);
    }
  }

  /** But for how they end; a last line without a break is one that may get it. */
  private static boolean isSame(String old, String now) {
    return old.endsWith("\n") == now.endsWith("\n")
        && old.stripTrailing().equals(now.stripTrailing());
  }

  // --- What is asked first ---------------------------------------------------------

  private Node find(String style) {
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() -> note.scene.lookup(style));
  }

  @Test
  void whatIsAskedForIsWrittenWithTheEndingsOfTheFile() {
    for (String newLine : List.of("\n", "\r\n")) {
      if (note != null) {
        note.close();
      }
      open("* a\none\ntwo\n".replace("\n", newLine), keymap(Keymap.EMACS), Extent.WHOLE_FILE);
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 3)));
      keys("C-c .");
      find(".date-popover");
      note.press("popover.date.set");
      keys("RET");
      keys("C-c !");
      find(".date-popover");
      note.press("popover.date.set");
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(3, 0)));
      nameDrawer("NOTES");
      HeadlessFx.run(
          () -> note.control().select(new TextPoint(6, 0), note.control().document().end()));
      nameDrawer("MORE");
      save();
      String saved = file().replaceAll("\\d{4}-\\d\\d-\\d\\d \\w+", "DAY");
      assertEquals(
          "* a\none<DAY>\n[DAY]\n:NOTES:\n\n:END:\n:MORE:\ntwo\n:END:\n".replace("\n", newLine),
          saved);
      // One line without a line break tells nothing of the kind of the file.
      put("two");
      nameDrawer("ALL");
      save();
      assertEquals(file().replace("\r\n", "\n").replace("\n", newLine), file());
      assertTrue(file().contains(":ALL:" + newLine));
    }
  }

  private void nameDrawer(String name) {
    note.run(CommandId.INSERT_DRAWER);
    TextField field = (TextField) find(".sheet .text-field");
    HeadlessFx.run(() -> field.setText(name));
    note.press("editor.drawer.insert");
    HeadlessFx.awaitLayout(note.scene);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void whatIsComposedWhileACommandAsksStaysInTheText(boolean committedBefore) {
    open("* a\nx\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 1)));
    // While something is composed, nothing is asked.
    compose("に", "");
    keys("C-c");
    HeadlessFx.run(() -> note.editor().insertTimestamp(true));
    HeadlessFx.run(() -> note.editor().insertDrawer());
    assertNull(find(".sheet .text-field"));
    assertTrue(NoteWindow.fx(() -> note.control().isComposing()));
    assertNull(find(".date-popover"));
    compose("", "");
    note.run(CommandId.INSERT_DRAWER);
    TextField field = (TextField) find(".sheet .text-field");
    HeadlessFx.run(() -> field.setText("NOTES"));
    compose("に", "");
    if (committedBefore) {
      compose("", "日");
    }
    note.press("editor.drawer.insert");
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(note.messages.text("editor.command.changed"), told());
    assertEquals("NOTES", NoteWindow.fx(field::getText));
    if (!committedBefore) {
      assertTrue(NoteWindow.fx(() -> note.control().isComposing()));
      compose("", "日");
    }
    assertEquals("* a\nx日\n", note.text());
    save();
    note.assertFile("* a\nx日\n");
  }

  @ParameterizedTest
  @EnumSource
  void aByteOrderMarkStaysBeforeTheText(Keymap keymap) {
    String mark = "\uFEFF";
    open(mark + "#+TITLE: t\n* a\n", keymap(keymap), Extent.WHOLE_FILE);
    assertEquals("#+TITLE: t\n* a\n", note.text());
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 1)));
    keys("Left Left Up");
    assertEquals(TextPoint.START, note.caret());
    if (keymap == Keymap.VIM) {
      keys("i");
    }
    keys("RET");
    HeadlessFx.run(() -> note.control().moveTo(TextPoint.START));
    keys("x");
    save();
    note.assertFile(mark + "x\n#+TITLE: t\n* a\n");
    HeadlessFx.run(() -> {
      note.control().select(TextPoint.START, note.control().document().end());
      note.control().cut();
      note.control().paste();
    });
    keys("y");
    save();
    note.assertFile(mark + "x\n#+TITLE: t\n* a\ny\n");
  }

  @Test
  void aFinalLineBreakIsKeptAndAMissingOneIsAdded() {
    open("* a\nx", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 3)));
    keys("b");
    save();
    note.assertFile("* ab\nx\n");
    keys("c");
    save();
    note.assertFile("* abc\nx\n");
  }

  /** Several lines in a line of each kind, of a file that begins with the one or the other. */
  @ParameterizedTest
  @EnumSource
  void whatIsPastedEndsAsTheLineThatItGoesIn(Keymap keymap) {
    for (boolean returnsFirst : new boolean[] {false, true}) {
      String one = returnsFirst ? "\r\n" : "\n";
      String two = returnsFirst ? "\n" : "\r\n";
      if (note != null) {
        note.close();
      }
      open(
          "* a" + one + "one" + one + "two" + two + "end" + two, keymap(keymap), Extent.WHOLE_FILE);
      clipboard("p\nq\r\nr");
      for (int line : new int[] {2, 1}) {
        // Vim puts it after the character that the cursor is on.
        HeadlessFx.run(
            () -> note.control().moveTo(new TextPoint(line, keymap == Keymap.VIM ? 0 : 1)));
        switch (keymap) {
          case MACOS -> HeadlessFx.run(() -> note.control().paste());
          case EMACS -> keys("C-y");
          case VIM -> keys("p");
        }
      }
      save();
      assertEquals(
          visible(
              "* a" + one + "op" + one + "q" + one + "rne" + one + "tp" + two + "q" + two + "rwo"
                  + two + "end" + two),
          visible(file()));
    }
  }

  /** How each line is shown: its styles, and its text with those of its parts. */
  private List<String> shown() {
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() ->
        NoteWindow.all(note.control())
            .filter(node -> node.getStyleClass().contains("line") && node.isVisible())
            .sorted(Comparator.comparingDouble(node -> node.getBoundsInParent().getMinY()))
            .map(node ->
                node.getStyleClass()
                    + NoteWindow.all(node)
                        .filter(Text.class::isInstance)
                        .map(Text.class::cast)
                        .map(text -> text.getStyleClass() + text.getText())
                        .toList()
                        .toString())
            .toList());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "* TODO a|>\nx\n* b\n/TAB/D-S-k",
        "#+TODO: NEXT | OK\n* NEXT a|>\nx\n/TAB/D-S-k",
        "- a|>\n  - in\n- b\n* c\n/TAB/M-Down",
        "| a|> | b |\n| ccc | d |\n* c\n/TAB/M-Down"
      })
  void aFirstLineAfterAByteOrderMarkIsAsAnyOther(String sample) {
    String[] parts = sample.split("/");
    List<List<String>> seen = new ArrayList<>();
    for (String mark : List.of("", "\uFEFF")) {
      if (note != null) {
        note.close();
      }
      open(mark + parts[0].replace(CARET, ""), "", Extent.WHOLE_FILE);
      List<String> states = new ArrayList<>(shown());
      for (int i = 1; i < parts.length; i++) {
        HeadlessFx.run(
            () -> note.control().moveTo(note.control().document().pointAt(caret(parts[0]))));
        keys(parts[i]);
        states.add(state());
        states.addAll(shownLines());
        states.addAll(shown());
      }
      if (isModified()) {
        save();
      }
      assertEquals(mark + note.text(), file());
      seen.add(states);
    }
    assertEquals(seen.getFirst(), seen.getLast());
    assertFalse(seen.getFirst().isEmpty());
  }

  // --- Long lines ------------------------------------------------------------------

  @Test
  void aLineWithThousandsOfLinksIsShownWithAFewNodesAndSavedWhole() {
    String line = "a [[file:b.org][link]] and *bold* ".repeat(3000);
    open("* a\n" + line + "\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, line.length() / 2)));
    keys("x");
    HeadlessFx.awaitLayout(note.scene);
    long nodes =
        NoteWindow.fx(() -> NoteWindow.all(note.control()).filter(Text.class::isInstance).count());
    assertTrue(nodes > 500 && nodes < 2500, nodes + " nodes");
    save();
    int half = line.length() / 2;
    note.assertFile("* a\n" + line.substring(0, half) + "x" + line.substring(half) + "\n");
  }

  // --- Text of any script --------------------------------------------------------

  private static final String FAMILY = "👨‍👩‍👧";
  private static final String FLAG = "🇫🇷";
  private static final String ACCENT = "e\u0301\u0323";

  /** What the caret goes over in one step, each. */
  private static final List<String> CLUSTERS =
      List.of(
          "a", FAMILY, FLAG, "🇩🇪", "b", ACCENT, "𝔘", "👍🏽", " ", "ש", "ל\u05B8", "ם", " ", "م",
          "ر\u064E", "ح", " ", "1", "漢", "한", ".");

  private static final String LINE = String.join("", CLUSTERS);

  private static List<Integer> places() {
    List<Integer> places = new ArrayList<>(List.of(0));
    for (String cluster : CLUSTERS) {
      places.add(places.getLast() + cluster.length());
    }
    return places;
  }

  @ParameterizedTest
  @EnumSource
  void theCaretGoesOverWholeCharacters(Keymap keymap) {
    open("* a\n" + LINE + "\nend\n", keymap(keymap), Extent.WHOLE_FILE);
    // Wherever it is asked to go.
    for (int column = 0; column <= LINE.length(); column++) {
      int at = column;
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, at)));
      assertTrue(places().contains(note.caret().column()), "column " + column);
      HeadlessFx.run(() -> note.control().select(new TextPoint(1, at), new TextPoint(0, 0)));
      assertTrue(
          places().contains(NoteWindow.fx(() -> note.control().selection().anchor().column())));
    }
    if (keymap == Keymap.VIM) {
      keys("ESC i");
    }
    String wordOn = keymap == Keymap.EMACS ? "M-Right" : HostKeys.ofText("M-Right");
    String wordBack = keymap == Keymap.EMACS ? "M-Left" : HostKeys.ofText("M-Left");
    for (String key : List.of("Right", "Left", wordOn, wordBack, "S-Right", "S-Left")) {
      HeadlessFx.run(
          () -> note.control().moveTo(new TextPoint(1, key.endsWith("Right") ? 0 : LINE.length())));
      List<Integer> seen = new ArrayList<>();
      for (int i = 0; i < 60; i++) {
        TextPoint caret = note.caret();
        if (caret.line() == 1) {
          assertTrue(places().contains(caret.column()), key + " stops at " + caret.column());
          seen.add(caret.column());
        }
        keys(key);
      }
      assertTrue(seen.stream().distinct().count() > 4, key);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"BACK", "DELETE"})
  void aKeyRemovesAWholeCharacter(String key) {
    open("* a\n" + LINE + "\nend\n", "", Extent.WHOLE_FILE);
    List<String> left = new ArrayList<>(CLUSTERS);
    boolean back = key.equals("BACK");
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, back ? LINE.length() : 0)));
    while (!left.isEmpty()) {
      press(back ? KeyCode.BACK_SPACE : KeyCode.DELETE, "");
      left.remove(back ? left.size() - 1 : 0);
      assertEquals(
          "* a\n" + String.join("", left) + "\nend\n", note.text(), left.size() + " are left");
    }
    undo();
    undo();
    assertEquals("* a\n" + LINE + "\nend\n", note.text());
  }

  @Test
  void whatIsSelectedIsWhatIsReplacedAndTheRestIsSavedAsItWas() {
    open("* a\n" + LINE + "\n" + LINE + "\n", "", Extent.WHOLE_FILE);
    for (int from = 0; from < CLUSTERS.size(); from += 2) {
      int start = places().get(from);
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, start)));
      keys("S-Right S-Right");
      Selection selected = NoteWindow.fx(() -> note.control().selection());
      assertEquals(new TextPoint(1, start), selected.anchor());
      int last = Math.min(from + 2, CLUSTERS.size());
      if (last == from + 2) {
        assertEquals(new TextPoint(1, places().get(last)), selected.caret());
        clipboard("");
        HeadlessFx.run(() -> note.control().copy());
        assertEquals(CLUSTERS.get(from) + CLUSTERS.get(from + 1), clipboard());
      }
    }
    HeadlessFx.run(
        () -> note.control().select(new TextPoint(1, 1), new TextPoint(1, 1 + FAMILY.length())));
    keys("é");
    save();
    note.assertFile("* a\n" + LINE.replace(FAMILY, "é") + "\n" + LINE + "\n");
  }

  @Test
  void theMouseSelectsWholeCharacters() {
    open("* a\n" + LINE + "\nend\n", "", Extent.WHOLE_FILE);
    Point2D from = place(1, 0);
    Point2D to = place(1, places().get(8));
    for (double part = 0.05; part < 1; part += 0.05) {
      Point2D at = from.interpolate(to, part);
      mouse(MouseEvent.MOUSE_PRESSED, from, 1);
      mouse(MouseEvent.MOUSE_DRAGGED, at, 1);
      mouse(MouseEvent.MOUSE_RELEASED, at, 1);
      Selection selected = NoteWindow.fx(() -> note.control().selection());
      assertEquals(new TextPoint(1, 0), selected.anchor());
      assertTrue(places().contains(selected.caret().column()), "to " + selected.caret().column());
      mouse(MouseEvent.MOUSE_PRESSED, at, 2);
      mouse(MouseEvent.MOUSE_RELEASED, at, 2);
      Selection word = NoteWindow.fx(() -> note.control().selection());
      assertTrue(places().contains(word.start().column()), "from " + word.start().column());
      assertTrue(places().contains(word.end().column()), "to " + word.end().column());
    }
  }

  private Point2D place(int line, int column) {
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(line, column)));
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() -> {
      Node caret = note.control().caretPlace();
      return caret.localToScene(
          caret.getLayoutBounds().getCenterX(), caret.getLayoutBounds().getCenterY());
    });
  }

  private void mouse(EventType<MouseEvent> type, Point2D at, int clicks) {
    boolean down = type != MouseEvent.MOUSE_RELEASED;
    HeadlessFx.run(() ->
        note.control()
            .fireEvent(
                new MouseEvent(
                    type,
                    at.getX(),
                    at.getY(),
                    at.getX(),
                    at.getY(),
                    MouseButton.PRIMARY,
                    clicks,
                    false,
                    false,
                    false,
                    false,
                    down,
                    false,
                    false,
                    false,
                    false,
                    false,
                    new PickResult(note.control(), at.getX(), at.getY()))));
  }

  // --- The undo history ----------------------------------------------------------

  @Test
  void anEditThatIsNotTypingIsOneStep() {
    open("* a\n- one\n- two\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 5)));
    clipboard("pas\nted");
    List<Runnable> edits =
        List.of(
            () -> HeadlessFx.run(() -> note.control().paste()),
            () -> {
              compose("に", "");
              compose("にほん", "");
              compose("", "日本");
            },
            () -> keys("M-Down"),
            () -> keys("RET"));
    keys("a b");
    for (int i = 0; i < edits.size(); i++) {
      String before = note.text();
      edits.get(i).run();
      String after = note.text();
      assertFalse(after.equals(before), "edit " + i);
      keys("c");
      undo();
      assertEquals(after, note.text(), "edit " + i + ", what is typed after it");
      undo();
      assertEquals(before, note.text(), "edit " + i);
      redo();
      assertEquals(after, note.text(), "edit " + i + ", again");
      undo();
      keys("d");
      String typed = note.text();
      redo();
      assertEquals(typed, note.text(), "nothing to redo after an edit");
      undo();
      assertEquals(before, note.text(), "edit " + i);
    }
  }

  @Test
  void typingOverASelectionIsOneStepWithWhatIsTypedNext() {
    open("* a\none two\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 7)));
    keys("x");
    HeadlessFx.run(() -> note.control().select(new TextPoint(1, 4), new TextPoint(1, 8)));
    keys("y z");
    assertEquals("* a\none yz\n", note.text());
    undo();
    assertEquals("* a\none twox\n", note.text());
    undo();
    assertEquals("* a\none two\n", note.text());
  }

  @Test
  void aSaveIsAnEndOfAStepAndTheTextKnowsWhetherItIsTheOneOfTheFile() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 1)));
    keys("b c");
    save();
    keys("d e");
    undo();
    assertEquals("* a\nxbc\n", note.text(), "only what was typed since the save");
    assertFalse(isModified());
    undo();
    assertEquals("* a\nx\n", note.text());
    assertTrue(isModified());
    save();
    note.assertFile("* a\nx\n");
    redo();
    assertTrue(isModified());
    save();
    note.assertFile("* a\nxbc\n");
  }

  private static final String CONFLICT = "note-editor.conflict.title";

  private boolean asksAboutConflict() {
    return note.says(note.messages.text(CONFLICT));
  }

  @Test
  void toUndoATextTakenFromTheFileAsksBeforeItIsWritten() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    writeOutside("* a\ntheirs\n");
    HeadlessFx.waitUntil("text", () -> note.text().equals("* a\ntheirs\n"));
    undo();
    assertEquals("* a\nx\n", note.text());
    assertTrue(asksAboutConflict());
    leaveWindow();
    note.assertFile("* a\ntheirs\n");
    // The same file noticed again changes nothing.
    files.refresh(note.session, note.file);
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(asksAboutConflict());
    HeadlessFx.run(note.workbench.notes()::save);
    HeadlessFx.awaitLayout(note.scene);
    note.assertFile("* a\ntheirs\n");
    redo();
    HeadlessFx.waitUntil("no question", () -> !asksAboutConflict());
    assertFalse(isModified());
    keys("b");
    save();
    assertTrue(new String(note.bytes(), StandardCharsets.UTF_8).contains("theirs"));
  }

  @Test
  void aChangeElsewhereInTheFileDoesNotAnswerForTheUser() {
    open("* a\nx\n* z\n", "", Extent.SUBTREE);
    writeOutside("* a\ntheirs\n* z\n");
    HeadlessFx.waitUntil("text", () -> note.text().contains("theirs"));
    undo();
    assertTrue(asksAboutConflict());
    writeOutside("* a\ntheirs\n* z\nmore\n");
    assertTrue(asksAboutConflict());
    leaveWindow();
    note.assertFile("* a\ntheirs\n* z\nmore\n");
    note.press("note-editor.conflict.discard");
    assertTrue(note.text().contains("theirs"));
    assertFalse(isModified());
  }

  @Test
  void toRedoAfterTheFileHasChangedAgainTakesTheTextOfTheFile() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    writeOutside("* a\ntheirs\n");
    HeadlessFx.waitUntil("text", () -> note.text().equals("* a\ntheirs\n"));
    undo();
    writeOutside("* a\nlatest\n");
    assertTrue(asksAboutConflict());
    redo();
    HeadlessFx.waitUntil("text", () -> note.text().equals("* a\nlatest\n"));
    assertFalse(asksAboutConflict());
    leaveWindow();
    note.assertFile("* a\nlatest\n");
  }

  @Test
  void theTextThatWasDiscardedForTheOneOfTheFileAsksWhenItComesBack() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 1)));
    keys("m");
    writeOutside("* a\ntheirs\n");
    assertTrue(asksAboutConflict());
    note.press("note-editor.conflict.discard");
    assertEquals("* a\ntheirs\n", note.text());
    undo();
    assertEquals("* a\nxm\n", note.text());
    assertTrue(asksAboutConflict());
    leaveWindow();
    note.assertFile("* a\ntheirs\n");
  }

  // --- Folds -----------------------------------------------------------------------

  private static final String FOLDED = "* a\none\n** b\nhid\nden\n** c\nlast\n";

  private void openFolded(Keymap keymap) {
    open(FOLDED, keymap(keymap), Extent.WHOLE_FILE);
    fold("** b");
    assertEquals(List.of("* a", "one", "** b", "** c", "last", ""), shownLines());
  }

  private String hidden(boolean removed, int lines) {
    return note.messages.count(removed ? "editor.hidden.removed" : "editor.hidden.copied", lines);
  }

  private void selectOverFold() {
    HeadlessFx.run(() -> note.control().select(new TextPoint(1, 1), new TextPoint(5, 2)));
  }

  @Test
  void aSelectionOverAFoldHasWhatIsHiddenAndSaysSo() {
    openFolded(Keymap.MACOS);
    selectOverFold();
    HeadlessFx.run(() -> note.control().copy());
    assertEquals("ne\n** b\nhid\nden\n**", clipboard());
    assertEquals(hidden(false, 2), told());
    record Edit(Runnable action, String after) {}
    List<Edit> edits =
        List.of(
            new Edit(() -> HeadlessFx.run(() -> note.control().cut()), ""),
            new Edit(() -> press(KeyCode.BACK_SPACE, ""), ""),
            new Edit(() -> keys("z"), "z"),
            new Edit(() -> keys("TAB"), "\t"),
            new Edit(() -> compose("", "é"), "é"),
            new Edit(() -> HeadlessFx.run(() -> note.control().paste()), "ne\n** b\nhid\nden\n**"));
    for (int i = 0; i < edits.size(); i++) {
      selectOverFold();
      edits.get(i).action().run();
      assertEquals("* a\no" + edits.get(i).after() + " c\nlast\n", note.text(), "edit " + i);
      assertEquals(hidden(true, 2), told(), "edit " + i);
      undo();
      assertEquals(FOLDED, note.text(), "edit " + i);
      if (shownLines().contains("hid")) {
        fold("** b");
      }
    }
    selectOverFold();
    keys("z");
    save();
    note.assertFile("* a\noz c\nlast\n");
  }

  static Stream<Arguments> foldedKeys() {
    return Stream.of(
        Arguments.of(Keymap.EMACS, "C-w", true),
        Arguments.of(Keymap.EMACS, "M-w", false),
        Arguments.of(Keymap.VIM, "d", true),
        Arguments.of(Keymap.VIM, "y", false),
        Arguments.of(Keymap.VIM, "c", true));
  }

  @ParameterizedTest
  @MethodSource("foldedKeys")
  void theKeysOfEmacsAndVimSayItToo(Keymap keymap, String key, boolean removes) {
    openFolded(keymap);
    if (keymap == Keymap.VIM) {
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 0)));
      keys("S-V j j");
    } else {
      selectOverFold();
    }
    keys(key);
    assertEquals(hidden(removes, 2), told());
    assertEquals(removes, !note.text().equals(FOLDED));
    if (keymap == Keymap.VIM) {
      keys("ESC");
    }
    undo();
    assertEquals(FOLDED, note.text());
  }

  @Test
  void aCommandThatChangesWhatIsHiddenShowsIt() {
    open("* a\none\n** b\nhid\n*** c\nden\n** d\n- [ ] x\n** e\nf\n", "", Extent.WHOLE_FILE);
    fold("** b", "** d");
    // The headline only: what it hides is as it was.
    caretAt("** b");
    keys("D-S-k");
    assertFalse(shownLines().contains("hid"));
    keys("M-Down");
    assertFalse(shownLines().contains("hid"));
    assertFalse(shownLines().contains("- [ ] x"));
    // The levels of the entries below change with it.
    keys("C-M-S-Left");
    assertTrue(note.text().contains("\n** c"));
    assertTrue(shownLines().contains("** c"), "it is shown");
    assertFalse(shownLines().contains("- [ ] x"), "the others stay folded");
  }

  /** Keys at random, on a folded text: they lose nothing that undo does not bring back. */
  @ParameterizedTest
  @EnumSource
  void keysAtRandomLeaveTheCaretInSightAndCanBeUndone(Keymap keymap) {
    String text =
        ("* a\r\none "
                + FAMILY
                + "\r\n** b\r\n:D:\r\nhid "
                + ACCENT
                + "\r\n:END:\r\n- [ ] den\r\n"
                + "  - in\r\n*** c\r\n| x | y |\r\n| z |\r\n** d\r\nשלום abc\r\nlast\r\n")
            .repeat(2);
    open(text, keymap(keymap), Extent.WHOLE_FILE);
    List<String> all =
        new ArrayList<>(
            List.of(
                "RET",
                "TAB",
                "S-TAB",
                "Left",
                "Right",
                "Up",
                "Down",
                "S-Left",
                "S-Right",
                "S-Up",
                "S-Down",
                "M-Up",
                "M-Down",
                "M-Left",
                "M-Right",
                "C-M-Left",
                "C-M-Right",
                "C-M-S-Right",
                "M-RET",
                "D-S-u",
                "D-S-h",
                "BACK",
                "DELETE",
                "TAB",
                "Down",
                "Up"));
    all.addAll(
        switch (keymap) {
          case MACOS -> List.of("x", "é", "D-v", "D-x", "D-c");
          case EMACS -> List.of("x", "C-k", "C-y", "C-w", "M-w", "C-o", "C-d", "C-t");
          case VIM -> List.of("d", "y", "p", "P", "o", "O", "x", "J", "v", "V", "i", "ESC", "ESC");
        });
    Random random = new Random(keymap.ordinal());
    for (int round = 0; round < 12; round++) {
      StringBuilder pressed = new StringBuilder();
      for (int i = 0; i < 60; i++) {
        String key = all.get(random.nextInt(all.size()));
        pressed.append(' ').append(key);
        switch (key) {
          case "BACK" -> press(KeyCode.BACK_SPACE, "");
          case "DELETE" -> press(KeyCode.DELETE, "");
          default -> keys(key);
        }
        HeadlessFx.run(() -> {
          TextDocument document = note.control().document();
          TextPoint caret = note.control().selection().caret();
          int row = document.rowOfLine(caret.line());
          assertEquals(caret.line(), document.lineOfRow(row), "hidden caret:" + pressed);
          String line = document.line(caret.line());
          assertEquals(
              caret.column(), Boundaries.snap(line, caret.column()), "in a character:" + pressed);
        });
      }
      String typed = note.text();
      assertFalse(typed.replace("\r\n", "").contains("\n"), "a line feed alone:" + pressed);
      if (keymap == Keymap.VIM) {
        keys("ESC ESC");
      }
      while (NoteWindow.fx(() -> note.control().undo())) {}
      assertEquals(text, note.text(), "undone:" + pressed);
      while (NoteWindow.fx(() -> note.control().redo())) {}
      assertEquals(typed, note.text(), "done again:" + pressed);
      while (NoteWindow.fx(() -> note.control().undo())) {}
    }
    assertFalse(isModified());
    assertArrayEquals(text.getBytes(StandardCharsets.UTF_8), note.bytes());
  }

  // --- Input methods -------------------------------------------------------------

  @Test
  void aCompositionBesideAFoldLeavesWhatIsHiddenAlone() {
    openFolded(Keymap.MACOS);
    caretAt("** b");
    compose("^", "");
    compose("", "ê");
    assertEquals(FOLDED.replace("** b", "** bê"), note.text());
    assertEquals(List.of("* a", "one", "** bê", "** c", "last", ""), shownLines());
    selectOverFold();
    compose("に", "");
    assertEquals(FOLDED.replace("** b", "** bê"), note.text(), "nothing is replaced yet");
    compose("", "");
    assertEquals(FOLDED.replace("** b", "** bê"), note.text());
    save();
    note.assertFile(FOLDED.replace("** b", "** bê"));
  }

  /** Its line breaks are those of the line it goes in; a carriage return alone is one of them. */
  @ParameterizedTest
  @ValueSource(strings = {"unix", "windows", "mixed"})
  void whatIsComposedHasTheLineBreaksOfItsLine(String kind) {
    String file = style("* a\nbc\nde\nf\n", kind);
    for (int line : new int[] {1, 2}) {
      if (note != null) {
        note.close();
      }
      open(file, "", Extent.WHOLE_FILE);
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(line, 1)));
      compose("p", "");
      compose("", "p\r\nq\rr\ns\r");
      String own = NoteWindow.fx(() -> note.control().document().newLineAt(line));
      String old = line == 1 ? "bc" : "de";
      String wanted =
          file.replace(
              old, old.charAt(0) + "p" + own + "q" + own + "r" + own + "s" + own + old.charAt(1));
      assertEquals(visible(wanted), visible(note.text()));
      save();
      assertEquals(visible(wanted), visible(file()));

      // At the end of a line too, a carriage return makes a line and no half of a break.
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 3)));
      compose("", "\r");
      String first = NoteWindow.fx(() -> note.control().document().newLineAt(0));
      String more = wanted.replaceFirst("\\* a", "* a" + first);
      assertEquals(visible(more), visible(note.text()));
      save();
      assertEquals(visible(more), visible(file()));
    }
  }

  @Test
  void aCompositionAtTheEndOfTheText() {
    open("* a\nx", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(note.control().document().end()));
    compose("にほ", "");
    compose("", "日本");
    // A dead key and a letter that takes no accent: both are committed.
    compose("^", "");
    compose("", "^x");
    assertEquals("* a\nx日本^x", note.text());
    save();
    note.assertFile("* a\nx日本^x\n");
  }

  @ParameterizedTest
  @EnumSource
  void escapeEndsTheCompositionAndNothingElse(Keymap keymap) {
    open("* a\nxyz\n", keymap(keymap), Extent.WHOLE_FILE);
    // A selection is not typed over in Vim.
    TextPoint anchor = new TextPoint(1, keymap == Keymap.VIM ? 2 : 0);
    if (keymap == Keymap.VIM) {
      keys("i");
    }
    HeadlessFx.run(() -> note.control().select(anchor, new TextPoint(1, 2)));
    String before = state();
    compose("にほ", "");
    assertTrue(NoteWindow.fx(() -> note.control().isComposing()));
    keys("ESC");
    assertFalse(NoteWindow.fx(() -> note.control().isComposing()));
    assertTrue(note.isEditing());
    assertEquals(before, state());
    compose("", "");
    assertEquals(before, state());
    assertFalse(isModified());
  }

  @Test
  void aSaveAndAReloadDuringACompositionLeaveItOut() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 1)));
    keys("b");
    compose("に", "");
    save();
    note.assertFile("* a\nxb\n");
    assertTrue(NoteWindow.fx(() -> note.control().isComposing()));
    writeOutside("* new\n* a\nxb\n");
    HeadlessFx.waitUntil("text", () -> note.text().equals("* new\n* a\nxb\n"));
    compose("", "日");
    assertEquals("* new\n* a\nxb日|>\n", state());
    save();
    note.assertFile("* new\n* a\nxb日\n");
  }

  @Test
  void aCompositionWhileAQuestionIsOpenIsTyped() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 1)));
    keys("m");
    writeOutside("* a\ntheirs\n");
    assertTrue(asksAboutConflict());
    compose("^", "");
    compose("", "ê");
    assertEquals("* a\nxmê\n", note.text());
    leaveWindow();
    note.assertFile("* a\ntheirs\n");
  }
}
