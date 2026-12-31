package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import javafx.event.EventType;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.keys.KeyMode;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.note.LinkSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** The list under a link that is typed, in the text as it is in the file. */
@ExtendWith(HeadlessFx.class)
class CompletionTest {
  private static final String NOTES = "[notes]\nroots = [\"notes\"]\n";
  private static final String SHELVES =
      """
      #+title: Shelves
      * Oak
      :PROPERTIES:
      :ID: oak-1
      :END:
      Strong wood.
      ** Acorn
      * Pine
      """;

  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000001");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path shelves;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    shelves = files.write("notes/shelves.org", SHELVES);
    files.write("notes/herons.org", "#+title: Herons\n");
  }

  @AfterEach
  void close() {
    closeWindow();
    files.close();
  }

  private void closeWindow() {
    if (note != null) {
      HeadlessFx.run(() -> note.editor().open(note.editor().passage().orElseThrow(), state()));
      note.close();
      note = null;
    }
  }

  private orgami.app.session.SessionState state() {
    return note.session.stateProperty().get();
  }

  /** Opens a whole file in the editor; the last bar is the place of the caret. */
  private void open(String marked, String settings) {
    int caret = marked.lastIndexOf('|');
    String text = marked.substring(0, caret) + marked.substring(caret + 1);
    note = new NoteWindow(files, text, settings + NOTES);
    HeadlessFx.run(() -> {
      note.workbench.links().setIdentifiers(() -> NEW);
      note.workbench.edit(Passage.wholeFile(state().content().outline(note.file).orElseThrow()));
    });
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(() -> note.editor().moveTo(caret));
    HeadlessFx.run(note.editor()::requestFocus);
  }

  @SuppressWarnings("unchecked")
  private ListView<Suggestion> list() {
    return (ListView<Suggestion>) note.scene.getRoot().lookup(".completion-rows");
  }

  private boolean isOpen() {
    return NoteWindow.fx(() -> list() != null);
  }

  private List<String> labels() {
    return NoteWindow.fx(() ->
        list() == null ? List.of() : list().getItems().stream().map(Suggestion::label).toList());
  }

  private void awaitLabels(String... labels) {
    HeadlessFx.waitUntil("list", () -> labels().equals(List.of(labels)));
  }

  /** Waits until everything that a key has caused is done. */
  private void settle() {
    for (int i = 0; i < 3; i++) {
      HeadlessFx.awaitLayout(note.scene);
    }
  }

  private void key(KeyCode code, String character) {
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code);
      fire(KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED);
    });
  }

  private void fire(EventType<KeyEvent> type, String character, KeyCode code) {
    note.control().fireEvent(new KeyEvent(type, character, "", code, false, false, false, false));
  }

  private void enter() {
    key(KeyCode.ENTER, "\r");
  }

  private void escape() {
    key(KeyCode.ESCAPE, "\u001b");
  }

  private void awaitText(String expected) {
    HeadlessFx.waitUntil("text", () -> note.text().equals(expected));
  }

  /** What a command of the menu writes for the same choice. */
  private String written(CommandId command, String typed, String marked, String settings) {
    files.write("notes/shelves.org", SHELVES);
    open(marked, settings);
    String before = note.text();
    note.run(command);
    HeadlessFx.waitUntil(
        "sheet", () -> note.scene.getRoot().lookup(".link-sheet") instanceof LinkSheet);
    LinkSheet sheet = NoteWindow.fx(() -> (LinkSheet) note.scene.getRoot().lookup(".link-sheet"));
    HeadlessFx.run(() -> sheet.field().setText(typed));
    HeadlessFx.waitUntil("places", () -> !sheet.isSearching());
    HeadlessFx.run(() ->
        sheet
            .field()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false)));
    HeadlessFx.waitUntil("link", () -> !note.text().equals(before) && note.text().contains("[["));
    String text = note.text() + "\n--\n" + files.read(shelves);
    closeWindow();
    return text;
  }

  // --- What is written -------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"See |.\n", "* One\nSee |\n", "- See | there\n"})
  void aNoteIsWrittenAsByItsCommand(String marked) {
    for (String settings :
        List.of("[ids]\nlink_with_id = false\n", "[ids]\nlink_with_id = true\n")) {
      String expected = written(CommandId.LINK_TO_NOTE, "shel", marked, settings);
      files.write("notes/shelves.org", SHELVES);
      open(marked, settings);
      String before = note.text();
      note.typeKeys("[[shel");
      awaitLabels("Shelves");
      enter();
      HeadlessFx.waitUntil("link", () -> note.text().contains("]["));
      assertEquals(expected, note.text() + "\n--\n" + files.read(shelves));
      assertFalse(isOpen());
      assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
      // The link is one step; what was typed comes back.
      HeadlessFx.run(note.editor()::undo);
      assertTrue(note.text().contains("[[shel"));
      HeadlessFx.run(note.editor()::undo);
      HeadlessFx.run(note.editor()::undo);
      HeadlessFx.run(note.editor()::undo);
      assertEquals(before, note.text());
      closeWindow();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"*pine", "*oak", "*acorn"})
  void aHeadingIsWrittenAsByItsCommand(String typed) {
    for (String settings :
        List.of("[ids]\nlink_with_id = false\n", "[ids]\nlink_with_id = true\n")) {
      String expected = written(CommandId.INSERT_LINK, typed, "* One\nSee |.\n", settings);
      files.write("notes/shelves.org", SHELVES);
      open("* One\nSee |.\n", settings);
      note.typeKeys("[[" + typed);
      HeadlessFx.waitUntil("list", () -> labels().size() == 1);
      key(KeyCode.TAB, "\t");
      HeadlessFx.waitUntil("link", () -> note.text().contains("]["));
      assertEquals(expected, note.text() + "\n--\n" + files.read(shelves));
      closeWindow();
    }
  }

  @Test
  void aHeadingOfTheSameFileGetsItsIdentifierAsByTheCommand() {
    String settings = "[ids]\nlink_with_id = true\n";
    open("* Two\nHere.\n* One\nSee |.\n", settings);
    note.typeKeys("[[*two");
    awaitLabels("Two");
    enter();
    String drawer = ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n";
    awaitText("* Two\n" + drawer + "Here.\n* One\nSee [[id:" + NEW + "][Two]].\n");
    note.assertFile("* Two\n" + drawer + "Here.\n* One\nSee .\n");
  }

  @Test
  void whatIsTypedStaysIfThereCanBeNoLink() {
    open("* Two\nHere.\n* One\nSee |.\n", "[ids]\nlink_with_id = true\n");
    note.typeKeys("more [[*two");
    awaitLabels("Two");
    enter();
    // As the command does over a text that is not saved.
    HeadlessFx.waitUntil(
        "told",
        () ->
            note.control().lookup(".editor-prompt") instanceof javafx.scene.control.Label label
                && note.messages.text("editor.link.save-first").equals(label.getText()));
    settle();
    assertTrue(note.text().contains("See more [[*two"));
    assertFalse(isOpen());
    note.assertFile("* Two\nHere.\n* One\nSee .\n");
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void theBracketsThatCloseByThemselvesGoWithTheLink(boolean pairs) {
    open("See | x\n", "[ids]\nlink_with_id = false\n[editor]\nauto_pair = " + pairs + "\n");
    note.typeKeys("[[her");
    assertEquals(pairs ? "See [[her]] x\n" : "See [[her x\n", note.text());
    awaitLabels("Herons");
    enter();
    awaitText("See [[file:notes/herons.org][Herons]] x\n");
  }

  // --- The list --------------------------------------------------------------

  @Test
  void theArrowsGoThroughTheListAndTypingGoesOnFiltering() {
    open("|\n", "");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    assertEquals(
        TestWorkspace.shown("notes/herons.org"),
        NoteWindow.fx(() -> list().getItems().getFirst().detail()));
    key(KeyCode.DOWN, "");
    key(KeyCode.DOWN, "");
    assertEquals(1, NoteWindow.fx(() -> list().getSelectionModel().getSelectedIndex()));
    assertTrue(NoteWindow.fx(() -> note.control().getAccessibleHelp()).startsWith("Shelves, "));
    key(KeyCode.UP, "");
    assertEquals(0, NoteWindow.fx(() -> list().getSelectionModel().getSelectedIndex()));
    assertEquals(0, note.caret().line());
    note.typeKeys("s");
    awaitLabels("Herons", "Shelves");
    note.typeKeys("h");
    awaitLabels("Shelves");
    note.typeKeys("zz");
    HeadlessFx.waitUntil("closed", () -> !isOpen());
    assertFalse(NoteWindow.fx(() -> note.control().getAccessibleHelp()).contains("Shelves"));
    key(KeyCode.BACK_SPACE, "\b");
    key(KeyCode.BACK_SPACE, "\b");
    awaitLabels("Shelves");
    note.typeKeys("]]");
    HeadlessFx.waitUntil("closed", () -> !isOpen());
  }

  @Test
  void aKeyThatIsFasterThanTheListTakesWhatWasTyped() {
    open("|\n", "[ids]\nlink_with_id = false\n");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    note.typeKeys("shel");
    enter();
    awaitText("[[file:notes/shelves.org][Shelves]]\n");
  }

  @Test
  void aClickOnALineWritesItsLink() {
    open("|\n", "[ids]\nlink_with_id = false\n");
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.click(
        note.scene,
        () ->
            list().lookupAll(".palette-title").stream()
                .filter(one ->
                    one instanceof javafx.scene.control.Label label
                        && label.getText().equals("Shelves"))
                .findFirst()
                .orElseThrow());
    awaitText("[[file:notes/shelves.org][Shelves]]\n");
    assertTrue(NoteWindow.fx(() -> note.control().isFocused()));
  }

  @Test
  void theListClosesWhenTheCaretLeavesAndWithTheKeyboard() {
    open("Words |\n", "");
    note.typeKeys("[[her");
    awaitLabels("Herons");
    HeadlessFx.run(() -> note.editor().moveTo(2));
    HeadlessFx.waitUntil("closed", () -> !isOpen());
    HeadlessFx.run(() -> note.editor().moveTo("Words [[her".length()));
    // It is still not finished.
    awaitLabels("Herons");
    note.typeKeys("]] [[");
    awaitLabels("Herons", "Shelves");
    HeadlessFx.run(() -> note.scene.getRoot().requestFocus());
    HeadlessFx.waitUntil("closed", () -> !isOpen());
  }

  /** The bar is the place of the caret. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "#+begin_src sh\nif |\n#+end_src\n",
        "#+begin_example\n|\n#+end_example\n",
        ": fixed |\n",
        "Some =code | here= then.\n",
        "Some ~code | here~ then.\n",
        "# A comment |\n",
        "* One\n:PROPERTIES:\n:X: |\n:END:\n",
        "See [[https://example.org/|]].\n",
        "See [[file:notes/x.org][her|]].\n"
      })
  void thereIsNoListWhereThereIsNoNewLink(String marked) {
    open(marked, "");
    boolean link = marked.contains("See");
    note.typeKeys(link ? "he" : "[[he");
    settle();
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(isOpen());
    // The same words in the text have one.
    HeadlessFx.run(() -> {
      EditorControl control = note.control();
      control.selectAll();
      control.type("[[her");
    });
    awaitLabels("Herons");
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void escapeClosesTheListFirst(Keymap keymap) {
    open(
        "|\n", "[editor]\nkeymap = \"" + keymap.name().toLowerCase(java.util.Locale.ROOT) + "\"\n");
    if (keymap == Keymap.VIM) {
      note.typeKeys("i");
    }
    note.typeKeys("[[her");
    awaitLabels("Herons");
    String typed = note.text();
    escape();
    assertFalse(isOpen());
    assertEquals(typed, note.text());
    assertTrue(note.isEditing());
    // Not again for the same link.
    note.typeKeys("o");
    settle();
    assertFalse(isOpen());
    assertTrue(note.text().contains("[[hero"));
    if (keymap == Keymap.VIM) {
      escape();
      assertTrue(
          NoteWindow.all(note.workbench.notes().node())
              .anyMatch(node ->
                  node instanceof orgami.app.editor.keys.ModeIndicator mode
                      && mode.getText().equals(note.messages.text("editor.mode.normal"))));
      assertFalse(KeyMode.NORMAL.writes());
      // The keys of the normal mode write nothing, and open nothing.
      settle();
      assertFalse(isOpen());
    }
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void eachKeyMapWritesTheLink(Keymap keymap) {
    open(
        "|\n",
        "[ids]\nlink_with_id = false\n[editor]\nkeymap = \""
            + keymap.name().toLowerCase(java.util.Locale.ROOT)
            + "\"\n");
    if (keymap == Keymap.VIM) {
      note.typeKeys("i");
    }
    note.typeKeys("[[");
    awaitLabels("Herons", "Shelves");
    key(KeyCode.DOWN, "");
    enter();
    awaitText("[[file:notes/shelves.org][Shelves]]\n");
    assertEquals(0, note.caret().line());
  }

  @Test
  void withoutAFolderOfNotesTheFilesAreOffered() {
    note = new NoteWindow(files, "", "[notes]\nroots = []\n");
    HeadlessFx.run(() ->
        note.workbench.edit(Passage.wholeFile(state().content().outline(note.file).orElseThrow())));
    HeadlessFx.awaitLayout(note.scene);
    HeadlessFx.run(note.editor()::requestFocus);
    note.typeKeys("[[");
    HeadlessFx.waitUntil("list", () -> labels().contains("Shelves"));
  }

  // --- The new commands ------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Buy mi|lk\n>* TODO Buy mi|lk\n",
        "|Buy milk\n>* TODO |Buy milk\n",
        "|\n>* TODO |\n",
        "* One\n|\nMore.\n>* One\n** TODO |\nMore.\n",
        "- Buy mi|lk\n>* Buy mi|lk\n",
        "- [ ] Buy mi|lk\n>* TODO Buy mi|lk\n",
        "* Buy mi|lk\n>* TODO Buy mi|lk\n",
        "* TODO Buy mi|lk\n>* DONE Buy mi|lk\n"
      })
  void aLineBecomesATask(String both) {
    String wanted = both.substring(both.indexOf('>') + 1);
    // An item without a box becomes a task as a line of text does.
    wanted = both.startsWith("- Buy") ? wanted.replace("* Buy", "* TODO Buy") : wanted;
    open(both.substring(0, both.indexOf('>')), "[logging]\ndone = \"none\"\n");
    String before = note.text();
    note.run(CommandId.MAKE_TASK);
    assertEquals(wanted.replace("|", ""), note.text().replaceAll("CLOSED: .*\n", ""));
    if (!wanted.contains("DONE")) {
      assertEquals(
          wanted.indexOf('|'), NoteWindow.fx(() -> note.editor().caretInFile()), "the caret");
    }
    HeadlessFx.run(note.editor()::undo);
    assertEquals(before, note.text());
  }

  @Test
  void aTaskHasTheFirstKeywordOfItsFile() {
    open("#+todo: WAIT NEXT | DONE\nCa|ll.\n", "");
    note.run(CommandId.MAKE_TASK);
    assertTrue(note.text().contains("* WAIT Call.\n"), note.text());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Buy mi|lk\n>- Buy mi|lk\n",
        "|\n>- |\n",
        "- Buy mi|lk\n>Buy mi|lk\n",
        "  Buy mi|lk\n>  - Buy mi|lk\n",
        "+ Eggs\nBuy mi|lk\n>+ Eggs\n+ Buy mi|lk\n",
        "2. Eggs\n|\n>2. Eggs\n3. |\n",
        "* Buy mi|lk\n>* Buy mi|lk\n",
        "#+begin_src sh\nl|s\n#+end_src\n>#+begin_src sh\nl|s\n#+end_src\n"
      })
  void aLineBecomesAnItemAndAnItemALine(String both) {
    String wanted = both.substring(both.indexOf('>') + 1);
    open(both.substring(0, both.indexOf('>')), "");
    note.run(CommandId.TOGGLE_ITEM);
    assertEquals(wanted.replace("|", ""), note.text());
    assertEquals(wanted.indexOf('|'), NoteWindow.fx(() -> note.editor().caretInFile()));
  }

  @Test
  void theTimeIsWrittenAtTheCaret() {
    open("At | we left.\n", "");
    note.run(CommandId.INSERT_TIME);
    String time = note.text().substring(3, 8);
    assertTrue(Pattern.matches("[0-2]\\d:[0-5]\\d", time));
    assertEquals("At " + time + " we left.\n", note.text());
    assertEquals(8, note.caret().column());
  }
}
