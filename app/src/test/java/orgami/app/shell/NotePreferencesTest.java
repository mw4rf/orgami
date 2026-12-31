package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.paint.Paint;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.text.TextPoint;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/** What each key of {@code [editor]} changes in the note editor, from the file on. */
@ExtendWith(HeadlessFx.class)
class NotePreferencesTest {
  private static final String LONG = "word ".repeat(100).strip();

  @TempDir private Path directory;
  private final List<URI> opened = new CopyOnWriteArrayList<>();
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

  // --- Support ---------------------------------------------------------------

  /** Opens a whole file in the editor. */
  private void open(String text, String editor) {
    note = new NoteWindow(files, text, "[editor]\n" + editor + "\n");
    HeadlessFx.run(() -> {
      note.workbench.setLinkOpener(opened::add);
      note.workbench.edit(
          Passage.wholeFile(
              note.session.stateProperty().get().content().outline(note.file).orElseThrow()));
    });
    HeadlessFx.awaitLayout(note.scene);
  }

  /** Writes other preferences while the text is open. */
  private void change(String editor) {
    String old = files.read(files.preferencesFile());
    files.preferences("[editor]\n" + editor + "\n" + old.substring(old.indexOf("[workspace]")));
    var before = note.session.stateProperty().get().preferences();
    note.session.refresh();
    TestWorkspace.await(note.session, state -> !state.preferences().equals(before));
    HeadlessFx.awaitLayout(note.scene);
  }

  private void caret(int line, int column) {
    HeadlessFx.run(() -> {
      note.control().requestFocus();
      note.control().moveTo(new TextPoint(line, column));
    });
    HeadlessFx.awaitLayout(note.scene);
  }

