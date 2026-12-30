package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.editor.KeyStroke.Modifier.ALT;
import static orgami.app.editor.KeyStroke.Modifier.CONTROL;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;
import static orgami.app.editor.KeyStroke.Modifier.SHORTCUT;

import java.util.List;
import java.util.Map;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

/** The scenarios of the prototype of M0-T07 on the control, then those that it did not have. */
@ExtendWith(HeadlessFx.class)
class EditorControlTest {
  private static final String NOTE =
      """
      * TODO Water the plants :home:
      :PROPERTIES:
      :ID: sample
      :END:
      Before <2026-05-01 Fri>, été compris.
      | a | b |
      |---+---|
      | c | d |
      last line\
      """;

  private EditorDriver driver;
  private EditorControl editor;

  private void show(String text) {
    driver = EditorDriver.show(text);
    editor = driver.editor;
  }

  // The scenarios of the prototype

  @Test
  void loadsFiveThousandLines() {
    List<String> lines = SampleText.lines(5_000);
    show(String.join("\n", lines));

    assertEquals(5_000, (int) HeadlessFx.call(() -> editor.document().lineCount()));
    assertEquals(String.join("\n", lines), driver.text());
    driver.moveTo(3_999, 0);
    assertTrue(driver.displayed().contains(lines.get(3_999)), "line 4,000 is displayed");
    assertTrue(driver.rows().size() < 60, "only the visible lines have nodes");
  }

  @Test
  void stylesTheRanges() {
    show(NOTE);
    driver.run(() ->
        editor.setStyler((document, line) ->
            line == 0
                ? new LineStyle(
                    List.of("title"),
                    List.of(
                        StyledRange.of(2, 6, "fold-mark"),
                        StyledRange.of(document.line(0).length() - 6, 99, "composed")))
                : LineStyle.PLAIN));

    HeadlessFx.run(() -> {
      RowView row = editor.viewport().shown().getFirst();
      List<Text> runs = EditorDriver.runs(row).toList();
      assertEquals(
          List.of("* ", "TODO", " Water the plants ", ":home:"),
          runs.stream().map(Text::getText).toList());
      assertEquals(List.of("line", "title"), List.copyOf(row.getStyleClass()));
      assertEquals(Color.web("#1f2024"), runs.get(0).getFill());
      assertEquals(Color.web("#696b75"), runs.get(1).getFill());
      assertFalse(runs.get(2).isUnderline());
      assertTrue(runs.get(3).isUnderline());
    });
    driver.run(() -> editor.setStyler(LineStyler.PLAIN));
    HeadlessFx.run(() -> {
      RowView row = editor.viewport().shown().getFirst();
      assertEquals(List.of("line"), List.copyOf(row.getStyleClass()));
      assertEquals(1, row.getChildren().size());
      assertEquals(List.of("text"), List.copyOf(row.getChildren().getFirst().getStyleClass()));
    });
  }

  @Test
  void foldsADrawerWithoutChangingTheText() {
    show(NOTE);
    assertTrue(driver.displayed().contains(":ID: sample"));

    driver.run(() -> editor.fold(1, 3));

    assertFalse(driver.displayed().contains(":ID: sample"));
    assertTrue(driver.displayed().contains(":PROPERTIES: …"));
    assertTrue(driver.displayed().contains("last line"));
    assertEquals(NOTE, driver.text());

    driver.run(() -> editor.unfold(1));
    assertTrue(driver.displayed().contains(":ID: sample"));
    assertEquals(NOTE, driver.text());
  }

  @Test
  void aFoldTakesTheCaretOutAndTheCaretOpensAFold() {
    show(NOTE);
    driver.moveTo(2, 3);
    driver.run(() -> editor.fold(1, 3));
    assertEquals(new TextPoint(1, 12), driver.caret());

    driver.moveTo(3, 1);
    assertTrue(driver.displayed().contains(":ID: sample"));
    assertEquals(new TextPoint(3, 1), driver.caret());
  }

  @Test
  void replacesARangeAndUndoes() {
    show(NOTE);

    driver.replace(4, 0, 5, 3, "One\ntwo é");
    String changed = NOTE.replace("Before <2026-05-01 Fri>, été compris.\n| a", "One\ntwo é");
    assertEquals(changed, driver.text());
    assertTrue(driver.displayed().contains("two é | b |"));

    driver.run(editor::undo);
    assertEquals(NOTE, driver.text());
    assertTrue(driver.displayed().contains("Before <2026-05-01 Fri>, été compris."));
    driver.run(editor::redo);
    assertEquals(changed, driver.text());
  }

