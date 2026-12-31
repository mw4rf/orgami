package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Typeface;

/** A paragraph that is cut by hand in the file is written as one text that flows. */
@ExtendWith(HeadlessFx.class)
@ParameterizedClass
@EnumSource(Typeface.class)
class JoinedParagraphTest {
  /** Invented; cut by hand, with an item whose lines have a margin. */
  private static final String TEXT =
      """
      The scaffold is up on the south side, and the first beams of the roof
      are there. The carpenter comes back on Thursday with the long ones, if
      the road is dry by then; the crane cannot turn in the yard before the
      gravel is down.

      - The floor of the kitchen is too low by the width of two fingers, so
        that the door to the garden would not open once the tiles are laid,
        whatever the mason says
      - Short
      Last words.
      """;

  private static final String PARAGRAPH = TEXT.substring(0, TEXT.indexOf("\n\n"));

  @Parameter private Typeface typeface;
  private EditorDriver driver;

  private OrgMode mode;

  private void open(String text) {
    driver = EditorDriver.show("");
    HeadlessFx.run(() -> {
      typeface.applyTo(driver.scene);
      mode = OrgMode.install(driver.editor, OrgSample.SETTINGS);
      driver.editor.load(text);
      driver.editor.setPage(true, null);
      mode.setPage(true);
    });
    HeadlessFx.awaitLayout(driver.scene);
  }

  private RowView row(int line) {
    return driver.rows().stream().filter(one -> one.text().has(line)).findFirst().orElseThrow();
  }

  /** The first and the last line of each visible row. */
  private List<String> shownLines() {
    return driver.rows().stream()
        .map(row -> row.text().firstLine() + "-" + row.text().lastLine())
        .toList();
  }

  /** Those of every row, from the top to the end: the last ones may be below the window. */
  private List<String> allLines() {
    Set<String> all = new LinkedHashSet<>();
    while (all.addAll(shownLines())) {
      driver.run(() -> driver.editor.viewport().scrollBy(EditorDriver.HEIGHT / 2));
    }
    return List.copyOf(all);
  }

  private void resize(double width) {
    HeadlessFx.run(() -> driver.scene.getWindow().setWidth(width));
    HeadlessFx.awaitLayout(driver.scene);
  }

  private int offset() {
    TextPoint caret = driver.caret();
    return HeadlessFx.call(() -> driver.editor.document().offsetOf(caret));
  }

  private TextPoint point(int offset) {
    return HeadlessFx.call(() -> driver.editor.document().pointAt(offset));
  }

  private void moveTo(int offset) {
    driver.run(() -> driver.editor.moveTo(driver.editor.document().pointAt(offset)));
  }

  private double middleOfCaret() {
    Rectangle2D bar = driver.caretBounds();
    return (bar.getMinY() + bar.getMaxY()) / 2;
  }

  /** The offsets that the drawn lines of the row of a line start at, and the end of the last. */
  private List<Integer> drawn(int line) {
    RowView row = row(line);
    return HeadlessFx.call(() -> {
      List<Integer> starts = new ArrayList<>();
      for (int i = 0; i < row.visualLineCount(); i++) {
        starts.add(driver.editor.document().offsetOf(row.text().point(row.startOfVisualLine(i))));
      }
      starts.add(driver.editor.document().offsetOf(row.text().point(row.text().length())));
      return starts;
    });
  }

  // --- What is joined ------------------------------------------------------------

  @Test
  void theLinesOfAParagraphAndOfAnItemAreOneRow() {
    open(TEXT);
    assertEquals(List.of("0-3", "4-4", "5-7", "8-8", "9-9", "10-10"), shownLines());
    assertEquals(PARAGRAPH.replace('\n', ' '), driver.displayed().getFirst());
    assertTrue(drawn(0).size() < 5, "as wide as the page");
  }

