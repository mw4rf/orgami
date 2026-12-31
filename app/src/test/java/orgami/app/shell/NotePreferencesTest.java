package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import javafx.collections.FXCollections;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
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
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.text.Text;
import javafx.util.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.DateTimePopover;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.text.TextPoint;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.HostKeys;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;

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

  // --- The width, the numbers and the line of the caret ------------------------

  private Bounds inScene(Node node) {
    return node.localToScene(node.getLayoutBounds());
  }

  /** The place of the character at a column, from the left of the editor. */
  private double x(int line, int column) {
    double left = NoteWindow.fx(() -> inScene(note.control()).getMinX());
    return placeOf(line, column).getX() - left;
  }

  private double editorWidth() {
    return NoteWindow.fx(() -> note.control().getWidth());
  }

  @Test
  void theTextIsInTheMiddleInLinesOfSoManyCharacters() {
    String line = "0123456789".repeat(30);
    open("* a\n" + line + "\n| " + "x".repeat(60) + " |\n", "");
    double left = x(1, 0);
    assertTrue(left < 12, "at the edge");

    change("text_width = 40");
    double inside = x(1, 0);
    double character = (x(1, 30) - inside) / 30;
    assertTrue(inside > left + 50, "in the middle");
    assertEquals(editorWidth() - 40 * character, 2 * inside, 30);
    double first = placeOf(1, 0).getY();
    assertEquals(first, placeOf(1, 39).getY(), 0.5, "forty in the first row");
    assertTrue(placeOf(1, 41).getY() > first + 5, "and the next ones below");
    assertEquals(inside, x(2, 0), 0.5);
    // A click finds what is drawn.
    click(1, 25);
    assertEquals(new TextPoint(1, 25), note.caret());

    // It is about lines that go on below.
    change("text_width = 40\nwrap = false");
    assertEquals(left, x(1, 0), 0.5);
    change("text_width = 400");
    assertEquals(left, x(1, 0), 0.5, "there is not so much room");
    change("");
    assertEquals(left, x(1, 0), 0.5);
    assertEquals(3, note.text().lines().count(), "the text is the same");
  }

  /** What is written beside the visible lines, from the top. */
  private List<String> numbers() {
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() ->
        note.control().lookupAll(".line-number").stream()
            .filter(Node::isVisible)
            .map(Text.class::cast)
            .sorted(Comparator.comparingDouble(Text::getY))
            .map(Text::getText)
            .toList());
  }

  @Test
  void theLinesHaveTheirNumbers() {
    open(FOLDS, "");
    assertEquals(List.of(), numbers());
    double left = x(0, 0);
    // What is folded is counted.
    change("line_numbers = \"absolute\"");
    assertEquals(List.of("1", "2", "5", "6", "7", "8", "9", "12"), numbers());
    assertTrue(x(0, 0) > left + 20, "there is room for them");
    click(3 + 1, 5);
    assertEquals(new TextPoint(4, 5), note.caret());

    change("line_numbers = \"relative\"");
    caret(5, 0);
    assertEquals(List.of("5", "4", "1", "6", "1", "2", "3", "6"), numbers());
    caret(7, 0);
    assertEquals(List.of("7", "6", "3", "2", "1", "8", "1", "4"), numbers());
    // They are no part of the text.
    HeadlessFx.run(() -> {
      note.control().selectAll();
      note.control().copy();
    });
    assertEquals(FOLDS, NoteWindow.fx(() -> Clipboard.getSystemClipboard().getString()).toString());
    assertEquals(FOLDS, note.text());
    change("");
    assertEquals(List.of(), numbers());
    assertEquals(left, x(0, 0), 0.5);
  }

  /** With less room the space at the sides goes first, and then the lines get shorter. */
  @Test
  void aNarrowWindowLeavesTheNumbersAndAllOfTheText() {
    open("* a\n" + "0123456789".repeat(30) + "\n", "line_numbers = \"absolute\"");
    double least = x(1, 0);
    change("line_numbers = \"absolute\"\ntext_width = 40");
    assertTrue(x(1, 0) > least + 20);
    HeadlessFx.run(() -> {
      note.control().setMaxWidth(200);
      note.control().getParent().requestLayout();
    });
    HeadlessFx.awaitLayout(note.scene);
    assertEquals(200, editorWidth(), 1);
    assertEquals(least, x(1, 0), 0.5, "the numbers keep their place");
    assertEquals(List.of("1", "2", "3"), numbers());
    for (int column = 0; column < 300; column++) {
      double place = x(1, column);
      assertTrue(place >= least - 0.5 && place < 200, "in sight: " + column + " at " + place);
    }
  }

  @Test
  void theLinesOfAnEntryHaveTheNumbersOfTheFile() {
    note =
        new NoteWindow(
            files, "* a\none\n* b\ntwo\nthree\n", "[editor]\nline_numbers = \"absolute\"\n");
    note.edit("b");
    assertEquals(List.of("4", "5", "6"), numbers());
    // The file gets a line above meanwhile.
    files.write("a.org", "* a\none\nmore\n* b\ntwo\nthree\n");
    note.session.refresh();
    HeadlessFx.waitUntil("follows", () -> note.editor().passage().orElseThrow().linesBefore() == 4);
    assertEquals(List.of("5", "6", "7"), numbers());
    change("line_numbers = \"absolute\"\nkeymap = \"vim\"");
    caret(0, 0);
    press(KeyCode.DIGIT6, "6");
    press(KeyCode.G, "G");
    assertEquals(1, note.caret().line(), "Vim goes to the number that is shown");
  }

  /** The background of the line of the caret, or null if it has none. */
  private Bounds highlighted() {
    HeadlessFx.awaitLayout(note.scene);
    return NoteWindow.fx(() -> {
      Node node = note.control().lookup(".current-line");
      return node.isVisible() ? inScene(node) : null;
    });
  }

  @Test
  void theLineOfTheCaretHasABackground() {
    open("* a\n" + LONG + "\nx\n", "");
    caret(1, 0);
    assertNull(highlighted());
    change("highlight_current_line = true");
    double top = placeOf(1, 0).getY();
    double bottom = placeOf(1, LONG.length()).getY();
    Bounds whole = highlighted();
    assertTrue(whole.contains(whole.getCenterX(), top), "the first row");
    assertTrue(whole.contains(whole.getCenterX(), bottom), "and the last one");
    assertFalse(whole.contains(whole.getCenterX(), placeOf(2, 0).getY()));
    assertTrue(highlighted().getMinY() > whole.getMinY(), "it goes with the caret");

    HeadlessFx.run(() -> note.control().selectAll());
    assertNull(highlighted(), "what is selected is enough");
    caret(2, 0);
    assertNotNull(highlighted());
    HeadlessFx.run(() -> note.window.searchField().requestFocus());
    assertNull(highlighted(), "nothing is written there now");
    change("");
    caret(2, 0);
    assertNull(highlighted());
  }

  @Test
  void onlyTheLastStarIsSeenIfThePreferencesSaySo() {
    open("* a\n*** b\n", "");
    Paint star = colour("***");
    change("hide_leading_stars = true");
    assertEquals(Color.TRANSPARENT, colour("**"));
    assertEquals(star, colour("*"));
    assertEquals("* a\n*** b\n", note.text());
    assertTrue(x(1, 2) > x(1, 1), "the caret goes through them");
    HeadlessFx.run(() -> {
      note.control().select(new TextPoint(1, 0), new TextPoint(1, 5));
      note.control().copy();
    });
    assertEquals("*** b", NoteWindow.fx(() -> Clipboard.getSystemClipboard().getString()));
    change("hide_leading_stars = false");
    assertEquals(star, colour("***"));
  }

  // --- Typing --------------------------------------------------------------------

  @Test
  void aBracketIsClosedIfThePreferencesSaySo() {
    open("* a\n\n", "");
    caret(1, 0);
    note.typeKeys("(");
    assertEquals("* a\n(\n", note.text());
    change("auto_pair = true");
    caret(1, 1);
    note.typeKeys(" (x)");
    assertEquals("* a\n( (x)\n", note.text());
    change("auto_pair = true\nkeymap = \"vim\"");
    note.typeKeys("A [");
    assertEquals("* a\n( (x) []\n", note.text());
  }

  @Test
  void enterOnAnEmptyItemEndsTheListIfThePreferencesSaySo() {
    String list = "* a\n- one\n  - two\n  - \n";
    open(list, "");
    caret(3, 4);
    enter();
    assertEquals(list + "\n", note.text(), "a line, as ever");
    HeadlessFx.run(() -> note.control().undo());

    change("enter_on_empty_item = \"end-list\"");
    caret(3, 4);
    enter();
    assertEquals("* a\n- one\n  - two\n- \n", note.text());
    enter();
    assertEquals("* a\n- one\n  - two\n\n", note.text());
    assertEquals(new TextPoint(3, 0), note.caret());
    HeadlessFx.run(() -> note.control().undo());
    assertEquals("* a\n- one\n  - two\n- \n", note.text(), "one step each");

    // It is a part of how Enter goes on with a list.
    change("enter_on_empty_item = \"end-list\"\ncontinue_lists = false");
    caret(3, 2);
    enter();
    assertEquals("* a\n- one\n  - two\n- \n\n", note.text());
  }

  // --- Saving while one types ------------------------------------------------------

  /** The wait after the last key, which ends when the test says so. */
  private static final class Wait implements NoteActions.Delay {
    private Runnable then;
    private double seconds;
    private int starts;

    @Override
    public void start(Duration time, Runnable action) {
      seconds = time.toSeconds();
      then = action;
      starts++;
    }

    @Override
    public void stop() {
      then = null;
    }

    void end() {
      HeadlessFx.run(() -> {
        Runnable action = then;
        then = null;
        action.run();
      });
    }
  }

  private Wait waitFor(String text, String editor) {
    open(text, editor);
    Wait wait = new Wait();
    HeadlessFx.run(() -> note.workbench.notes().setDelay(wait));
    return wait;
  }

  @Test
  void theNoteIsSavedSomeSecondsAfterTheLastKey() {
    Wait wait = waitFor("* a\nx\n", "");
    note.replace("x", "y");
    assertNull(wait.then, "not by itself");
    change("autosave_seconds = 5");
    assertNotNull(wait.then, "what is typed already too");
    assertEquals(5, wait.seconds);
    int before = wait.starts;
    note.replace("y", "z");
    assertTrue(wait.starts > before, "each key puts it off");
    note.assertFile("* a\nx\n");
    wait.end();
    note.awaitFile("* a\nz\n");
    note.awaitSaved();
    assertNull(wait.then, "there is nothing more to save");
    assertEquals(1, note.saves());
    assertTrue(note.isEditing());

    note.replace("z", "y");
    note.replace("y", "z");
    assertNull(wait.then, "the text of the file again");
    note.replace("z", "y");
    change("autosave_seconds = 0");
    assertNull(wait.then);
  }

  /** The same gate and the same words as when the window is left. */
  @Test
  void aTextThatIsRefusedIsNotTriedAgainUntilItChanges() {
    note = new NoteWindow(files, "* a\nx\n* b\n", "[editor]\nautosave_seconds = 5\n");
    Wait wait = new Wait();
    HeadlessFx.run(() -> note.workbench.notes().setDelay(wait));
    HeadlessFx.run(() ->
        note.workbench.edit(
            Passage.section(
                new SelectedEntry(
                    note.session
                        .stateProperty()
                        .get()
                        .content()
                        .outline(note.file)
                        .orElseThrow()
                        .entries()
                        .getFirst()))));
    HeadlessFx.awaitLayout(note.scene);
    note.replace("x", "* c");
    wait.end();
    HeadlessFx.waitUntil("refusal", () -> note.button("note-editor.refused.show").isPresent());
    note.assertFile("* a\nx\n* b\n");
    assertNull(wait.then);
    HeadlessFx.run(note.workbench.notes()::leaveWindow);
    assertFalse(NoteWindow.fx(() -> note.workbench.notes().isBusy()), "nor when it is left");
    note.replace("* c", "y");
    wait.end();
    note.awaitFile("* a\ny\n* b\n");
  }

  @Test
  void nothingIsSavedWhileAnInputMethodComposesOrAfterTheEditorIsLeft() {
    Wait wait = waitFor("* a\nx\n", "autosave_seconds = 5");
    note.replace("x", "y");
    HeadlessFx.run(() -> compose("e"));
    wait.end();
    assertNotNull(wait.then, "it waits again");
    note.assertFile("* a\nx\n");
    HeadlessFx.run(() -> compose(""));
    wait.end();
    note.awaitFile("* a\ny\n");
    note.awaitSaved();
    note.replace("y", "z");
    note.press("note-editor.close");
    note.awaitFile("* a\nz\n");
    HeadlessFx.waitUntil("closed", () -> !note.isEditing());
    assertNull(wait.then);
  }

  @Test
  void nothingIsSavedWhileTheUserIsAskedForADate() {
    Wait wait = waitFor("* a\nx", "autosave_seconds = 5");
    note.replace("x", "y");
    note.run(CommandId.INSERT_TIMESTAMP);
    assertTrue(isAskedForADate());
    wait.end();
    assertNotNull(wait.then);
    note.assertFile("* a\nx");
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("answered", () -> !isAskedForADate());
    wait.end();
    note.awaitFile("* a\ny\n");
  }

  private boolean isAskedForADate() {
    return NoteWindow.fx(() ->
        note.window.overlay().getChildren().stream().anyMatch(DateTimePopover.class::isInstance));
  }

  private void compose(String text) {
    List<InputMethodTextRun> runs =
        text.isEmpty()
            ? List.of()
            : List.of(new InputMethodTextRun(text, InputMethodHighlight.UNSELECTED_RAW));
    note.control()
        .fireEvent(
            new InputMethodEvent(
                InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                FXCollections.observableArrayList(runs),
                "",
                text.length()));
  }

  // --- Images ------------------------------------------------------------------------

  private static final String SAMPLE =
      """
      #+title: The garden
      * Beds
      :PROPERTIES:
      :ID: beds
      :END:
      The long bed along the wall has light until noon, and the peas that were sown there in \
      March are already as high as the fence, so that the beans have to go somewhere else.
      ** TODO Water the seedlings
      SCHEDULED: <2026-05-04 Mon>
      *** North side
      - [ ] Tomatoes
      - [X] Peas
      ** Tools
      | Tool   | Where |
      |--------+-------|
      | Spade  | Shed  |
      #+begin_src sh
      ls garden
      #+end_src
      """;

  @Test
  void images() {
    open(SAMPLE, "text_width = 80");
    note.run(CommandId.TOGGLE_SIDEBAR);
    note.run(CommandId.TOGGLE_INSPECTOR);
    caret(5, 3);
    Snapshots.save("editor-text-width", note.scene);
    change("text_width = 80\nline_numbers = \"absolute\"\nhighlight_current_line = true");
    caret(5, 3);
    Snapshots.save("editor-text-width-numbers", note.scene);
    note.run(CommandId.TOGGLE_SIDEBAR);
    note.run(CommandId.TOGGLE_INSPECTOR);
    change("line_numbers = \"absolute\"\nhide_leading_stars = true");
    caret(5, 3);
    Snapshots.save("editor-line-numbers", note.scene);
    change("line_numbers = \"relative\"\nhighlight_current_line = true");
    caret(5, 3);
    Snapshots.save("editor-line-numbers-relative", note.scene);
    change(
        "line_numbers = \"absolute\"\nhighlight_current_line = true\ntext_width = 40\n"
            + "hide_leading_stars = true");
    caret(17, 3);
    Snapshots.save("editor-current-line-code", note.scene);
    change("line_numbers = \"absolute\"\nhighlight_current_line = true\nwrap = false");
    caret(5, 160);
    Snapshots.save("editor-line-numbers-no-wrap", note.scene);
  }
}