  @Test
  void undoesAReplacementOverAFold() {
    show(NOTE);
    driver.run(() -> editor.fold(1, 3));

    driver.replace(0, 6, 4, 6, "!");
    assertEquals("* TODO!" + NOTE.substring(NOTE.indexOf(" <2026")), driver.text());
    driver.run(editor::undo);
    assertEquals(NOTE, driver.text());
  }

  @Test
  void editsAboveAFoldKeepIt() {
    show(NOTE);
    driver.run(() -> editor.fold(1, 3));

    driver.replace(0, 0, 0, 0, "new\n");
    assertEquals("new\n" + NOTE, driver.text());
    assertFalse(driver.displayed().contains(":ID: sample"));
    driver.run(editor::undo);
    assertEquals(NOTE, driver.text());
    assertFalse(driver.displayed().contains(":ID: sample"));
  }

  @Test
  void typesThroughTheControl() {
    show(NOTE);
    driver.moveTo(8, 9);

    driver.type("éà");
    driver.press(KeyCode.ENTER);
    driver.type("x", KeyCode.X);

    assertEquals(NOTE + "éà\nx", driver.text());
    assertEquals(new TextPoint(9, 1), driver.caret());
  }

  /** What M8-T11 needs for a modal key map: no key does anything that the table does not say. */
  @Test
  void aTableWithoutActionsStopsEveryKey() {
    show(NOTE);
    driver.moveTo(4, 3);
    driver.run(() -> editor.setKeys(new KeyTable(Map.of(), false)));

    for (KeyCode code : KeyCode.values()) {
      HeadlessFx.run(() -> driver.typeNow("z", code));
    }
    driver.compose("^", "");
    assertFalse(driver.displayed().stream().anyMatch(line -> line.contains("^")));
    driver.compose("", "ê");

    assertEquals(NOTE, driver.text());
    assertEquals(new TextPoint(4, 3), driver.caret());
  }

  @Test
  void drawsABlockCaret() {
    show(NOTE);
    driver.moveTo(8, 0);
    assertTrue(driver.caretWidth() < 3, "a bar");

    driver.run(() -> editor.setBlockCaret(true));
    assertTrue(driver.caretWidth() > 5, "a block");
    driver.moveTo(8, 9);
    assertTrue(driver.caretWidth() > 5, "a block at the end of a line");
    driver.run(() -> editor.setBlockCaret(false));
    assertTrue(driver.caretWidth() < 3, "a bar again");
  }

  // Keys

  @Test
  void aKeyBoundToAnActionDoesNotType() {
    show("one two");
    driver.run(() ->
        editor.setKeys(
            editor
                .keys()
                .with(
                    KeyStroke.of(KeyCode.F, ALT),
                    new EditorAction.Move(Motion.WORD_FORWARD, false))));

    driver.type("ƒ", KeyCode.F, ALT);
    assertEquals("one two", driver.text());
    assertEquals(new TextPoint(0, 3), driver.caret());
    driver.type("∂", KeyCode.D, ALT);
    assertEquals("one∂ two", driver.text());
  }