  @Test
  void whatThePageToReadKeepsApartStaysApart() {
    open(
        """
        One
        two \\\\
        three
        four
        #+begin_verse
        a
        b
        #+end_verse
        #+begin_quote
        c
        d
        #+end_quote
        #+begin_src sh
        e
        f
        #+end_src
        | g |
        | h |
        : i
        : j
        #+name: k
        Text
        1. l
        2. m
        n
        # o
        p
        * q
        r
        ** s
        """);
    assertEquals(
        List.of(
            "0-1", "2-3", "4-4", "5-5", "6-6", "7-7", "8-8", "9-10", "11-11", "12-12", "13-13",
            "14-14", "15-15", "16-16", "17-17", "18-18", "19-19", "20-20", "21-21", "22-22",
            "23-23", "24-24", "25-25", "26-26", "27-27", "28-28", "29-29", "30-30"),
        allLines());
  }

  @Test
  void aVeryLongParagraphIsSeveralRowsAsOnThePageToRead() {
    open(IntStream.range(0, 90).mapToObj(i -> "w" + i).collect(Collectors.joining("\n")));
    assertEquals(List.of("0-39", "40-79", "80-89"), shownLines());
  }

  /** {@code ui.page.keep_line_breaks}, also while the page is written. */
  @Test
  void theLinesStayApartIfThePreferencesSaySo() {
    open(TEXT);
    moveTo(TEXT.indexOf("gravel"));
    double height = driver.caretBounds().getHeight();
    driver.run(() -> mode.setKeepsLineBreaks(true));
    assertTrue(
        driver.rows().stream().allMatch(row -> row.text().firstLine() == row.text().lastLine()));
    assertEquals(TEXT.indexOf("gravel"), offset());
    assertEquals(height, driver.caretBounds().getHeight(), 0.5);
    driver.press(KeyCode.UP);
    assertEquals(2, driver.caret().line());
    driver.run(() -> mode.setKeepsLineBreaks(false));
    assertEquals(List.of("0-3", "4-4", "5-7", "8-8", "9-9", "10-10"), shownLines());
    assertEquals(TEXT, driver.text());
  }

  @Test
  void theSourceHasOneRowForEachLine() {
    driver = EditorDriver.show(TEXT);
    driver.run(() -> OrgMode.install(driver.editor, OrgSample.SETTINGS));
    assertEquals(11, driver.rows().size());
    assertTrue(
        driver.rows().stream().allMatch(row -> row.text().firstLine() == row.text().lastLine()));
  }

  // --- The keys --------------------------------------------------------------------

  @Test
  void theCaretWalksEveryPlaceAndComesBack() {
    open(TEXT);
    moveTo(0);
    HeadlessFx.run(() -> {
      EditorControl editor = driver.editor;
      for (int at = 0; at < TEXT.length(); at++) {
        assertEquals(at, editor.document().offsetOf(editor.selection().caret()));
        driver.pressNow(KeyCode.RIGHT);
      }
      for (int at = TEXT.length(); at > 0; at--) {
        assertEquals(at, editor.document().offsetOf(editor.selection().caret()));
        driver.pressNow(KeyCode.LEFT);
      }
    });
    assertEquals(0, offset());
  }

  @Test
  void theCaretGoesForwardOnTheScreenToo() {
    open(TEXT);
    double x = -1;
    double y = -1;
    for (int at = 0; at <= PARAGRAPH.length(); at++) {
      moveTo(at);
      Rectangle2D bar = driver.caretBounds();
      assertTrue(bar.getMinY() > y || bar.getMinY() == y && bar.getMinX() > x, "at " + at);
      assertTrue(bar.getHeight() > 10 && bar.getHeight() < 40, "one line high at " + at);
      x = bar.getMinX();
      y = bar.getMinY();
    }
  }

  @Test
  void upAndDownGoByTheLinesDrawn() {
    open(TEXT);
    List<Integer> starts = drawn(0);
    moveTo(starts.getFirst() + 12);
    double x = driver.caretBounds().getMinX();
    for (int i = 1; i < starts.size() - 1; i++) {
      driver.press(KeyCode.DOWN);
      assertTrue(offset() >= starts.get(i) && offset() < starts.get(i + 1), "drawn line " + i);
      if (starts.get(i + 1) - starts.get(i) > 20) {
        assertEquals(x, driver.caretBounds().getMinX(), 8);
      }
    }
    driver.press(KeyCode.DOWN);
    driver.press(KeyCode.DOWN);
    assertEquals(5, driver.caret().line(), "past the blank line");
    driver.press(KeyCode.UP);
    for (int i = starts.size() - 2; i >= 0; i--) {
      driver.press(KeyCode.UP);
      assertTrue(offset() >= starts.get(i) && offset() < starts.get(i + 1), "drawn line " + i);
    }
    assertEquals(12, offset());
  }

