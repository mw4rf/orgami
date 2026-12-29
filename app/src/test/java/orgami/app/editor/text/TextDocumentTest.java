package orgami.app.editor.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TextDocumentTest {
  private static final String TEXT = "zero\none\ntwo\nthree\nfour";

  private final TextDocument document = new TextDocument();

  @BeforeEach
  void load() {
    document.load(TEXT);
  }

  // The text

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "\n",
        "\r\n",
        "\n\n\n",
        "\r\n\n\r\n",
        "a",
        "a\n",
        "a\r\nb",
        "a\r\nb\nc\r\n",
        "a\rb\r",
        "\r\r\n\n\r",
        "\ttab\u0000\u0007\u000b\f\u0085\u2028\u2029\ufeff",
        "lone \ud83d and \ude00 surrogates \ude00\ud83d",
        "e\u0301 👩🏽‍🚀 שלום"
      })
  void theTextIsWhatWasLoaded(String text) {
    document.load(text);

    assertEquals(text, document.text());
    assertEquals(text.length(), document.length());
    assertEquals(text.chars().filter(c -> c == '\n').count() + 1, document.lineCount());
    assertEquals(text, document.text(TextPoint.START, document.end()));
  }

  @Test
  void newLinesEndAsAllTheOthersDo() {
    assertEquals("\n", newLineOf("a\nb"));
    assertEquals("\r\n", newLineOf("a\r\nb"));
    assertEquals("\r\n", newLineOf("a\r\n"));
    assertEquals("\n", newLineOf("a\r\nb\nc"));
    assertEquals("\n", newLineOf("a"));
    assertEquals("\n", newLineOf("a\rb"));
    document.load("a", "\r\n");
    assertEquals("\r\n", document.newLineAt(document.lineCount() - 1));

    assertEquals("x\r\ny\r\nz\r\n", document.withOwnLineBreaks("x\ny\r\nz\r", 0));
    document.load("a\nb");
    assertEquals("x\ny\nz\n", document.withOwnLineBreaks("x\ny\r\nz\r", 0));
  }

  private String newLineOf(String text) {
    document.load(text);
    return document.newLineAt(document.lineCount() - 1);
  }

  @Test
  void offsetsAndPlacesCorrespond() {
    document.load("ab\r\n\nc");

    assertEquals(new TextPoint(0, 2), document.pointAt(2));
    assertEquals(new TextPoint(0, 2), document.pointAt(3), "inside the line break");
    assertEquals(new TextPoint(1, 0), document.pointAt(4));
    assertEquals(new TextPoint(2, 0), document.pointAt(5));
    assertEquals(new TextPoint(2, 1), document.pointAt(99));
    assertEquals(TextPoint.START, document.pointAt(-1));
    for (int offset : new int[] {0, 1, 2, 4, 5, 6}) {
      assertEquals(offset, document.offsetOf(document.pointAt(offset)));
    }
  }

  /** A line feed typed after a lone carriage return makes one line break of the two. */
  @Test
  void aLineBreakMadeOfTwoEditsIsUndone() {
    document.load("a\rb\nc");

    TextPoint after = replace(0, 2, 0, 2, "\n");
    assertEquals("a\r\nb\nc", document.text());
    assertEquals("a", document.line(0));
    assertEquals(new TextPoint(1, 0), after);
    document.undo();
    assertEquals("a\rb\nc", document.text());
    assertEquals("a\rb", document.line(0));
    document.redo();
    assertEquals("a\r\nb\nc", document.text());
  }

  @Test
  void anEditKeepsTheObjectsOfTheOtherLines() {
    TextLine before = document.lineAt(0);
    TextLine edited = document.lineAt(1);
    TextLine after = document.lineAt(2);

    replace(1, 1, 1, 1, "\n");

    assertSame(before, document.lineAt(0));
    assertNotSame(edited, document.lineAt(1));
    assertSame(after, document.lineAt(3));
  }

  @Test
  void whatDescribesADocumentHoldsNoText() {
    assertEquals("TextDocument[lines=5]", document.toString());
    assertEquals("TextLine[length=4]", document.lineAt(0).toString());
  }

  // The history

  @Test
  void aRunOfTypingIsOneStep() {
    type("a", "b", " ", "c");
    assertEquals("ab czero", document.line(0));

    document.undo();
    assertEquals(TEXT, document.text());
    document.redo();
    assertEquals("ab czero", document.line(0));
  }

  @Test
  void aLongRunIsCutBeforeAWord() {
    String typed = "a sentence of several words and more of them, all in one run";
    type(typed.split(""));

    List<String> states = new ArrayList<>();
    while (document.canUndo()) {
      states.add(document.line(0).substring(0, document.line(0).length() - 4));
      document.undo();
    }
    assertEquals(
        List.of(typed, "a sentence of several words and more of them, ", "a sentence of several "),
        states);
    assertEquals(TEXT, document.text());
  }

  @Test
  void aStepEndsWhereItIsSealedAndWhereTheKindChanges() {
    type("a", "b");
    document.seal();
    replace(0, 2, 0, 2, "c", EditKind.TYPING);
    replace(0, 2, 0, 3, "", EditKind.ERASING_BACK);
    replace(0, 1, 0, 2, "", EditKind.ERASING_BACK);

    assertEquals("azero", document.line(0));
    document.undo();
    assertEquals("abczero", document.line(0));
    document.undo();
    assertEquals("abzero", document.line(0));
    document.undo();
    assertEquals(TEXT, document.text());
    assertTrue(document.undo().isEmpty());
  }

  @Test
  void deletionsForwardAreOneStep() {
    replace(1, 0, 1, 1, "", EditKind.ERASING_FORWARD);
    replace(1, 0, 1, 1, "", EditKind.ERASING_FORWARD);
    replace(1, 0, 1, 1, "", EditKind.ERASING_FORWARD);
    replace(1, 0, 2, 0, "", EditKind.ERASING_FORWARD);
    assertEquals("zero\ntwo\nthree\nfour", document.text());

    document.undo();
    assertEquals(TEXT, document.text());
  }

  @Test
  void theEditsOfAnActionAreOneStep() {
    Selection before = Selection.at(new TextPoint(2, 1));
    document.asOneStep(() -> {
      document.replace(new TextPoint(0, 0), new TextPoint(0, 4), "0", before);
      document.replace(new TextPoint(1, 0), new TextPoint(2, 0), "", Selection.START);
    });
    assertEquals("0\ntwo\nthree\nfour", document.text());

    assertEquals(before, document.undo().orElseThrow());
    assertEquals(TEXT, document.text());
    assertFalse(document.canUndo());
    assertEquals(Selection.at(new TextPoint(1, 0)), document.redo().orElseThrow());
    assertEquals("0\ntwo\nthree\nfour", document.text());
  }

  @Test
  void anEditForgetsWhatWasUndone() {
    type("a");
    document.undo();
    assertTrue(document.canRedo());
    replace(1, 0, 1, 0, "x");
    assertFalse(document.canRedo());
  }

  @Test
  void aReplacementByTheSameTextIsNoStep() {
    replace(0, 0, 0, 4, "zero");
    assertFalse(document.canUndo());
  }

  @Test
  void theHistoryForgetsItsOldestStepsButNeverTheLast() {
    TextDocument small = new TextDocument(1_000);
    small.load("");
    for (int i = 0; i < 100; i++) {
      small.replace(TextPoint.START, TextPoint.START, "0123456789", Selection.START);
    }
    assertEquals(1_000 / (10 + 64), small.undoSteps());

    small.replace(TextPoint.START, TextPoint.START, "x".repeat(5_000), Selection.START);
    assertEquals(1, small.undoSteps());
    small.undo();
    assertEquals(1_000, small.length());
    small.redo();
    assertEquals(6_000, small.length());
  }

  @Test
  void undoesAndRedoesARandomSequence() {
    Random random = new Random(7);
    document.load("zero\r\none\n\rtwo\r\n\nthree\r");
    List<String> states = new ArrayList<>(List.of(document.text()));
    for (int i = 0; i < 500; i++) {
      TextPoint one = randomPoint(random);
      TextPoint two = randomPoint(random);
      String text = List.of("", "x", "a\nb", "\n", "\r\n", "\r", "\ud83d").get(random.nextInt(7));
      boolean ordered = one.compareTo(two) <= 0;
      StringBuilder expected = new StringBuilder(document.text());
      TextPoint start = ordered ? one : two;
      TextPoint end = ordered ? two : one;
      expected.replace(document.offsetOf(start), document.offsetOf(end), text);
      if (random.nextInt(3) == 0 && document.lineCount() > 2) {
        document.fold(0, 1);
      }
      boolean same = document.text(start, end).equals(text);
      TextPoint after = document.replace(start, end, text, Selection.at(start));
      assertEquals(after, document.clamp(after));
      assertEquals(expected.toString(), document.text());
      assertModelIsThatOfAReload();
      if (!same) {
        states.add(document.text());
      }
    }
    for (int i = states.size() - 2; i >= 0; i--) {
      document.undo();
      assertEquals(states.get(i), document.text());
      assertModelIsThatOfAReload();
    }
    for (int i = 1; i < states.size(); i++) {
      document.redo();
      assertEquals(states.get(i), document.text());
    }
  }

  private void assertModelIsThatOfAReload() {
    TextDocument reloaded = new TextDocument();
    reloaded.load(document.text());
    assertEquals(reloaded.lineCount(), document.lineCount());
    for (int line = 0; line < document.lineCount(); line++) {
      assertEquals(reloaded.lineAt(line).content(), document.lineAt(line).content());
      assertEquals(reloaded.lineAt(line).ending(), document.lineAt(line).ending());
    }
    assertEquals(
        document.lineCount() - 1,
        document.lineOfRow(document.rowCount() - 1)
            + document.foldOf(document.lineOfRow(document.rowCount() - 1)).stream()
                .map(last -> last - document.lineOfRow(document.rowCount() - 1))
                .sum());
  }

  private TextPoint randomPoint(Random random) {
    int line = random.nextInt(document.lineCount());
    return new TextPoint(line, random.nextInt(document.line(line).length() + 1));
  }

  // Marks

  @Test
  void marksFollowTheText() {
    Mark before = document.mark(new TextPoint(2, 1), false);
    Mark after = document.mark(new TextPoint(2, 1), true);
    Mark later = document.mark(new TextPoint(3, 2), false);

    replace(2, 1, 2, 1, "x\ny");
    assertEquals(new TextPoint(2, 1), document.pointOf(before));
    assertEquals(new TextPoint(3, 1), document.pointOf(after));
    assertEquals(new TextPoint(4, 2), document.pointOf(later));

    replace(0, 0, 2, 0, "");
    assertEquals(new TextPoint(0, 1), document.pointOf(before));
    replace(0, 0, 1, 0, "new ");
    assertEquals(new TextPoint(0, 0), document.pointOf(before));
    assertEquals(new TextPoint(0, 5), document.pointOf(after));

    document.release(later);
    replace(0, 0, 0, 0, "\n");
    assertEquals(new TextPoint(1, 2), document.pointOf(later));
  }

  @Test
  void aMarkInsideWhatIsReplacedGoesToAnEnd() {
    Mark back = document.mark(new TextPoint(1, 1), false);
    Mark forward = document.mark(new TextPoint(1, 1), true);

    replace(0, 2, 2, 1, "--");

    assertEquals(new TextPoint(0, 2), document.pointOf(back));
    assertEquals(new TextPoint(0, 4), document.pointOf(forward));
  }

  // Folds

  @Test
  void hidesTheLinesOfAFold() {
    document.fold(1, 3);

    assertEquals(List.of(0, 1, 4), shownLines());
    assertEquals(1, document.rowOfLine(2));
    assertTrue(document.isHidden(3));
    assertFalse(document.isHidden(1));
    assertEquals(OptionalInt.of(3), document.foldOf(1));
    assertEquals(TEXT, document.text());
    assertThrows(IllegalArgumentException.class, () -> document.fold(3, 5));
    assertThrows(IllegalArgumentException.class, () -> document.fold(3, 3));
  }

  @Test
  void aFoldInsideAnotherStaysWhenTheOuterOneOpens() {
    document.fold(1, 2);
    document.fold(0, 3);
    assertEquals(List.of(0, 4), shownLines());

    assertTrue(document.unfold(0));
    assertEquals(List.of(0, 1, 3, 4), shownLines());

    document.fold(0, 3);
    assertTrue(document.reveal(2));
    assertEquals(List.of(0, 1, 2, 3, 4), shownLines());
    assertFalse(document.reveal(2));
  }

  @Test
  void keepsAFoldThatAnEditDoesNotCover() {
    document.fold(1, 3);

    replace(0, 0, 0, 0, "new\n");
    assertEquals(List.of(0, 1, 2, 5), shownLines());
    replace(2, 0, 2, 3, "ONE");
    assertEquals(List.of(0, 1, 2, 5), shownLines());
    replace(3, 1, 3, 1, "\n");
    assertEquals(List.of(0, 1, 2, 6), shownLines());
    replace(2, 0, 2, 0, "above\n");
    assertEquals(List.of(0, 1, 2, 3, 7), shownLines());
    replace(1, 0, 3, 0, "");
    assertEquals(List.of(0, 1, 5), shownLines());
  }

  @Test
  void opensAFoldWhoseHeaderIsBrokenOrPartlyReplaced() {
    document.fold(1, 3);
    replace(1, 3, 1, 3, "\n");
    assertEquals(6, document.rowCount());

    load();
    document.fold(1, 3);
    replace(1, 1, 4, 1, "-");
    assertEquals("zero\no-our", document.text());
    assertEquals(2, document.rowCount());
    document.undo();
    assertEquals(TEXT, document.text());
    assertEquals(5, document.rowCount());
  }

  private TextPoint replace(int line, int column, int endLine, int endColumn, String text) {
    return replace(line, column, endLine, endColumn, text, EditKind.OTHER);
  }

  private TextPoint replace(
      int line, int column, int endLine, int endColumn, String text, EditKind kind) {
    return document.replace(
        new TextPoint(line, column),
        new TextPoint(endLine, endColumn),
        text,
        Selection.at(new TextPoint(line, column)),
        kind);
  }

  /** Types at the start of the first line. */
  private void type(String... characters) {
    TextPoint at = TextPoint.START;
    for (String character : characters) {
      at = document.replace(at, at, character, Selection.at(at), EditKind.TYPING);
    }
  }

  private List<Integer> shownLines() {
    List<Integer> lines = new ArrayList<>();
    for (int row = 0; row < document.rowCount(); row++) {
      lines.add(document.lineOfRow(row));
    }
    return lines;
  }
}