  @Test
  void movesByCharacterWordAndLine() {
    // Those of the other systems are in KeysElsewhereTest.
    Assumptions.assumeTrue(EditorDriver.shortcutIsCommand());
    show("one 👩🏽‍🚀 two\n\n  tre\u0301s bien");

    driver.press(KeyCode.RIGHT, ALT);
    assertEquals(new TextPoint(0, 3), driver.caret());
    driver.press(KeyCode.RIGHT);
    driver.press(KeyCode.RIGHT);
    assertEquals(new TextPoint(0, 11), driver.caret());
    driver.press(KeyCode.LEFT);
    assertEquals(new TextPoint(0, 4), driver.caret());
    driver.press(KeyCode.RIGHT, SHORTCUT);
    assertEquals(new TextPoint(0, 15), driver.caret());
    driver.press(KeyCode.RIGHT);
    assertEquals(new TextPoint(1, 0), driver.caret());
    driver.press(KeyCode.RIGHT, ALT);
    assertEquals(new TextPoint(2, 7), driver.caret());
    driver.press(KeyCode.LEFT, ALT);
    assertEquals(new TextPoint(2, 2), driver.caret());
    driver.press(KeyCode.LEFT, ALT);
    assertEquals(new TextPoint(0, 12), driver.caret());
    driver.press(KeyCode.LEFT, SHORTCUT);
    assertEquals(new TextPoint(0, 0), driver.caret());
    driver.press(KeyCode.LEFT);
    assertEquals(new TextPoint(0, 0), driver.caret());
    driver.press(KeyCode.DOWN, SHORTCUT);
    assertEquals(new TextPoint(2, 12), driver.caret());
    driver.press(KeyCode.RIGHT);
    assertEquals(new TextPoint(2, 12), driver.caret());
    driver.press(KeyCode.UP, ALT);
    driver.press(KeyCode.UP, ALT);
    assertEquals(new TextPoint(1, 0), driver.caret());
    driver.press(KeyCode.UP, SHORTCUT, SHIFT);
    assertEquals(new Selection(new TextPoint(1, 0), TextPoint.START), driver.selection());
  }

  @Test
  void controlKeysMoveAsInEveryMacField() {
    Assumptions.assumeTrue(EditorDriver.shortcutIsCommand());
    show("one\ntwo");
    driver.press(KeyCode.E, CONTROL);
    driver.press(KeyCode.F, CONTROL);
    driver.press(KeyCode.D, CONTROL);
    assertEquals("one\nwo", driver.text());
    driver.press(KeyCode.H, CONTROL);
    assertEquals("onewo", driver.text());
    driver.press(KeyCode.A, CONTROL);
    assertEquals(TextPoint.START, driver.caret());
  }

  /** The caret remembers its place when it goes over a shorter line. */
  @Test
  void movesUpAndDownInAColumn() {
    show("a long line\nab\nanother line");
    driver.moveTo(0, 8);
    driver.press(KeyCode.DOWN);
    assertEquals(new TextPoint(1, 2), driver.caret());
    driver.press(KeyCode.DOWN);
    assertEquals(new TextPoint(2, 8), driver.caret());
    driver.press(KeyCode.DOWN);
    assertEquals(new TextPoint(2, 12), driver.caret());
    driver.press(KeyCode.LEFT);
    driver.press(KeyCode.UP, SHIFT);
    driver.press(KeyCode.UP, SHIFT);
    assertEquals(new Selection(new TextPoint(2, 11), new TextPoint(0, 11)), driver.selection());
    driver.press(KeyCode.UP);
    assertEquals(TextPoint.START, driver.caret());
  }

  @Test
  void movesOverAFoldWithoutOpeningIt() {
    show(NOTE);
    driver.run(() -> editor.fold(1, 3));
    driver.moveTo(1, 12);
    driver.press(KeyCode.RIGHT);
    assertEquals(new TextPoint(4, 0), driver.caret());
    driver.press(KeyCode.UP);
    assertEquals(new TextPoint(1, 0), driver.caret());
    driver.press(KeyCode.DOWN);
    driver.press(KeyCode.LEFT);
    assertEquals(new TextPoint(1, 12), driver.caret());
    assertFalse(driver.displayed().contains(":ID: sample"));
  }

  @Test
  void anArrowGoesToTheEndOfTheSelection() {
    show("one two");
    driver.select(0, 1, 0, 5);
    driver.press(KeyCode.LEFT);
    assertEquals(new TextPoint(0, 1), driver.caret());
    driver.select(0, 5, 0, 1);
    driver.press(KeyCode.RIGHT);
    assertEquals(new TextPoint(0, 5), driver.caret());
  }

  // Editing

  @Test
  void deletesWholeClustersAndLineBreaks() {
    show("e\u0301👍🏿x\r\ny\r\n");
    driver.moveTo(0, 6);
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("e\u0301x\r\ny\r\n", driver.text());
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("x\r\ny\r\n", driver.text());
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("x\r\ny\r\n", driver.text());

    driver.moveTo(0, 1);
    driver.press(KeyCode.DELETE);
    assertEquals("xy\r\n", driver.text());
    driver.moveTo(1, 0);
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("xy", driver.text());
    driver.press(KeyCode.DELETE);
    assertEquals("xy", driver.text());
  }