  @Test
  void theEndsAreThoseOfTheDrawnLine() {
    open(TEXT);
    List<Integer> starts = drawn(0);
    moveTo(starts.get(1) + 10);
    double y = middleOfCaret();
    driver.lineEnd();
    assertEquals(y, middleOfCaret(), 1);
    assertEquals(starts.get(2), offset());
    driver.lineEnd();
    assertEquals(starts.get(2), offset(), "it is there already");
    driver.lineStart();
    assertEquals(starts.get(1), offset());
    assertEquals(y, middleOfCaret(), 1);
  }

  /** The text wraps just at the line break for some width: End stays before it. */
  @ParameterizedTest
  @ValueSource(strings = {"", "  "})
  void theEndOfALineThatWrapsAtItsBreakIsBeforeTheBreak(String margin) {
    String first = margin.isEmpty() ? "" : "- ";
    open(first + "word ".repeat(9).strip() + "\n" + margin + "incomprehensibilities of it all\n");
    int at = first.length() + 44;
    // As wide as the first words are, but not with the long one after them.
    int width = 250;
    resize(width);
    while (drawn(0).get(1) < at + 1 + margin.length() && width < EditorDriver.WIDTH) {
      width += 20;
      resize(width);
    }
    assertEquals(at + 1 + margin.length(), drawn(0).get(1), "wraps at the break");
    moveTo(first.length() + 7);
    double y = middleOfCaret();
    driver.lineEnd();
    assertEquals(at, offset());
    assertEquals(y, middleOfCaret(), 1);
    driver.press(KeyCode.DOWN);
    driver.lineStart();
    assertEquals(at + 1 + margin.length(), offset());
    // A click far to the right of the line stays on it, too.
    driver.click(new Point2D(width - 10, y), 1, false);
    assertEquals(at, offset());
    driver.type("!");
    assertTrue(driver.text().contains("word!\n" + margin + "incompr"), driver.text());
  }

  // --- The pointer --------------------------------------------------------------------

  @Test
  void aClickAtAWordGoesToThatWordInItsLine() {
    open(TEXT);
    for (String word : List.of("carpenter", "Thursday", "the road", "gravel", "door", "mason")) {
      int at = TEXT.indexOf(word);
      TextPoint wanted = point(at + 2);
      moveTo(TEXT.length());
      driver.click(driver.pointOf(wanted.line(), wanted.column()), 1, false);
      assertEquals(wanted, driver.caret(), word);
      driver.click(driver.pointOf(wanted.line(), wanted.column()), 2, false);
      assertEquals(word.replaceAll(" .*", ""), driver.selectedText(), word);
    }
  }

  @Test
  void aClickWhereTheCaretIsLeavesItThere() {
    open(TEXT);
    for (int width : new int[] {700, 520, 430}) {
      resize(width);
      HeadlessFx.run(() -> {
        EditorControl editor = driver.editor;
        for (int at = 0; at <= TEXT.length(); at++) {
          TextPoint place = editor.document().pointAt(at);
          boolean inMargin = (place.line() == 6 || place.line() == 7) && place.column() < 2;
          boolean inMark = (place.line() == 5 || place.line() == 8) && place.column() < 2;
          if (!inMargin && !inMark) {
            editor.moveTo(place);
            Rectangle2D bar = editor.viewport().caretBounds();
            double y = (bar.getMinY() + bar.getMaxY()) / 2;
            TextPoint found = editor.viewport().placeAt(bar.getMinX() + 1, y).point();
            assertEquals(place, found, "at " + at + ", " + width + " wide");
          }
        }
      });
    }
  }

  @Test
  void aTripleClickTakesTheParagraph() {
    open(TEXT);
    Point2D at = driver.pointOf(2, 8);
    driver.click(at, 1, false);
    driver.click(at, 2, false);
    driver.click(at, 3, false);
    assertEquals(PARAGRAPH + "\n", driver.selectedText());
  }

