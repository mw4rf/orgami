package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.DiffView;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DiffRows.TextRow;
import orgami.app.note.Passage;
import orgami.app.note.TextCommand;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;
import orgami.engine.editing.lists.ListCommands;
import orgami.engine.editing.lists.ListCommands.Direction;
import orgami.engine.editing.lists.ListInput;
import orgami.engine.editing.lists.ListResult;
import orgami.engine.editing.structure.EditResult;
import orgami.engine.editing.structure.EditorText;
import orgami.engine.editing.structure.StructureCommands;
import orgami.engine.editing.tables.TableCommand;
import orgami.engine.editing.tables.TableResult;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.ToggleCheckbox.Change;
import orgami.engine.preferences.EditorPreferences.Keymap;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.TextEdit;

/**
 * The commands of the engine under the keys and the menus of the note editor. In the texts, {@code
 * |>} is the caret and {@code <|} the other end of the selection.
 */
@ExtendWith(HeadlessFx.class)
class NoteCommandsTest {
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

  private int undoAll() {
    return NoteWindow.fx(() -> {
      int steps = 0;
      while (note.control().undo()) {
        steps++;
      }
      return steps;
    });
  }

  // --- What the engine does --------------------------------------------------

  private Settings settings() {
    return NoteWindow.fx(() -> note.editor().passage().orElseThrow().file().settings());
  }

  private Preferences preferences() {
    return note.session.stateProperty().get().preferences();
  }

  /** The document has no place between the two characters, so that no edit may begin there. */
  private static boolean cutsLineBreak(String text, int offset) {
    return offset > 0
        && offset < text.length()
        && text.charAt(offset - 1) == '\r'
        && text.charAt(offset) == '\n';
  }

  private static String after(String text, List<TextEdit> edits, int anchor, int caret) {
    StringBuilder changed = new StringBuilder(text);
    for (TextEdit edit : edits) {
      assertFalse(cutsLineBreak(text, edit.start()) || cutsLineBreak(text, edit.end()));
    }
    for (TextEdit edit : edits.reversed()) {
      changed.replace(edit.start(), edit.end(), edit.replacement());
    }
    return marked(changed.toString(), anchor, caret);
  }

  /** The commands by the names of the rows below; what they do to a text of a whole file. */
  private String expected(String command, String marked) {
    return expectedOf(command, marked)
        .orElseThrow(() -> new AssertionError(command + " does not apply"));
  }

  private Optional<String> expectedOf(String command, String marked) {
    String text = plain(marked);
    ListInput list = new ListInput(text, caret(marked), settings(), preferences());
    EditorText file = EditorText.file(text, settings(), preferences());
    var selection = new orgami.engine.editing.structure.Selection(anchor(marked), caret(marked));
    Object result =
        switch (command) {
          case "continue-list" -> ListCommands.continueList(list);
          case "insert-item" -> ListCommands.insertItem(list, false);
          case "insert-checkbox" -> ListCommands.insertItem(list, true);
          case "indent-item" -> ListCommands.indentItem(list);
          case "outdent-item" -> ListCommands.outdentItem(list);
          case "indent-item-tree" -> ListCommands.indentItemTree(list);
          case "outdent-item-tree" -> ListCommands.outdentItemTree(list);
          case "move-item-up" -> ListCommands.moveItemUp(list);
          case "move-item-down" -> ListCommands.moveItemDown(list);
          case "toggle-checkbox" -> ListCommands.toggleCheckbox(list, Change.TOGGLE);
          case "cycle-bullet" -> ListCommands.cycleBullet(list, Direction.NEXT);
          case "toggle-heading" -> StructureCommands.toggleHeading(file, selection);
          case "promote" -> StructureCommands.promote(file, selection);
          case "demote" -> StructureCommands.demote(file, selection);
          case "promote-subtree" -> StructureCommands.promoteSubtree(file, selection);
          case "demote-subtree" -> StructureCommands.demoteSubtree(file, selection);
          case "move-up" -> StructureCommands.moveUp(file, selection);
          case "move-down" -> StructureCommands.moveDown(file, selection);
          case "properties" -> StructureCommands.insertPropertyDrawer(file, selection);
          default ->
              TableCommand.valueOf(command.replace('-', '_').toUpperCase(Locale.ROOT))
                  .run(text, caret(marked), settings());
        };
    return switch (result) {
      case ListResult.Edits(List<TextEdit> edits, int caret) ->
          Optional.of(after(text, edits, caret, caret));
      case TableResult.Edits(List<TextEdit> edits, int caret) ->
          Optional.of(after(text, edits, caret, caret));
      case EditResult.Edits(List<TextEdit> edits, var to) ->
          Optional.of(after(text, edits, to.anchor(), to.caret()));
      default -> Optional.empty();
    };
  }

  private static final String LIST = "* h\n- a\n- b|>\n  - c\n- d\n";
  private static final String NUMBERS = "1. a|> b\n   - x\n2. c\n";
  private static final String BOXES = "* h [/]\n- [ ] a|>\n- [X] b\n";
  private static final String TABLE = "| a | b|> |\n|---+---|\n| ccc | 1 |\n| d | 2 |\n";
  private static final String BODY_ROW = "| a | b |\n|---+---|\n| c|>cc | 1 |\n| d | 2 |\n";
  private static final String TREE = "* a\n** b|>\nt\n*** c\n** d\nu\n";

  /** Name of the engine's command, keys, text. */
  private record Row(String command, String keys, String text) {}

  /** With the arrows to the sides as they are in the map of macOS; {@link #in} has the others. */
  private static final List<Row> EVERYWHERE =
      List.of(
          new Row("move-column-left", "C-M-Left", TABLE),
          new Row("move-column-right", "C-M-Right", BODY_ROW),
          new Row("move-row-up", "M-Up", "| a |\n| b|> |\n"),
          new Row("move-row-down", "M-Down", BODY_ROW),
          new Row("delete-column", "C-M-S-Left", TABLE),
          new Row("insert-column", "C-M-S-Right", TABLE),
          new Row("delete-row", "M-S-Up", BODY_ROW),
          new Row("insert-row", "M-S-Down", BODY_ROW),
          new Row("indent-item", "C-M-Right", LIST),
          new Row("outdent-item", "C-M-Left", "- a\n  - b|>\n"),
          new Row("indent-item-tree", "C-M-S-Right", LIST),
          new Row("outdent-item-tree", "C-M-S-Left", "- a\n  - b|>\n    - c\n"),
          new Row("move-item-up", "M-Up", LIST),
          new Row("move-item-down", "M-Down", LIST),
          new Row("promote", "C-M-Left", TREE),
          new Row("demote", "C-M-Right", TREE),
          new Row("promote", "C-M-Left", "** <|a\n** b|>\n"),
          new Row("promote-subtree", "C-M-S-Left", TREE),
          new Row("demote-subtree", "C-M-S-Right", TREE),
          new Row("move-down", "M-Down", TREE),
          new Row("move-up", "M-Up", "* a\nx\n* b|>\ny\n"),
          new Row("move-down", "M-Down", "one|>\n\ntwo\n"),
          new Row("next-cell", "TAB", TABLE),
          new Row("previous-cell", "S-TAB", TABLE),
          new Row("toggle-checkbox", "D-S-u", BOXES),
          new Row("toggle-heading", "D-S-h", "* a\nline|>\n"));