  @Test
  void deletesWordsAndUpToTheEdgesOfTheLine() {
    Assumptions.assumeTrue(EditorDriver.shortcutIsCommand());
    show("one two three four");
    driver.moveTo(0, 8);
    driver.press(KeyCode.BACK_SPACE, ALT);
    assertEquals("one three four", driver.text());
    driver.press(KeyCode.DELETE, ALT);
    assertEquals("one  four", driver.text());
    driver.press(KeyCode.BACK_SPACE, SHORTCUT);
    assertEquals(" four", driver.text());
    driver.press(KeyCode.DELETE, SHORTCUT);
    assertEquals("", driver.text());
  }

  /** Backspace after a closed drawer must not take the drawer, nor its last line unseen. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aDeletionNextToAFoldOnlyOpensIt(boolean back) {
    show(NOTE);
    driver.run(() -> editor.fold(1, 3));
    driver.moveTo(back ? 4 : 1, back ? 0 : 12);

    KeyCode key = back ? KeyCode.BACK_SPACE : KeyCode.DELETE;
    driver.press(key);
    assertEquals(NOTE, driver.text());
    assertTrue(driver.displayed().contains(":ID: sample"));
    driver.press(key);
    assertEquals(
        back ? NOTE.replace(":END:\n", ":END:") : NOTE.replace("IES:\n", "IES:"), driver.text());
  }

  @Test
  void aNewLineEndsAsTheOneItIsMadeFrom() {
    show("a\r\nb\r\n");
    driver.moveTo(0, 1);
    driver.press(KeyCode.ENTER);
    assertEquals("a\r\n\r\nb\r\n", driver.text());

    driver.run(() -> editor.load("a\r\nb\nc"));
    driver.moveTo(0, 1);
    driver.press(KeyCode.ENTER);
    assertEquals("a\r\n\r\nb\nc", driver.text());
    driver.moveTo(2, 1);
    driver.press(KeyCode.ENTER);
    assertEquals("a\r\n\r\nb\n\nc", driver.text());
    driver.moveTo(4, 1);
    driver.press(KeyCode.ENTER);
    assertEquals("a\r\n\r\nb\n\nc\n", driver.text(), "a last line without a line break");
  }

  @Test
  void copiesCutsAndPastes() {
    show("one\r\ntwo\r\n");
    driver.select(0, 1, 1, 1);
    driver.press(KeyCode.C, SHORTCUT);
    assertEquals("ne\nt", clipboard());
    driver.press(KeyCode.X, SHORTCUT);
    assertEquals("owo\r\n", driver.text());
    driver.press(KeyCode.V, SHORTCUT);
    assertEquals("one\r\ntwo\r\n", driver.text());
    assertEquals(new TextPoint(1, 1), driver.caret());

    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals("owo\r\n", driver.text());
    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals("one\r\ntwo\r\n", driver.text());
    assertEquals(
        new Selection(new TextPoint(0, 1), new TextPoint(1, 1)),
        driver.selection(),
        "undo selects what was selected");
    driver.press(KeyCode.Z, SHORTCUT, SHIFT);
    driver.press(KeyCode.Z, SHORTCUT, SHIFT);
    assertEquals("one\r\ntwo\r\n", driver.text());
  }

  @Test
  void copiesNothingWithoutASelection() {
    show("one");
    setClipboard("kept");
    driver.press(KeyCode.C, SHORTCUT);
    driver.press(KeyCode.X, SHORTCUT);
    assertEquals("kept", clipboard());
    assertEquals("one", driver.text());
  }

  @Test
  void theLineBreaksOfAPasteAreThoseOfTheDocument() {
    show("a\nb\r\n");
    setClipboard("1\r\n2\n3\r4");
    driver.press(KeyCode.V, SHORTCUT);
    assertEquals("1\n2\n3\n4a\nb\r\n", driver.text(), "a mixed document gets \\n");
  }

  @Test
  void undoesARunOfTypingAtOnce() {
    show("");
    driver.type("one two");
    driver.press(KeyCode.ENTER);
    driver.type("three");
    driver.press(KeyCode.BACK_SPACE);
    driver.press(KeyCode.BACK_SPACE);
    driver.press(KeyCode.LEFT);
    driver.type("x");
    assertEquals("one two\nthxr", driver.text());

    for (String state : List.of("one two\nthr", "one two\nthree", "one two\n", "one two", "")) {
      driver.press(KeyCode.Z, SHORTCUT);
      assertEquals(state, driver.text());
    }
    for (int i = 0; i < 5; i++) {
      driver.press(KeyCode.Z, SHORTCUT, SHIFT);
    }
    assertEquals("one two\nthxr", driver.text());
    assertEquals(new TextPoint(1, 3), driver.caret());
  }

  @Test
  void aReplacementElsewhereLeavesTheCaretInItsText() {
    show("one\ntwo\nthree");
    driver.select(1, 1, 2, 2);
    driver.replace(0, 0, 0, 3, "a\nb");
    assertEquals("wo\nth", driver.selectedText());
  }

  @Test
  void readOnlyChangesNothingButSelectsAndCopies() {
    show("one two");
    driver.type("x");
    driver.run(() -> editor.editableProperty().set(false));
    setClipboard("y");

    driver.type("x");
    driver.compose("^", "");
    driver.compose("", "ê");
    for (KeyCode code : List.of(KeyCode.ENTER, KeyCode.BACK_SPACE, KeyCode.DELETE)) {
      driver.press(code);
    }
    driver.press(KeyCode.V, SHORTCUT);
    driver.press(KeyCode.Z, SHORTCUT);
    driver.press(KeyCode.A, SHORTCUT);
    driver.press(KeyCode.X, SHORTCUT);
    assertEquals("xone two", driver.text());
    assertEquals("y", clipboard());
    driver.press(KeyCode.C, SHORTCUT);
    assertEquals("xone two", clipboard());

    driver.run(() -> editor.editableProperty().set(true));
    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals("one two", driver.text());
  }

  // Robustness

  @ParameterizedTest
  @ValueSource(strings = {"", "\n\n\n", "\r\n\r\n", "\r", "\ud83d"})
  void everyActionWorksOnAlmostNothing(String text) {
    show(text);
    for (Motion motion : Motion.values()) {
      driver.run(() -> editor.move(motion, false));
      driver.run(() -> editor.move(motion, true));
    }
    driver.run(() -> editor.moveTo(TextPoint.START));
    driver.type("é");
    driver.press(KeyCode.BACK_SPACE);
    assertEquals(text, driver.text());
    driver.run(editor::selectAll);
    driver.type("x");
    assertEquals("x", driver.text());
    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals(text, driver.text());
  }

  /** Left and right follow the order of the text: see {@link Motion}. */
  @Test
  void rightToLeftTextIsCrossedInTheOrderOfTheText() {
    show("abc שלום עולם 123 def\nשלום");
    int length = HeadlessFx.call(() -> editor.document().line(0).length());
    for (int column = 1; column <= length; column++) {
      driver.press(KeyCode.RIGHT);
      assertEquals(new TextPoint(0, column), driver.caret());
      assertTrue(driver.caretBounds().getHeight() > 5);
    }
    double end = driver.caretBounds().getMinX();
    driver.moveTo(0, 5);
    double insideWord = driver.caretBounds().getMinX();
    driver.moveTo(0, 6);
    assertTrue(driver.caretBounds().getMinX() < insideWord, "the word goes to the left");
    assertTrue(insideWord < end);
    driver.select(0, 2, 1, 2);
    driver.type("x");
    assertEquals("abxום", driver.text());
  }

  @Test
  void controlCharactersAreShownBySignsAndKept() {
    String text = "a\rb\u0000\u2028\u0085\ude00\tc\nnext";
    show(text);
    assertEquals(List.of("a␍b␀\ufffd\ufffd\ufffd\tc", "next"), driver.displayed());
    assertEquals(
        1, (int) HeadlessFx.call(() -> editor.viewport().shown().getFirst().visualLineCount()));
    driver.run(editor::selectAll);
    driver.press(KeyCode.C, SHORTCUT);
    driver.press(KeyCode.V, SHORTCUT);
    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals(text, driver.text());
  }

  private static String clipboard() {
    return HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString());
  }

  private static void setClipboard(String text) {
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString(text);
      Clipboard.getSystemClipboard().setContent(content);
    });
  }
}