  @Test
  void aDragGoesOverTheBreaks() {
    open(TEXT);
    Point2D from = driver.pointOf(0, 60);
    Point2D to = driver.pointOf(2, 5);
    driver.run(() -> {
      driver.mouse(MouseEvent.MOUSE_PRESSED, from, MouseButton.PRIMARY, 1, false);
      driver.mouse(MouseEvent.MOUSE_DRAGGED, to, MouseButton.PRIMARY, 1, false);
      driver.mouse(MouseEvent.MOUSE_RELEASED, to, MouseButton.PRIMARY, 1, false);
    });
    int start = 60;
    int end = TEXT.indexOf("the road") + 5;
    assertEquals(TEXT.substring(start, end), driver.selectedText());
  }

  // --- Editing ------------------------------------------------------------------------

  @Test
  void typingNeverFillsTheFileAgain() {
    open(TEXT);
    int at = TEXT.indexOf("comes back");
    moveTo(at);
    String typed = "never, or so it seems to those who wait here since the spring, ";
    driver.type(typed);
    assertEquals(TEXT.substring(0, at) + typed + TEXT.substring(at), driver.text());
    assertEquals(at + typed.length(), offset());
    assertEquals("0-3", shownLines().getFirst());
  }

  @Test
  void backspaceAtTheBreakJoinsAndEnterSplits() {
    open(TEXT);
    int start = TEXT.indexOf("are there");
    moveTo(start);
    driver.press(KeyCode.BACK_SPACE);
    String joined = TEXT.replace("roof\nare", "roofare");
    assertEquals(joined, driver.text());
    assertEquals(start - 1, offset());
    assertEquals("0-2", shownLines().getFirst());
    driver.press(KeyCode.ENTER);
    assertEquals(TEXT, driver.text());
    assertEquals(start, offset());
    driver.press(KeyCode.ENTER);
    assertEquals(TEXT.replace("roof\nare", "roof\n\nare"), driver.text());
    assertEquals(List.of("0-0", "1-1", "2-4"), shownLines().subList(0, 3));
  }

  @Test
  void aSelectionOverTheBreakIsCutAndPasted() {
    open(TEXT);
    int from = TEXT.indexOf("the roof");
    int to = TEXT.indexOf("The carpenter");
    TextPoint start = point(from);
    TextPoint end = point(to);
    driver.select(start.line(), start.column(), end.line(), end.column());
    assertEquals("the roof\nare there. ", driver.selectedText());
    driver.press(KeyCode.X, Modifier.SHORTCUT);
    assertEquals(TEXT.substring(0, from) + TEXT.substring(to), driver.text());
    driver.press(KeyCode.V, Modifier.SHORTCUT);
    assertEquals(TEXT, driver.text());
    assertEquals(to, offset());
  }

  @Test
  void aTextIsComposedInALineOfTheParagraph() {
    open(TEXT);
    int at = TEXT.indexOf("Thursday");
    moveTo(at);
    driver.compose("ab", "", 1);
    assertTrue(driver.displayed().getFirst().contains("on abThursday"));
    assertEquals(TEXT, driver.text());
    double height = driver.caretBounds().getHeight();
    assertTrue(height > 10 && height < 40);
    // What follows keeps its places.
    TextPoint after = point(TEXT.indexOf("gravel"));
    Point2D there = driver.pointOf(after.line(), after.column());
    assertEquals(
        after,
        HeadlessFx.call(
            () -> driver.editor.viewport().placeAt(there.getX(), there.getY()).point()));
    driver.compose("", "ab");
    assertEquals(new StringBuilder(TEXT).insert(at, "ab").toString(), driver.text());
  }

  // --- The rest --------------------------------------------------------------------------

  @Test
  void aScreenReaderHasTheLinesOfTheText() {
    open(TEXT);
    HeadlessFx.run(() -> {
      EditorControl editor = driver.editor;
      assertEquals(TEXT, editor.queryAccessibleAttribute(AccessibleAttribute.TEXT));
      int at = TEXT.indexOf("gravel");
      assertEquals(3, editor.queryAccessibleAttribute(AccessibleAttribute.LINE_FOR_OFFSET, at));
      Bounds[] boxes =
          (Bounds[])
              editor.queryAccessibleAttribute(
                  AccessibleAttribute.BOUNDS_FOR_RANGE, at, at + "gravel".length() - 1);
      assertEquals(1, boxes.length);
      Point2D inside = new Point2D(boxes[0].getMinX() + 1, boxes[0].getCenterY());
      assertEquals(
          at, editor.queryAccessibleAttribute(AccessibleAttribute.OFFSET_AT_POINT, inside));
      Bounds caret = editor.localToScreen(new BoundingBox(0, 0, 1, 1));
      assertTrue(boxes[0].getMinY() > caret.getMinY() + 20, "not on the first line drawn");
    });
  }