  private void press(KeyCode code, String typed, Modifier... modifiers) {
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, Set.of(modifiers));
      fire(KeyEvent.KEY_TYPED, typed, KeyCode.UNDEFINED, Set.of(modifiers));
    });
  }

  private void fire(EventType<KeyEvent> type, String character, KeyCode code, Set<Modifier> held) {
    note.control().fireEvent(HostKeys.event(type, character, code, held));
  }

  private void enter() {
    press(KeyCode.ENTER, "\r");
  }

  private void tab(Modifier... modifiers) {
    press(KeyCode.TAB, "\t", modifiers);
  }

  private Bounds caretBounds() {
    return NoteWindow.fx(() -> {
      Node caret = note.control().caretPlace();
      return caret.localToScene(caret.getLayoutBounds());
    });
  }

  private Point2D placeOf(int line, int column) {
    caret(line, column);
    Bounds bounds = caretBounds();
    return new Point2D(bounds.getCenterX(), bounds.getCenterY());
  }

  private void mouse(EventType<MouseEvent> type, Point2D at) {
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
                    1,
                    false,
                    false,
                    false,
                    false,
                    type != MouseEvent.MOUSE_RELEASED,
                    false,
                    false,
                    false,
                    false,
                    true,
                    new PickResult(note.control(), at.getX(), at.getY()))));
  }

  /** Clicks at a place, with the caret at the start before. */
  private void click(int line, int column) {
    Point2D at = placeOf(line, column);
    caret(0, 0);
    mouse(MouseEvent.MOUSE_PRESSED, at);
    mouse(MouseEvent.MOUSE_RELEASED, at);
  }

  private List<Integer> folded() {
    return NoteWindow.fx(() -> note.control().document().foldHeaders());
  }

  /** The colour of a piece of the text. */
  private Paint colour(String piece) {
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() ->
        note.control().lookupAll(".text").stream()
            .filter(Text.class::isInstance)
            .map(Text.class::cast)
            .filter(text -> text.isVisible() && text.getText().strip().equals(piece))
            .findFirst()
            .orElseThrow(() -> new AssertionError("not drawn: " + piece))
            .getFill());
  }

  // --- How the text is shown ---------------------------------------------------

  @Test
  void longLinesGoOnBelowOrToTheSide() {
    open("* a\n" + LONG + "\n", "");
    double first = placeOf(1, 0).getY();
    assertTrue(placeOf(1, LONG.length()).getY() > first + 5, "below");
    change("wrap = false");
    first = placeOf(1, 0).getY();
    assertEquals(first, placeOf(1, LONG.length()).getY(), 0.5);
    Snapshots.save("editor-no-wrap", note.scene);
    change("wrap = true");
    first = placeOf(1, 0).getY();
    assertTrue(placeOf(1, LONG.length()).getY() > first + 5, "below again");
  }

  private static final String FOLDS =
      """
      * a
      :PROPERTIES:
      :ID: x
      :END:
      #+begin_src sh
      ls
      #+end_src
      ** b
      :NOTES:
      n
      :END:
      """;

  @ParameterizedTest
  @ValueSource(
      strings = {
        "|1,8",
        "fold_drawers = false|",
        "fold_blocks = true|1,4,8",
        "fold_drawers = false\nfold_blocks = true|4"
      })
  void whatIsFoldedWhenATextIsOpened(String one) {
    String[] parts = one.split("\\|", -1);
    open(FOLDS, parts[0]);
    assertEquals(
        parts[1], folded().stream().map(Object::toString).collect(Collectors.joining(",")));
    assertEquals(FOLDS, note.text());
  }

  @Test
  void theCaretBlinksUnlessThePreferencesKeepItStill() throws InterruptedException {
    open("* a\n", "caret_blink = false");
    caret(0, 1);
    for (int i = 0; i < 15; i++) {
      Thread.sleep(100);
      assertTrue(isCaretVisible(), "still");
    }
    change("caret_blink = true");
    HeadlessFx.waitUntil("blinks", () -> !isCaretVisible());
    change("caret_blink = false");
    HeadlessFx.waitUntil("still again", this::isCaretVisible);
    Thread.sleep(700);
    assertTrue(isCaretVisible());
  }

  private boolean isCaretVisible() {
    return NoteWindow.fx(() -> note.control().lookup(".caret").isVisible());
  }

  private static final String COLOURS =
      """
      * TODO top
      ** TODO second
      ** DONE finished
      plain
      #+begin_src java
      return 12;
      #+end_src
      """;

  @Test
  void eachOfTheColoursCanBeLeftOut() {
    open(COLOURS, "");
    Paint plain = colour("plain");
    assertNotEquals(plain, colour("second"), "of its level");
    assertNotEquals(plain, colour("finished"));
    assertNotEquals(colour("second"), colour("finished"));
    Paint faded = colour("finished");
    Paint code = colour("return");
    assertNotEquals(colour("12"), code);

    change("level_colors = false");
    assertEquals(plain, colour("second"));
    assertEquals(faded, colour("finished"), "a finished one is still fainter");
    Snapshots.save("editor-one-colour", note.scene);

    change("fade_done_headlines = false");
    assertEquals(colour("second"), colour("finished"));
    assertNotEquals(plain, colour("finished"));

    change("highlight_code = false");
    assertEquals(faded, colour("finished"));
    assertNotEquals(code, colour("return 12;"), "one piece, in one colour");

    change("highlight_code = false\nlevel_colors = false\nfade_done_headlines = false");
    assertEquals(plain, colour("finished"));
    Snapshots.save("editor-no-colours", note.scene);
    change("highlight_code = true");
    assertEquals(code, colour("return"));
  }

  // --- Saving ------------------------------------------------------------------

  @Test
  void anotherWindowSavesNothingIfThePreferencesKeepItOff() {
    open("* a\nx\n", "save_on_focus_loss = false");
    note.replace("x", "y");
    HeadlessFx.run(note.workbench.notes()::loseFocus);
    assertFalse(NoteWindow.fx(() -> note.workbench.notes().isBusy()));
    note.assertFile("* a\nx\n");
    assertTrue(NoteWindow.fx(() -> note.editor().isModified()));
    // Save does what it always does.
    note.run(CommandId.SAVE);
    note.awaitFile("* a\ny\n");
    note.awaitSaved();

    change("save_on_focus_loss = true");
    note.replace("y", "z");
    HeadlessFx.run(note.workbench.notes()::loseFocus);
    note.awaitFile("* a\nz\n");
  }

  @Test
  void theNoteIsSavedWhenItIsLeftAllTheSame() {
    open("* a\nx\n", "save_on_focus_loss = false");
    note.replace("x", "y");
    note.press("note-editor.close");
    note.awaitFile("* a\ny\n");
  }

  // --- Enter and Tab -----------------------------------------------------------

  private static final String LIST = "* a\n- one\n- two\n| x | y |\n| z |   |\n";

  @Test
  void enterOnlyBeginsALineInAListIfThePreferencesSaySo() {
    open(LIST, "continue_lists = false");
    caret(1, 5);
    enter();
    assertEquals(LIST.replace("one\n", "one\n\n"), note.text());
    // In a table it goes to the row below.
    caret(4, 2);
    enter();
    assertEquals(new TextPoint(5, 2), note.caret());
    HeadlessFx.run(() -> note.control().undo());
    assertEquals(LIST, note.text());
    change("continue_lists = true");
    caret(1, 5);
    enter();
    assertEquals(LIST.replace("one\n", "one\n- \n"), note.text());
  }

  @Test
  void tabWritesATabInAListIfThePreferencesSaySo() {
    open(LIST, "tab_indents_lists = false");
    caret(2, 5);
    tab();
    assertEquals(LIST.replace("two", "two\t"), note.text());
    caret(2, 2);
    tab(Modifier.SHIFT);
    assertEquals(LIST.replace("two", "two\t"), note.text());
    // In a table it goes to the next cell.
    caret(3, 2);
    tab();
    assertEquals(new TextPoint(3, 6), note.caret());
    change("tab_indents_lists = true");
    caret(2, 2);
    tab();
    assertEquals(LIST.replace("- two", "  - two\t"), note.text());
  }

  @Test
  void tabWritesSpacesUpToTheNextMultipleOfEight() {
    open("* a\nabc\n\u00E9\tb\n", "tab_writes = \"spaces\"");
    caret(1, 3);
    tab();
    assertEquals("* a\nabc     \n\u00E9\tb\n", note.text());
    tab();
    assertEquals("* a\nabc             \n\u00E9\tb\n", note.text());
    caret(2, 3);
    tab();
    assertEquals("\u00E9\tb       \n", note.text().substring(note.text().indexOf('\u00E9')));
    change("tab_writes = \"tab\"");
    caret(1, 0);
    tab();
    assertTrue(note.text().startsWith("* a\n\tabc"));
  }

  // --- Links and boxes -----------------------------------------------------------

  private static final String LINKS =
      "* a\nsee [[https://a.org][it]] here\n[[https://b.org]]\n| [[https://c.org]] |\n| x |\n";

  @Test
  void enterFollowsTheLinkThatTheCaretIsInIfThePreferencesSaySo() {
    open(LINKS, "return_follows_link = true");
    caret(1, 10);
    enter();
    HeadlessFx.waitUntil("opened", () -> opened.equals(List.of(URI.create("https://a.org"))));
    assertEquals(LINKS, note.text());
    // At its start too, and not at its end.
    caret(2, 0);
    enter();
    HeadlessFx.waitUntil("opened", () -> opened.size() == 2);
    assertEquals(LINKS, note.text());
    caret(2, 17);
    enter();
    assertEquals(LINKS.replace("b.org]]\n", "b.org]]\n\n"), note.text());
    HeadlessFx.run(() -> note.control().undo());
    // In a table it goes to the row below.
    caret(3, 6);
    enter();
    assertEquals(4, note.caret().line());
    assertEquals(2, opened.size());

    change("return_follows_link = false");
    caret(2, 0);
    enter();
    assertTrue(note.text().contains("\n\n[[https://b.org]]"));
    assertEquals(2, opened.size());
  }

  @Test
  void aClickFollowsALinkIfThePreferencesSaySo() {
    open(LINKS, "");
    click(1, 10);
    assertEquals(new TextPoint(1, 10), note.caret());
    assertEquals(List.of(), opened);

    change("click_follows_link = true");
    click(1, 10);
    HeadlessFx.waitUntil("opened", () -> opened.equals(List.of(URI.create("https://a.org"))));
    // Beside it, the caret goes there and no more.
    click(1, 4);
    click(1, 28);
    click(2, 17);
    // What is selected with the mouse is not followed.
    Point2D from = placeOf(1, 10);
    Point2D to = placeOf(1, 14);
    mouse(MouseEvent.MOUSE_PRESSED, from);
    mouse(MouseEvent.MOUSE_DRAGGED, to);
    mouse(MouseEvent.MOUSE_RELEASED, to);
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(new TextPoint(1, 14), note.caret());
    assertFalse(NoteWindow.fx(() -> note.control().selection().isEmpty()));
    assertEquals(1, opened.size());
    assertEquals(LINKS, note.text());
  }

  @Test
  void aClickLeavesABoxIfThePreferencesSaySo() {
    String text = "* a\n- [ ] b\n";
    open(text, "click_checks_boxes = false");
    click(1, 3);
    assertEquals(text, note.text());
    assertEquals(new TextPoint(1, 3), note.caret());
    change("click_checks_boxes = true");
    click(1, 3);
    assertEquals("* a\n- [X] b\n", note.text());
  }

  private void paste(EditorControl control, String text) {
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString(text);
      Clipboard.getSystemClipboard().setContent(content);
      control.paste();
    });
  }

  @Test
  void anAddressTakesThePlaceOfWordsIfThePreferencesSaySo() {
    open("* a\nsee word here\n", "paste_address_as_link = false");
    HeadlessFx.run(() -> note.control().select(new TextPoint(1, 4), new TextPoint(1, 8)));
    paste(note.control(), "https://a.org");
    assertEquals("* a\nsee https://a.org here\n", note.text());
    change("paste_address_as_link = true");
    HeadlessFx.run(() -> note.control().select(new TextPoint(1, 0), new TextPoint(1, 3)));
    paste(note.control(), "https://a.org");
    assertEquals("* a\n[[https://a.org][see]] https://a.org here\n", note.text());
  }
}