  private static final List<Row> WHERE_TEXT_IS_TYPED =
      List.of(
          new Row("next-row", "RET", BODY_ROW),
          new Row("continue-list", "RET", LIST),
          new Row("continue-list", "RET", NUMBERS),
          new Row("continue-list", "RET", BOXES),
          new Row("insert-item", "M-RET", BOXES),
          new Row("insert-checkbox", "M-S-RET", LIST),
          new Row("indent-item-tree", "TAB", LIST),
          new Row("outdent-item-tree", "S-TAB", "- a\n  - b|>\n    - c\n"));

  private static final List<Row> EMACS =
      List.of(
          new Row("align", "C-c C-c", TABLE),
          new Row("toggle-checkbox", "C-c C-c", BOXES),
          new Row("toggle-checkbox", "C-c C-x C-b", BOXES),
          new Row("toggle-checkbox", "C-c C-x C-b", "* h|> [/]\n- [ ] a\n- [X] b\n"),
          new Row("toggle-heading", "C-c *", "* a\nline|>\n"),
          new Row("insert-rule", "C-c -", BODY_ROW),
          new Row("cycle-bullet", "C-c -", LIST),
          new Row("insert-rule-and-move", "C-c RET", BODY_ROW));

  private static final List<Row> VIM =
      List.of(
          new Row("demote", "> >", TREE),
          new Row("promote", "< <", TREE),
          new Row("indent-item-tree", "> >", LIST),
          new Row("outdent-item-tree", "< <", "- a\n  - b|>\n    - c\n"));

  /** Emacs and Vim have on Meta what is on Control and Option in the map of macOS. */
  private static String in(Keymap keymap, String keys) {
    return keymap == Keymap.MACOS ? HostKeys.ofOrg(keys) : keys.replace("C-M-", "M-");
  }

  private void check(Keymap keymap, List<Row> written, boolean ownStep) {
    List<Row> rows =
        written.stream()
            .map(row -> new Row(row.command(), in(keymap, row.keys()), row.text()))
            .toList();
    for (Row row : rows) {
      for (String ending : List.of("\n", "\r\n")) {
        String text = row.text().replace("\n", ending);
        String name = keymap + " " + row.keys() + " " + row.command();
        String expected = expected(row.command(), text);
        put(text);
        keys(row.keys());
        assertEquals(expected, state(), name);
        assertEquals("", told(), name);
        if (ownStep && !plain(expected).equals(plain(text))) {
          HeadlessFx.run(() -> note.control().undo());
          assertEquals(text, state(), name + ", undone");
        }
      }
    }
  }

  @ParameterizedTest
  @EnumSource
  void aKeyDoesWhatTheCommandOfTheEngineDoes(Keymap keymap) {
    open("* a\nx\n", keymap(keymap), Extent.WHOLE_FILE);
    check(keymap, EVERYWHERE, true);
    switch (keymap) {
      case MACOS -> check(keymap, WHERE_TEXT_IS_TYPED, true);
      case EMACS -> {
        check(keymap, WHERE_TEXT_IS_TYPED, true);
        check(keymap, EMACS, true);
      }
      case VIM -> {
        check(keymap, VIM, true);
        keys("i");
        // What is typed until Escape is one step in Vim, with the commands in it.
        check(keymap, WHERE_TEXT_IS_TYPED, false);
        check(keymap, EVERYWHERE, false);
      }
    }
  }