  @Test
  void thePicturesOfItsLinesAreBelowTheParagraph() {
    open(TEXT);
    IntFunction<LinePicture> picture =
        line -> new LinePicture.Drawn(new WritableImage(4, 4), 100, 50, "of line " + line);
    driver.run(() ->
        driver.editor.setPictures(
            (_, line, _) -> line == 1 || line == 3 ? List.of(picture.apply(line)) : List.of()));
    RowView row = row(0);
    assertEquals(
        List.of("of line 1", "of line 3"),
        HeadlessFx.call(
            () -> row.pictureNodes().stream().map(node -> node.getAccessibleText()).toList()));
    moveTo(TEXT.indexOf("gravel"));
    double height = driver.caretBounds().getHeight();
    assertTrue(height > 10 && height < 40);
  }

  @Test
  void theMarksOfAParagraphAreShownTogether() {
    open("One *bold* word\nand /another/ one.\n\nApart.\n");
    driver.moveTo(3, 0);
    assertFalse(marksShown());
    moveTo(2);
    assertTrue(marksShown());
    driver.press(KeyCode.DOWN);
    driver.press(KeyCode.DOWN);
    assertEquals(3, driver.caret().line());
    assertFalse(marksShown());
  }

  private boolean marksShown() {
    RowView row = row(0);
    return HeadlessFx.call(() ->
        EditorDriver.runs(row)
            .filter(run -> run.getText().equals("*") || run.getText().equals("/"))
            .allMatch(run -> run.getLayoutBounds().getWidth() > 2));
  }

  @Test
  void theCaretIsBroughtInSightInALongParagraph() {
    String filled =
        IntStream.range(0, 160)
            .mapToObj(
                i -> "Line " + i + " of a paragraph that somebody has cut by hand in the file")
            .collect(Collectors.joining("\n"));
    open(filled);
    for (int line : new int[] {159, 70, 39, 40, 0, 119, 120}) {
      driver.moveTo(line, 8);
      Rectangle2D bar = driver.caretBounds();
      assertTrue(bar.getMinY() >= 0 && bar.getMaxY() <= EditorDriver.HEIGHT, "line " + line);
      assertTrue(bar.getHeight() > 0, "line " + line);
      driver.click(driver.pointOf(line, 8), 1, false);
      assertEquals(new TextPoint(line, 8), driver.caret());
    }
  }

  @Test
  void theRowAtTheTopMayBecomeAPartOfTheOneAbove() {
    String filled =
        IntStream.range(0, 30)
            .mapToObj(
                i -> "Line " + i + " of a paragraph that somebody has cut by hand in the file")
            .collect(Collectors.joining("\n"));
    String text = filled + "\n\n" + filled + "\n\n" + filled;
    open(text);
    for (int width : new int[] {700, 610, 520, 430}) {
      resize(width);
      for (int from : new int[] {0, 2}) {
        // With the end of the paragraph above, too, so that the text starts inside a line.
        driver.run(() -> driver.editor.load(text));
        driver.moveTo(40, 4);
        driver.run(() -> driver.editor.showCaretAt(100));
        assertEquals(100, driver.caretBounds().getMinY(), 1);
        RowView before = row(31);
        assertTrue(before.getLayoutY() < 0, "it begins above the window");
        double y = before.getLayoutY();
        int kept = driver.editor.document().line(29).length() - from;
        driver.replace(29, kept, 31, 0, from == 0 ? "\n" : "");
        TextPoint start = from == 0 ? new TextPoint(30, 0) : new TextPoint(29, kept);
        RowView after = row(start.line());
        assertEquals(0, after.text().firstLine());
        assertEquals(start.line() + 9, driver.caret().line());
        assertEquals(
            y, after.getLayoutY() + HeadlessFx.call(() -> after.topOf(start)), 2, width + " wide");
      }
    }
  }
}