  /** Every command of the rows on every text of the rows, from every place. */
  @Test
  void noEditCutsALineBreak() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    List<Row> rows =
        Stream.of(EVERYWHERE, WHERE_TEXT_IS_TYPED, EMACS).flatMap(List::stream).toList();
    int edited = 0;
    for (String text : rows.stream().map(row -> plain(row.text())).distinct().toList()) {
      String returns = text.replace("\n", "\r\n");
      for (int caret = 0; caret <= returns.length(); caret++) {
        String marked = marked(returns, caret, caret);
        for (String command : rows.stream().map(Row::command).distinct().toList()) {
          if (!cutsLineBreak(returns, caret) && expectedOf(command, marked).isPresent()) {
            edited++;
          }
        }
      }
    }
    assertTrue(edited > 1000, "edited " + edited);
  }

  // --- Where a command does not apply ------------------------------------------

  /** Keys, a text, and what the profile makes of it. Those that move are the ones of a Mac. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "MACOS; RET; one|> two; one¶|> two",
        "MACOS; RET; - |>; - ¶|>",
        "MACOS; RET; - <|a|> b; - ¶|> b",
        "MACOS; S-RET; - a|> b; - a¶|> b",
        "MACOS; S-RET; ¦ a|> ¦; ¦ a¶|> ¦",
        "MACOS; TAB; one|>; one\t|>",
        "MACOS; M-Left; one two|>; one |>two",
        "MACOS; M-S-Left; one two|>; one |>two<|",
        "MACOS; M-S-Left; - one <|two|>; - one <|two|>",
        "MACOS; M-S-Up; one two|>; |>one two<|",
        "EMACS; RET; one|> two; one¶|> two",
        "EMACS; M-Right; |>one two; one|> two",
        "EMACS; TAB; one|>; one\t|>",
        "VIM; RET; - a|> b; - a|> b",
        "VIM; TAB; - a|> b; - a|> b",
        "VIM; M-RET; - a|> b; - a|> b",
        "VIM; M-Right; |>one two; one|> two",
        "VIM; i RET; one|> two; one¶|> two",
      })
  void theKeyDoesWhatItDoesElsewhereWhereThereIsNothingToDo(
      Keymap keymap, String keys, String before, String after) {
    open("* a\nx\n", keymap(keymap), Extent.WHOLE_FILE);
    put(before.replace('¦', '|').replace("|>", CARET));
    keys(keymap == Keymap.EMACS ? keys : HostKeys.ofText(keys));
    String expected = after.replace('¦', '|').replace('¶', '\n');
    if (keys.equals("M-S-Left") && before.contains("<|")) {
      // The selection goes on to the word before; the item stays.
      assertEquals(plain(expected), note.text());
    } else {
      assertEquals(expected, state());
    }
    assertEquals("", told());
  }

  /** In the map of macOS, Option and an arrow go by words, whatever the line is. */
  @Test
  void optionAndAnArrowGoByWordsOnAMac() {
    assumeTrue(OperatingSystem.current() == OperatingSystem.MACOS, "the keys of a Mac");
    open("* a\nx\n", keymap(Keymap.MACOS), Extent.WHOLE_FILE);
    for (String line : List.of("* one two¦ three", "- one two¦ three", "| one two¦ | three |")) {
      String at = line.replace("¦", CARET);
      String start = line.replace("two¦", CARET + "two");
      put(at + "\n");
      keys("M-Left");
      assertEquals(start + "\n", state());
      keys("M-Right");
      assertEquals(at + "\n", state());
      keys("M-S-Left");
      assertEquals(line.replace("two¦", CARET + "two" + ANCHOR) + "\n", state());
      put(start + "\n");
      keys("M-S-Right");
      assertEquals(line.replace("two¦", ANCHOR + "two" + CARET) + "\n", state());
      assertEquals("", told());
    }
  }

  private static final List<String> ARROWS =
      List.of(
          "M-Up",
          "M-Down",
          "M-S-Up",
          "M-S-Down",
          "C-M-Left",
          "C-M-Right",
          "C-M-S-Left",
          "C-M-S-Right");

  /** What is selected in a table is no place for its commands: the keys do what they do in text. */
  @ParameterizedTest
  @EnumSource
  void whatIsSelectedInATableIsLeftAlone(Keymap keymap) {
    open("* a\nx\n", keymap(keymap), Extent.WHOLE_FILE);
    String text = "| a | b |\n| c | <|dd|> |\n| e | f |\n";
    for (String key : ARROWS) {
      put(text);
      keys(in(keymap, key));
      assertEquals(plain(text), note.text(), key);
      assertEquals("", told(), key);
    }
    put(text);
    keys("RET");
    assertEquals(keymap == Keymap.VIM ? plain(text) : plain(text).replace("dd", "\n"), note.text());
    // Tab would write over a cell: it goes to the next one, and changes no text.
    if (keymap != Keymap.VIM) {
      put(text);
      keys("TAB");
      assertEquals("| a | b  |\n| c | dd |\n| |>e | f  |\n", state());
      put(text);
      keys("S-TAB");
      assertEquals("| a | b  |\n| |>c | dd |\n| e | f  |\n", state());
    }
  }

  @Test
  void aCommandOfTheMenuIsForThePlaceOfTheCaretWhateverIsSelected() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    String table = "| a | b |\n| <|c | d|>d |\n| e | f |\n";
    for (CommandId id :
        List.of(
            CommandId.INSERT_ROW,
            CommandId.DELETE_ROW,
            CommandId.INSERT_COLUMN,
            CommandId.DELETE_COLUMN,
            CommandId.INSERT_RULE)) {
      put(table);
      note.run(id);
      assertEquals(expected(id.action(), table.replace(ANCHOR, "")), state(), id.action());
    }
    String list = "- [ ] <|a\n- [ ] b|>\n";
    put(list);
    note.run(CommandId.TOGGLE_CHECKBOX);
    assertEquals("- [ ] a\n- [X] b|>\n", state());
  }

  @Test
  void aCommandAskedForByNameSaysThatItDoesNothing() {
    open("* a\nx\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    put("one|>\n");
    keys("C-c -");
    assertEquals(note.messages.text("editor.command.nothing"), told());
    assertEquals("one|>\n", state());
    keys("y");
    assertEquals("", told());
    assertEquals("oney|>\n", state());
  }

  @Test
  void theKeysOfOrgOnAHeadlineLeaveTheBoxes() {
    open("* a\nx\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    put("* h|>\n- [ ] a\n");
    keys("C-c C-c");
    assertEquals("* h|>\n- [ ] a\n", state());
  }

  @Test
  void aSequenceIsShownAndCanBeGivenUp() {
    open("* a\nx\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    put("- a|>\n");
    keys("C-c C-x");
    assertTrue(note.says("C-c C-x"));
    keys("C-g -");
    assertEquals("- a-|>\n", state());
    keys("C-c ESC -");
    assertEquals("- a--|>\n", state());
    // A key that begins nothing ends it, and writes nothing.
    keys("C-c q -");
    assertEquals("- a---|>\n", state());
  }

  @Test
  void aCommandEndsTheSearchOfEmacs() {
    open("* a\nx\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    put("|>- a\n- b\n- c\n");
    keys("C-s b");
    assertFalse(told().isEmpty());
    keys("M-Down");
    assertEquals("", told());
    assertEquals("- a\n- c\n- b|>\n", state());
    keys("x");
    assertEquals("- a\n- c\n- bx|>\n", state());
    // A key that only the commands have.
    put("|>- a\n- b\n");
    keys("C-s b M-RET");
    assertEquals("", told());
    keys("x");
    assertEquals("- a\n- b\n- x|>\n", state());
  }

  @Test
  void aRefusalIsSaidUnderTheTextAndChangesNothing() {
    open("* a\nx\n", keymap(Keymap.MACOS), Extent.WHOLE_FILE);
    put("- a|>\n- b\n");
    keys("C-M-Right");
    assertEquals(note.messages.text("editor.list.first-item-indented"), told());
    assertEquals("- a|>\n- b\n", state());
    put("| a|> |\n| b |\n#+TBLFM: $1=1\n");
    keys("M-S-Up");
    assertEquals(note.messages.text("editor.table.table-with-formulas"), told());
    put("* a|>\n");
    keys("C-M-Left");
    assertEquals(note.messages.text("operation.first-level"), told());
    assertTrue(note.banners().isEmpty());
    assertFalse(NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
  }

  @Test
  void theCycleOfStatesStopsWhereATaskHasToWait() {
    open(
        "* a\nx\n",
        "todo.enforce_dependencies = true\ntodo.enforce_checkbox_dependencies = true\n",
        Extent.WHOLE_FILE);
    for (String[] each :
        new String[][] {
          {"* TODO a|>\n** TODO b\n", "operation.blocked-by-child"},
          {"* TODO a|>\n- [ ] b\n", "operation.blocked-by-checkbox"}
        }) {
      put(each[0]);
      HeadlessFx.run(() -> note.editor().cycleState());
      assertEquals(note.messages.text(each[1]), told());
      assertEquals(each[0], state());
    }
  }

  @Test
  void inAReadOnlyTextTheKeysOnlyMove() {
    note = new NoteWindow(files, "- one two\n* h\n", "");
    assertTrue(note.file.toFile().setWritable(false));
    note.session.refresh();
    TestWorkspace.await(
        note.session, state -> state.content().files().get(note.file).writable().isEmpty());
    openPassage(Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 9)));
    keys("RET " + HostKeys.ofText("M-Left"));
    assertEquals("- one |>two\n* h\n", state());
    assertFalse(note.isEnabled(CommandId.TOGGLE_CHECKBOX));
  }

  // --- Input methods -----------------------------------------------------------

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

  @ParameterizedTest
  @EnumSource
  void whatIsComposedIsNeverInterrupted(Keymap keymap) {
    open("* a\nx\n", keymap(keymap), Extent.WHOLE_FILE);
    put("- [ ] a|>\n- b\n");
    if (keymap == Keymap.VIM) {
      keys("i");
    }
    compose("^", "");
    for (String key : List.of("RET", "TAB", "S-TAB", "M-Down", "M-RET", "D-S-u")) {
      keys(key);
      assertEquals("- [ ] a|>\n- b\n", state(), key);
      assertTrue(NoteWindow.fx(() -> note.control().isComposing()), key);
    }
    compose("", "ê");
    assertEquals("- [ ] aê|>\n- b\n", state());
    keys("RET");
    assertEquals("- [ ] aê\n- [ ] |>\n- b\n", state());
  }

  // --- The parts of a file -----------------------------------------------------

  private static final String FILE =
      """
      #+TODO: OPEN | SHUT
      - x

      para
      * OPEN a [0/1]
      :PROPERTIES:
      :K: v
      :END:
      - one
      - two

      p

      q
      ** OPEN b
      r
      * c
      s
      """;

  /**
   * Extent, keys, the line that has the caret at its end, and the change of the file that is
   * expected: text before and after, or a message.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "SECTION; M-Down; - one; - one¶- two¶; - two¶- one¶",
        "SECTION; M-Down; p; p¶¶q¶; q¶¶p¶",
        "SECTION; M-Up; - one; !editor.list.no-item-above;",
        "SECTION; D-S-k; p; !edit.outside-text;",
        "SECTION; D-S-h; p; !edit.leaves-entry;",
        "SUBTREE; M-Down; - one; - one¶- two¶; - two¶- one¶",
        "SUBTREE; M-Down; p; p¶¶q¶; q¶¶p¶",
        "SUBTREE; D-S-k; p; !edit.outside-text;",
        "SUBTREE; D-S-k; - one; !edit.outside-text;",
        "SUBTREE; D-S-k; ** OPEN b; !edit.outside-text;",
        "SUBTREE; D-S-h; q; q¶; ** q¶",
        "SUBTREE; C-M-Right; ** OPEN b; ** OPEN b¶; *** OPEN b¶",
        "SUBTREE; C-M-Left; ** OPEN b; !edit.leaves-entry;",
        "SUBTREE; M-Up; ** OPEN b; !operation.no-sibling-to-pass;",
        "BEFORE_FIRST_HEADLINE; RET; - x; - x¶; - x¶- ¶",
        "BEFORE_FIRST_HEADLINE; M-Up; para; - x¶¶para¶; para¶¶- x¶",
        "WHOLE_FILE; M-Down; * OPEN a [0/1]; !;",
        "WHOLE_FILE; D-S-k; * OPEN a [0/1]; * OPEN a; * SHUT a",
        "WHOLE_FILE; M-Up; para; - x¶¶para¶; para¶¶- x¶",
      })
  void eachPartOfAFileIsGivenToTheCommandsAsItIs(
      Extent extent, String keys, String line, String before, String after) {
    for (boolean mark : List.of(false, true)) {
      for (String ending : List.of("\n", "\r\n")) {
        String file = (mark ? "\uFEFF" : "") + FILE.replace("\n", ending);
        String name = extent + " " + keys + " " + line + " " + mark + ending.length();
        if (note != null) {
          note.close();
        }
        open(file, "", extent);
        String loaded = note.text();
        HeadlessFx.run(() -> {
          TextDocument document = note.control().document();
          int at =
              IntStream.range(0, document.lineCount())
                  .filter(i -> document.line(i).equals(line))
                  .findFirst()
                  .orElseThrow();
          note.control().moveTo(document.endOf(at));
        });
        keys(keys);
        if (before.startsWith("!") && before.length() > 1) {
          assertEquals(note.messages.text(before.substring(1)), told(), name);
          assertEquals(loaded, note.text(), name);
          assertEquals(
              line, NoteWindow.fx(this::lineOfCaret), () -> name + ", the caret has not moved");
          assertEquals(0, undoAll(), name);
          continue;
        }
        assertEquals("", told(), name);
        assertNotEquals(loaded, note.text(), name);
        String changed = note.text();
        note.run(CommandId.SAVE);
        note.awaitSaved();
        assertEquals(changed, note.text(), name);
        if (after == null) {
          // Two entries change places.
          assertTrue(files.read(note.file).endsWith("r" + ending), name);
        } else {
          String expected = file.replace(before.replace("¶", ending), after.replace("¶", ending));
          assertNotEquals(file, expected, name);
          note.assertFile(expected);
        }
      }
    }
  }

  /** The byte order mark is before the text of the editor, and is no text of the file. */
  @ParameterizedTest
  @ValueSource(strings = {"insert-properties", "insert-drawer", "toggle-heading"})
  void aByteOrderMarkChangesNothing(String command) {
    CommandId id = CommandId.valueOf(command.replace('-', '_').toUpperCase(Locale.ROOT));
    List<String> after = new ArrayList<>();
    for (String mark : List.of("", "\uFEFF")) {
      if (note != null) {
        note.close();
      }
      open(mark + "one\ntwo\n* a\nx\n", "", Extent.BEFORE_FIRST_HEADLINE);
      HeadlessFx.run(() -> note.control().moveTo(TextPoint.START));
      note.run(id);
      if (id == CommandId.INSERT_DRAWER) {
        TextField name = (TextField) find(".sheet .text-field").orElseThrow();
        HeadlessFx.run(() -> name.setText("NOTES"));
        pressButton("editor.drawer.insert");
      }
      after.add(state() + told());
    }
    assertEquals(after.getFirst(), after.getLast());
    assertEquals(id != CommandId.TOGGLE_HEADING, note.text().contains(":END:"), after.toString());
  }

  /** What would belong to the headline once it is saved cannot be written from here. */
  @ParameterizedTest
  @EnumSource(names = {"SECTION", "SUBTREE"})
  void aDrawerOfPropertiesIsNotPutWhereItCouldNotBeSaved(Extent extent) {
    open("* a\nx\n", "", extent);
    HeadlessFx.run(() -> note.control().moveTo(TextPoint.START));
    note.run(CommandId.INSERT_PROPERTIES);
    assertEquals(
        note.messages.text(
            extent == Extent.SECTION ? "edit.leaves-entry" : "operation.body-read-as-metadata"),
        told());
    assertEquals("|>x\n", state());
    assertEquals(0, undoAll());
  }

  /** The headline that is not shown is the last line of the file and has no line break. */
  @ParameterizedTest
  @ValueSource(strings = {"\n", "\r\n"})
  void theTextOfAnEntryThatEndsTheFileWithoutALineBreakIsBelowIt(String ending) {
    open("x" + ending + "* a", "", Extent.SUBTREE);
    openPassageOf(0);
    put("one|>");
    keys("D-S-h");
    assertEquals("** one|>", state());
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile("x" + ending + "* a" + ending + "** one" + ending);
  }

  private void openPassageOf(int entry) {
    FileOutline outline = note.session.stateProperty().get().content().outline(note.file).get();
    HeadlessFx.run(() ->
        note.workbench.edit(Passage.subtree(new SelectedEntry(outline.entries().get(entry)))));
    HeadlessFx.awaitLayout(note.scene);
  }

  @Test
  void aKeywordLineThatIsTypedCountsOnceItIsSaved() {
    open("#+TODO: OPEN | SHUT\n* OPEN a\n", "", Extent.WHOLE_FILE);
    note.replace("OPEN | SHUT", "OPEN HELD | SHUT");
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 3)));
    keys("D-S-k");
    assertTrue(note.text().contains("* SHUT a"));
    HeadlessFx.run(() -> note.control().undo());
    note.run(CommandId.SAVE);
    note.awaitSaved();
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 3)));
    keys("D-S-k");
    assertTrue(note.text().contains("* HELD a"), note.text());
  }

  // --- Folds -------------------------------------------------------------------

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

  @Test
  void whatIsFoldedStaysFolded() {
    open(
        """
        * a
        - one
          :NOTE:
          n
          :END:
        - two
        ** b
        :D:
        x
        :END:
        ** c
        y
        * d
        z
        """,
        "",
        Extent.WHOLE_FILE);
    fold("** b", "** c", "* d");
    List<String> folded = List.of("* a", "- one", "  :NOTE:", "- two", "** b", "** c", "* d", "");
    assertEquals(folded, shownLines());
    // Above the folds, a line more.
    caretAt("- two");
    keys("RET");
    assertEquals(
        List.of("* a", "- one", "  :NOTE:", "- two", "- ", "** b", "** c", "* d", ""),
        shownLines());
    HeadlessFx.run(() -> note.control().undo());
    assertEquals(folded, shownLines());
    // The item goes with its drawer.
    caretAt("- one");
    keys("M-Down");
    assertEquals(
        List.of("* a", "- two", "- one", "  :NOTE:", "** b", "** c", "* d", ""), shownLines());
    // Entries change places, folded.
    caretAt("** b");
    keys("M-Down");
    assertEquals(
        List.of("* a", "- two", "- one", "  :NOTE:", "** c", "** b", "* d", ""), shownLines());
    // The level of what is folded changes, and of what it hides.
    caretAt("* d");
    keys("C-M-Right");
    assertEquals(
        List.of("* a", "- two", "- one", "  :NOTE:", "** c", "** b", "** d", ""), shownLines());
    keys("M-Up");
    assertEquals(
        List.of("* a", "- two", "- one", "  :NOTE:", "** c", "** d", "** b", ""), shownLines());
    assertEquals("** d", NoteWindow.fx(() -> lineOfCaret()));
  }

  private String lineOfCaret() {
    EditorControl control = note.control();
    return control.document().line(control.selection().caret().line());
  }

  // --- Preferences -------------------------------------------------------------

  @Test
  void theKeyMapFollowsThePreferenceWhileTheEditorIsOpen() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    put("- a\n- b|>\n");
    assertFalse(note.says("Normal"));
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 3)));
    HeadlessFx.run(() -> note.control().type("c"));
    changePreferences("[editor]\nkeymap = \"vim\"");
    HeadlessFx.waitUntil("vim", () -> note.says("Normal"));
    keys("> >");
    assertEquals("- a\n  - bc|>\n", state());
    changePreferences("[editor]\nkeymap = \"emacs\"\n[format]\nlist_indent_offset = 2");
    HeadlessFx.waitUntil("emacs", () -> !note.says("Normal"));
    keys("C-c -");
    // The offset is two more than the bullet needs.
    assertEquals("- a\n    + bc|>\n", state());
    keys("M-Left M-Right");
    assertEquals("- a\n    - bc|>\n", state());
    HeadlessFx.run(() -> note.control().undo());
    HeadlessFx.run(() -> note.control().undo());
    changePreferences("[editor]\nkeymap = \"macos\"");
    TestWorkspace.await(
        note.session, state -> state.preferences().editor().keymap() == Keymap.MACOS);
    keys("C-c -");
    assertTrue(state().endsWith("bc-|>\n"), state());
  }

  private void changePreferences(String settings) {
    String old = files.read(files.preferencesFile());
    files.preferences(settings + "\n" + old.substring(old.indexOf("[workspace]")));
    note.session.refresh();
  }

  // --- What is asked -------------------------------------------------------------

  private Optional<Node> find(String style) {
    return NoteWindow.fx(() -> Optional.ofNullable(note.scene.lookup(style)));
  }

  private void pressButton(String key) {
    Button button = note.button(key).orElseThrow();
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(note.scene);
  }

  @Test
  void aStateThatWantsANoteAsksForIt() {
    open("#+TODO: OPEN | SHUT(s@)\n* OPEN a\nx\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 8)));
    keys("D-S-k");
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(note.text().contains("* OPEN a"));
    TextArea field = (TextArea) find(".sheet .text-area").orElseThrow();
    HeadlessFx.run(() -> field.setText("why"));
    pressButton("note.save");
    assertEquals(
        "#+TODO: OPEN | SHUT(s@)\n* SHUT a\n"
            + "- State \"SHUT\"       from \"OPEN\"       [2026-12-02 Wed 09:30] \\\\\n  why\nx\n",
        note.text());
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
    assertEquals(1, undoAll());
    keys("D-S-k");
    HeadlessFx.awaitLayout(note.scene);
    pressButton("note.cancel");
    assertTrue(note.text().contains("* OPEN a"));
  }

  @Test
  void anAnswerThatComesOnceAnotherTextIsOpenChangesNothing() {
    open("#+TODO: OPEN | SHUT(s@)\n* OPEN a\nx\n* OPEN b\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 8)));
    keys("D-S-k");
    HeadlessFx.awaitLayout(note.scene);
    String text = note.text();
    HeadlessFx.run(() ->
        note.editor()
            .open(note.editor().passage().orElseThrow(), note.session.stateProperty().get()));
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(3, 8)));
    pressButton("note.save");
    assertEquals(text, note.text());
  }

  @Test
  void inASetOfTypesTheSecondTimeGoesToTheNextOne() {
    open("#+TYP_TODO: Ann Bob | DONE\n* x\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 3)));
    keys("D-S-k");
    assertTrue(note.text().endsWith("* Ann x\n"), note.text());
    keys("D-S-k");
    assertTrue(note.text().endsWith("* Bob x\n"), note.text());
    // Not the second time any more once the caret has been elsewhere.
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 5)));
    keys("D-S-k");
    assertTrue(note.text().endsWith("* DONE x\n"), note.text());
  }

  @Test
  void aDateIsAskedForAndTakesThePlaceOfTheOneThatIsThere() {
    open("* a\nx\n", keymap(Keymap.EMACS), Extent.WHOLE_FILE);
    put("at |>.\n");
    keys("C-c .");
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(find(".date-popover").isPresent());
    pressButton("popover.date.set");
    String today = files.today.toString();
    assertTrue(note.text().startsWith("at <" + today), note.text());
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
    put("at <2024-02-2|>9 Thu 10:00 +1w>.\n");
    keys("C-c !");
    HeadlessFx.awaitLayout(note.scene);
    pressButton("popover.date.set");
    assertEquals("at [2024-02-29 Thu 10:00 +1w|>].\n", state());
    assertEquals(2 + 2, undoAll());
  }

  @Test
  void theNameOfADrawerIsAskedFor() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    put("a\n|>b\n");
    note.run(CommandId.INSERT_DRAWER);
    TextField name = (TextField) find(".sheet .text-field").orElseThrow();
    HeadlessFx.run(() -> name.setText("END"));
    pressButton("editor.drawer.insert");
    assertEquals(note.messages.text("editor.drawer.invalid"), told());
    note.run(CommandId.INSERT_DRAWER);
    TextField again = (TextField) find(".sheet .text-field").orElseThrow();
    HeadlessFx.run(() -> again.setText("NOTES"));
    pressButton("editor.drawer.insert");
    assertEquals("a\n:NOTES:\n|>\n:END:\nb\n", state());
  }

  // --- The text and its file -----------------------------------------------------

  private static final String CONFLICT = "note-editor.conflict.title";

  private void changeOutside(String text) {
    files.write(note.file, text.getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, note.file);
  }

  @ParameterizedTest
  @EnumSource
  void whileTheUserIsAskedWhichTextStaysNoCommandChangesIt(Keymap keymap) {
    open("* a\nx\n", keymap(keymap), Extent.SUBTREE);
    String text = "- [ ] a|>\n- b\n| c |\n";
    put(text);
    changeOutside("* a\ny\n");
    note.awaitSaid(CONFLICT);
    String choose = note.messages.text("editor.command.choice");
    if (keymap == Keymap.VIM) {
      keys("i");
    }
    for (String key : List.of("RET", "M-RET", "TAB", "M-Down", "D-S-u", "D-S-h", "D-;")) {
      keys(key);
      assertEquals(choose, told(), key);
      assertEquals(text, state(), key);
    }
    assertTrue(find(".date-popover").isEmpty());
    note.run(CommandId.INSERT_DRAWER);
    assertEquals(choose, told());
    assertFalse(NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
    assertTrue(find(".sheet .text-field").isEmpty());
    click(0, 3);
    assertEquals(text, state());
    // What is typed is the user's own text, and Shift-Enter is typing.
    keys("S-RET");
    assertEquals("- [ ] a\n|>\n- b\n| c |\n", state());
    assertTrue(note.says(note.messages.text(CONFLICT)));
    HeadlessFx.run(() -> note.control().undo());
    // Once the file is as before, the commands are back.
    changeOutside("* a\nx\n");
    HeadlessFx.waitUntil("no conflict", () -> !note.says(note.messages.text(CONFLICT)));
    keys("M-Down");
    assertEquals("- b\n- [ ] a|>\n| c |\n", state());
  }

  /** Every way to a command, while the user is asked which text stays. */
  private void assertHeldBack(String text) {
    HeadlessFx.run(() -> {
      note.editor().run(TextCommand.DOWN);
      note.editor().run(TextCommand.TOGGLE_CHECKBOX);
      note.editor().cycleState();
      note.editor().insertTimestamp(true);
      note.editor().insertDrawer();
    });
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(plain(text), note.text());
    assertTrue(find(".date-popover").isEmpty());
    assertFalse(NoteWindow.fx(() -> note.window.sheets().openProperty().get()));
  }

  @Test
  void noCommandChangesATextThatIsCompared() {
    open("* a\nx\n", "", Extent.SUBTREE);
    String text = "- [ ] a|>\n- b\n";
    put(text);
    changeOutside("* a\ny\n");
    note.awaitSaid(CONFLICT);
    note.press("note-editor.conflict.compare");
    DiffView view = (DiffView) find(".note-comparison .diff-view").orElseThrow();
    assertTrue(NoteWindow.fx(() -> format().stream().allMatch(MenuItem::isDisable)));
    assertHeldBack(text);
    // The keys that reach the two sides are not for the text.
    HeadlessFx.run(view::requestFocus);
    HeadlessFx.type(KeyCode.ENTER, KeyCode.TAB);
    HeadlessFx.typeShortcut(KeyCode.SEMICOLON);
    assertEquals(plain(text), note.text());
    // Escape is to leave the page, which asks; the conflict stays with the text.
    HeadlessFx.run(view::requestFocus);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("question", () -> note.button("note-editor.leave.keep").isPresent());
    note.press("note-editor.leave.keep");
    HeadlessFx.waitUntil("no sheet", () -> !note.window.sheets().openProperty().get());
    assertHeldBack(text);
    note.press("note-editor.conflict.edit");
    keys("M-Down");
    assertEquals(note.messages.text("editor.command.choice"), told());
    assertEquals(text, state());
    note.press("note-editor.conflict.discard");
    assertEquals("y\n", note.text());
    note.run(CommandId.TOGGLE_HEADING);
    assertEquals("** y\n", note.text());
  }

  @Test
  void aCommandUnderADryRunIsShownByTheSaveAndNotWritten() {
    String file = "* a\n- b\n- c\n";
    open(file, "[safety]\ndry_run = true\n", Extent.SUBTREE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(0, 3)));
    keys("M-Down");
    assertEquals("- c\n- b|>\n", state());
    note.run(CommandId.SAVE);
    HeadlessFx.waitUntil("changes", () -> find(".wide-sheet").isPresent());
    HeadlessFx.awaitLayout(note.scene);
    ChangeSheet sheet = (ChangeSheet) find(".wide-sheet").orElseThrow();
    List<String> lines =
        NoteWindow.fx(() ->
            sheet.diff().rows().rows().stream()
                .filter(TextRow.class::isInstance)
                .map(TextRow.class::cast)
                .filter(line -> line.kind() != LineDiff.Kind.KEPT)
                .map(line -> (line.kind() == LineDiff.Kind.ADDED ? "+" : "-") + line.text())
                .toList());
    assertEquals(2, lines.size());
    assertEquals(lines.getFirst().substring(1), lines.getLast().substring(1));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("no sheet", () -> !note.window.sheets().openProperty().get());
    note.assertFile(file);
    assertEquals("- c\n- b|>\n", state());
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
    // It is the text that the next command goes on from.
    keys("M-Up");
    assertEquals("- b|>\n- c\n", state());
    assertFalse(NoteWindow.fx(() -> note.editor().isModified()));
  }

  @Test
  void aCommandAfterTheRestorationOfAnotherTextIsHeldBack() {
    open("* a\nx\n", "", Extent.SUBTREE);
    put("- b\n- c|>\n");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    String text = "- b1|>\n- c\n";
    put(text);
    note.run(CommandId.SHOW_BACKUPS);
    HeadlessFx.waitUntil(
        "compared",
        () -> note.button("backups.restore").filter(button -> !button.isDisabled()).isPresent());
    note.press("backups.restore");
    note.awaitSaid(CONFLICT);
    note.assertFile("* a\nx\n");
    HeadlessFx.waitUntil("no sheet", () -> !note.window.sheets().openProperty().get());
    keys("M-Down");
    assertEquals(note.messages.text("editor.command.choice"), told());
    assertHeldBack(text);
    note.assertFile("* a\nx\n");
  }

  @Test
  void noCommandChangesATextWhoseEntryIsGone() {
    open("* a\nx\n* b\n", "", Extent.SUBTREE);
    put("- a|>\n- b\n");
    changeOutside("* b\n");
    note.awaitSaid("note-editor.gone.title");
    keys("M-Down");
    assertEquals(note.messages.text("editor.command.choice"), told());
    assertEquals("- a|>\n- b\n", state());
  }

  @Test
  void anAnswerIsNotForATextThatHasChangedMeanwhile() {
    open("#+TODO: OPEN | SHUT(s@)\n* OPEN a\nx\n", "", Extent.WHOLE_FILE);
    HeadlessFx.run(() -> note.control().moveTo(new TextPoint(1, 8)));
    keys("D-S-k");
    HeadlessFx.awaitLayout(note.scene);
    // Nothing is typed, so that the editor takes the text of the file.
    String now = "#+TODO: OPEN | SHUT(s@)\n* OPEN a\ny\n";
    changeOutside(now);
    HeadlessFx.waitUntil("text", () -> note.text().equals(now));
    pressButton("note.save");
    assertEquals(now, note.text());
    assertEquals(note.messages.text("editor.command.changed"), told());
  }

  @Test
  void aCommandDuringASaveIsKeptAndSavedByTheNextOne() {
    open("* a\n- b\n- c\n", "", Extent.SUBTREE);
    put("- b1|>\n- c\n");
    NoteWindow.fx(() -> {
      note.workbench.notes().save();
      assertTrue(note.workbench.notes().isBusy());
      keys("M-Down");
      return true;
    });
    assertEquals("- c\n- b1|>\n", state());
    HeadlessFx.waitUntil("saved", () -> !note.workbench.notes().isBusy());
    note.assertFile("* a\n- b1\n- c\n");
    files.refresh(note.session, note.file);
    assertEquals("- c\n- b1|>\n", state());
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
    assertFalse(note.says(note.messages.text(CONFLICT)));
    note.run(CommandId.SAVE);
    note.awaitSaved();
    note.assertFile("* a\n- c\n- b1\n");
  }

  // --- The menu --------------------------------------------------------------

  private List<MenuItem> format() {
    return NoteWindow.fx(() ->
        NoteWindow.all(note.scene.getRoot())
            .filter(MenuBar.class::isInstance)
            .flatMap(bar -> ((MenuBar) bar).getMenus().stream())
            .filter(menu -> menu.getText().equals(note.messages.text("menu.format")))
            .flatMap(menu -> menu.getItems().stream())
            .filter(item -> item.getText() != null)
            .toList());
  }

  @Test
  void theMenuIsThereWhileTheTextHasTheKeyboard() {
    note = new NoteWindow(files, "* a\n| x | y |\n", "");
    assertTrue(NoteWindow.fx(() -> format().stream().allMatch(MenuItem::isDisable)));
    openPassage(Extent.SECTION);
    assertEquals(13, format().size());
    assertTrue(NoteWindow.fx(() -> format().stream().noneMatch(MenuItem::isDisable)));
    put("| x | y|> |\n");
    for (var step :
        List.of(
            List.of("delete-column", "| x|> |\n"),
            List.of("insert-row", "|   |\n| x |\n"),
            List.of("insert-rule", "|   |\n|---|\n| x |\n"))) {
      HeadlessFx.run(
          format().stream()
                  .filter(item ->
                      item.getText().equals(note.messages.text("command." + step.getFirst())))
                  .findFirst()
                  .orElseThrow()
              ::fire);
      assertEquals(step.getLast().replace("|>", ""), note.text());
    }
    HeadlessFx.run(() -> note.scene.getRoot().requestFocus());
    assertTrue(NoteWindow.fx(() -> format().stream().allMatch(MenuItem::isDisable)));
  }

  @Test
  void thePaletteRunsACommandInTheTextItWasOpenedFrom() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    put("| x|> |\n");
    HeadlessFx.typeShortcut(KeyCode.K);
    HeadlessFx.awaitLayout(note.scene);
    TextField field = (TextField) find(".palette-field").orElseThrow();
    HeadlessFx.run(() -> field.setText(note.messages.text("command.insert-rule")));
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals("| x |\n|---|\n", note.text());
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
  }

  // --- The mouse ----------------------------------------------------------------

  private void click(int line, int column) {
    EditorControl control = note.control();
    Selection before = NoteWindow.fx(control::selection);
    HeadlessFx.run(() -> control.moveTo(new TextPoint(line, column)));
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(() -> {
      Node caret = control.caretPlace();
      Point2D place =
          caret.localToScene(
              caret.getLayoutBounds().getCenterX(), caret.getLayoutBounds().getCenterY());
      control.select(before.anchor(), before.caret());
      for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
        control.fireEvent(
            new MouseEvent(
                type,
                place.getX(),
                place.getY(),
                place.getX(),
                place.getY(),
                MouseButton.PRIMARY,
                1,
                false,
                false,
                false,
                false,
                type == MouseEvent.MOUSE_PRESSED,
                false,
                false,
                false,
                false,
                true,
                new PickResult(control, place.getX(), place.getY())));
      }
    });
  }

  @Test
  void aClickOnABoxChecksItAndLeavesTheCaret() {
    open("* a\nx\n", "", Extent.WHOLE_FILE);
    String text = "- [-] a [1/2]\n  - [ ] b\n  - [X] c\n\nte|>xt\n";
    put(text);
    click(1, 5);
    assertEquals("- [X] a [2/2]\n  - [X] b\n  - [X] c\n\nte|>xt\n", state());
    HeadlessFx.run(() -> note.control().undo());
    assertEquals(text, state());
    // Beside the box, the caret goes there.
    click(1, 7);
    assertEquals("- [-] a [1/2]\n  - [ ]|> b\n  - [X] c\n\ntext\n", state());
    // What only looks like one is text.
    put("a [ ] b|>\n");
    click(0, 3);
    assertEquals("a [|> ] b\n", state());
  }

  // --- Time ----------------------------------------------------------------------

  /** A long text and the key to press in the middle of it. */
  private void measure(String name, String text, int line, String key, Extent extent) {
    double[] times = new double[11];
    put(CARET + text);
    if (note.editor().passage().orElseThrow().extent() != extent) {
      throw new AssertionError();
    }
    for (int i = 0; i < times.length; i++) {
      HeadlessFx.run(() -> note.control().moveTo(new TextPoint(line, 9)));
      HeadlessFx.awaitLayout(note.scene);
      long revision = NoteWindow.fx(() -> note.control().document().revision());
      times[i] =
          NoteWindow.fx(() -> {
            long start = System.nanoTime();
            keys(key);
            note.control().layout();
            note.control().caretPlace();
            return (System.nanoTime() - start) / 1e6;
          });
      HeadlessFx.run(() -> {
        if (note.control().document().revision() != revision) {
          note.control().undo();
        }
      });
    }
    double[] sorted = Arrays.copyOfRange(times, 4, times.length);
    Arrays.sort(sorted);
    System.out.printf(
        Locale.ROOT,
        "MEASURE %s, %s, %s: median %.1f ms, longest %.1f ms%n",
        extent,
        name,
        key,
        sorted[sorted.length / 2],
        sorted[sorted.length - 1]);
    // Far above what is expected, for a busy machine.
    assertTrue(sorted[sorted.length / 2] < 5000, name + " " + key);
  }

  private static String numbered(int count, String line) {
    return IntStream.rangeClosed(1, count)
        .mapToObj(i -> String.format(Locale.ROOT, line, i))
        .collect(Collectors.joining());
  }

  @Test
  void aCommandInALongTextIsQuick() {
    Extent extent = Extent.SUBTREE;
    int lines = 10_000;
    String list = numbered(lines, "- [ ] item of the list %d\n");
    String numbers = numbered(lines, "%d. item of the list\n");
    String table = numbered(lines, "| one | %05d | three |\n");
    String entries = numbered(lines / 2, "** entry %d\nSome text of it.\n");
    String plain = numbered(lines, "Line %d of some words, and *more* of them.\n");
    open("* a\nx\n", "", extent);
    int middle = lines / 2;
    for (String key : List.of("RET", "TAB", "M-Down", "D-S-u")) {
      measure("list", list, middle, key, extent);
    }
    measure("list of 1,000", numbered(1000, "- [ ] item %d\n"), 500, "RET", extent);
    measure("list of 3,000", numbered(3000, "- [ ] item %d\n"), 1500, "RET", extent);
    for (String key : List.of("RET", "M-Down")) {
      measure("numbered list", numbers, middle, key, extent);
    }
    for (String key : List.of("RET", "TAB", "M-Down", "C-M-Right")) {
      measure("table", table, middle, key, extent);
    }
    for (String key : List.of("RET", "C-M-Right", "M-Down", "D-S-k")) {
      measure("entries", entries, middle, key, extent);
    }
    for (String key : List.of("RET", "TAB", "C-M-Left", "C-M-S-Left", "S-RET")) {
      measure("plain text", plain, middle, key, extent);
    }
  }

  // --- Words -------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theMenuHasItsNamesInBothLanguages(Language language) {
    note = new NoteWindow(files, "* a\nx\n".getBytes(StandardCharsets.UTF_8), "", language);
    Set<String> names =
        NoteWindow.fx(() -> format().stream().map(MenuItem::getText).collect(Collectors.toSet()));
    assertEquals(13, names.size());
  }
}
