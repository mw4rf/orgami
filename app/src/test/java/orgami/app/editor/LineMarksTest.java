package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.LineMarks.Former;
import orgami.app.editor.LineMarks.Kind;
import orgami.app.editor.LineMarks.Label;
import orgami.app.editor.LineMarks.Mark;
import orgami.app.editor.LineMarks.Piece;
import orgami.app.editor.LineMarks.Range;
import orgami.app.editor.LineMarks.Removed;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;
import orgami.app.theme.Theme;
import orgami.engine.preferences.InterfacePreferences;

/** The marks of changes: beside the lines, between them, and never in the text. */
@ExtendWith(HeadlessFx.class)
class LineMarksTest {
  private static final String TEXT = "One line\nTwo lines\nThree lines\nFour lines";

  private static Removed gone(int first, String... lines) {
    return new Removed(
        first < lines.length ? Optional.of("Removed") : Optional.empty(),
        Stream.of(lines).map(line -> new Former(List.of(new Piece(line, true)))).toList(),
        first,
        List.of(7));
  }

  private static Mark removed(Removed... removed) {
    return new Mark(Optional.empty(), true, List.of(), List.of(), List.of(removed));
  }

  private static Mark added(int start, int end) {
    return new Mark(
        Optional.of(Kind.CHANGED), false, List.of(new Range(start, end)), List.of(), List.of());
  }

  private static Mark labelled(String... labels) {
    return new Mark(
        Optional.empty(),
        false,
        List.of(),
        Stream.of(labels).map(text -> new Label(text, "spoken " + text)).toList(),
        List.of());
  }

  /** Marks for the lines of {@link #TEXT}: something gone before the third, and after the last. */
  private static LineMarks between() {
    return LineMarks.of(
        List.of(
            LineMarks.PLAIN,
            added(4, 9),
            removed(gone(2, "Gone one", "Gone two")),
            LineMarks.PLAIN,
            removed(gone(1, "* Entry", "Its text"))));
  }

  private static EditorDriver show(String text, LineMarks marks) {
    EditorDriver driver = EditorDriver.show(text);
    driver.run(() -> driver.editor.setMarks(marks));
    return driver;
  }

  private static List<MarkNodes.Between> blocks(EditorDriver driver) {
    return HeadlessFx.call(() -> driver.editor.viewport().betweenShown());
  }

  private static Bounds place(Node node) {
    return HeadlessFx.call(() -> node.localToScene(node.getLayoutBounds()));
  }

  @Test
  void whatIsGoneStandsBetweenTheLinesAndIsNoText() {
    EditorDriver driver = show(TEXT, between());
    assertEquals(TEXT, driver.text());
    List<RowView> rows = driver.rows();
    assertEquals(4, rows.size());
    List<MarkNodes.Between> blocks = blocks(driver);
    assertEquals(2, blocks.size());
    assertTrue(place(blocks.get(0)).getMinY() >= place(rows.get(1)).getMaxY() - 1);
    assertTrue(place(blocks.get(0)).getMaxY() <= place(rows.get(2)).getMinY() + 1);
    assertTrue(place(blocks.get(1)).getMinY() >= place(rows.get(3)).getMaxY() - 1);
    driver.run(() -> driver.editor.setMarks(LineMarks.NONE));
    assertTrue(blocks(driver).isEmpty());
    assertEquals(place(driver.rows().get(1)).getMaxY(), place(driver.rows().get(2)).getMinY(), 1);
  }

  @Test
  void theCaretNeverEntersARemovedLine() {
    EditorDriver driver = show(TEXT, between());
    driver.moveTo(0, 2);
    List<Integer> lines = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      lines.add(driver.caret().line());
      assertOutside(driver);
      driver.press(KeyCode.DOWN);
    }
    assertEquals(List.of(0, 1, 2, 3, 3), lines);
    for (int i = 0; i < 4; i++) {
      driver.press(KeyCode.UP);
      assertOutside(driver);
    }
    driver.moveTo(1, 9);
    driver.press(KeyCode.RIGHT);
    assertEquals(new TextPoint(2, 0), driver.caret());
    assertOutside(driver);
    driver.press(KeyCode.LEFT);
    assertEquals(new TextPoint(1, 9), driver.caret());
    // A click on what is gone, which does not open, goes to the text beside it.
    Bounds block = place(blocks(driver).getFirst());
    driver.click(new Point2D(block.getMinX() + 60, block.getCenterY()), 1, false);
    assertEquals(1, driver.caret().line());
    assertOutside(driver);
  }

  /** The caret is drawn in the row of its line, and in none of what stands between two. */
  private static void assertOutside(EditorDriver driver) {
    var caret = driver.caretBounds();
    double middle = (caret.getMinY() + caret.getMaxY()) / 2;
    RowView row =
        driver.rows().stream()
            .filter(one -> one.line() == driver.caret().line())
            .findFirst()
            .orElseThrow();
    Bounds own = place(row);
    assertTrue(own.getMinY() <= middle && middle <= own.getMaxY());
    for (MarkNodes.Between block : blocks(driver)) {
      Bounds bounds = place(block);
      assertFalse(bounds.getMinY() < middle && middle < bounds.getMaxY());
    }
  }

  @Test
  void aSelectionIsCopiedAsItIsShown() {
    EditorDriver driver = show(TEXT, between());
    driver.select(1, 4, 3, 4);
    driver.run(driver.editor::copy);
    assertEquals("lines\n− Gone one\n− Gone two\nThree lines\nFour", clipboard());
    // Inside one line, or up to where they stand, they are not in it.
    driver.select(1, 0, 2, 0);
    driver.run(driver.editor::copy);
    assertEquals("Two lines\n", clipboard());
    driver.run(driver.editor::selectAll);
    driver.run(driver.editor::copy);
    assertEquals(
        "One line\nTwo lines\n− Gone one\n− Gone two\nThree lines\nFour lines\n− * Entry\n",
        clipboard());
    // What is opened is shown, and is copied.
    driver.moveTo(3, 0);
    driver.run(driver.editor::openRemovedAtCaret);
    driver.run(driver.editor::selectAll);
    driver.run(driver.editor::copy);
    assertTrue(clipboard().endsWith("Four lines\n− * Entry\n− Its text\n"));
    assertEquals(TEXT, driver.text());
  }

  private static String clipboard() {
    return HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString()).replace("\r\n", "\n");
  }

  @Test
  void aRemovedEntryOpensByAClickAndByAScreenReader() {
    EditorDriver driver = show(TEXT, between());
    MarkNodes.Block closed = (MarkNodes.Block) blocks(driver).get(1).parts().getFirst();
    assertEquals(AccessibleRole.BUTTON, closed.getAccessibleRole());
    assertEquals("Removed: * Entry", closed.getAccessibleText());
    Bounds bounds = place(closed);
    TextPoint before = driver.caret();
    driver.click(new Point2D(bounds.getMinX() + 20, bounds.getCenterY()), 1, false);
    MarkNodes.Block open = (MarkNodes.Block) blocks(driver).get(1).parts().getFirst();
    assertTrue(place(open).getHeight() > 1.8 * bounds.getHeight());
    assertEquals(
        true, HeadlessFx.call(() -> open.queryAccessibleAttribute(AccessibleAttribute.EXPANDED)));
    assertEquals(before, driver.caret(), "the caret stays");
    driver.run(() -> open.executeAccessibleAction(javafx.scene.AccessibleAction.FIRE));
    assertEquals(
        bounds.getHeight(), place(blocks(driver).get(1).parts().getFirst()).getHeight(), 0.5);
  }

  @Test
  void whichPassageIsAtAPointAndAtTheCaretIsKnown() {
    EditorDriver driver = show(TEXT, between());
    Bounds block = place(blocks(driver).getFirst());
    assertEquals(
        List.of(7),
        HeadlessFx.call(() ->
                driver.editor.removedAt(block.getMinX() + 5, block.getCenterY()).orElseThrow())
            .passages());
    assertTrue(HeadlessFx.call(() -> driver.editor.removedAt(20, 2).isEmpty()));
    driver.moveTo(2, 3);
    assertEquals(1, HeadlessFx.call(() -> driver.editor.removedAtCaret().size()));
    driver.moveTo(1, 3);
    assertEquals(0, HeadlessFx.call(() -> driver.editor.removedAtCaret().size()));
  }

  @Test
  void whatIsNewIsTintedAndUnderlined() {
    EditorDriver driver = show(TEXT, between());
    var tint =
        (javafx.scene.shape.Path) HeadlessFx.call(() -> driver.editor.lookup(".change-added"));
    var line =
        (javafx.scene.shape.Path) HeadlessFx.call(() -> driver.editor.lookup(".change-added-line"));
    var box =
        HeadlessFx.call(() ->
            driver.editor.viewport().boundsOf(new TextPoint(1, 4), new TextPoint(1, 9)).getFirst());
    for (javafx.scene.shape.Path path : List.of(tint, line)) {
      Bounds drawn = HeadlessFx.call(path::getBoundsInParent);
      assertEquals(box.getMinX(), drawn.getMinX(), 1.1);
      assertEquals(box.getMaxX(), drawn.getMaxX(), 1.1);
      assertTrue(drawn.getMinY() >= box.getMinY() - 1 && drawn.getMaxY() <= box.getMaxY() + 2);
    }
    assertTrue(HeadlessFx.call(() -> line.getBoundsInParent().getHeight()) < 4);
    assertEquals(0.14, HeadlessFx.call(tint::getOpacity), 0.001);
  }

  @Test
  void theMarksOfTheMarginDifferInTheirFormAndInTheirWords() {
    Mark whole =
        new Mark(Optional.of(Kind.ADDED), false, List.of(new Range(0, 8)), List.of(), List.of());
    EditorDriver driver =
        show(
            TEXT,
            LineMarks.of(
                List.of(
                    whole,
                    added(4, 9),
                    removed(gone(1, "Gone")),
                    LineMarks.PLAIN,
                    LineMarks.PLAIN)));
    List<MarkNodes.Beside> marks = HeadlessFx.call(() -> driver.editor.viewport().besides());
    assertEquals(
        List.of("Added: One line", "Changed: Two lines", "The removed text follows"),
        marks.stream().map(Node::getAccessibleText).toList());
    // One layer, two layers, a form of its own.
    HeadlessFx.run(() -> {
      Theme.apply(driver.scene, InterfacePreferences.DEFAULTS);
      driver.scene.getRoot().applyCss();
      assertEquals(1, marks.get(0).getBackground().getFills().size());
      assertEquals(2, marks.get(1).getBackground().getFills().size());
      assertNull(marks.get(0).getShape());
      assertNotEquals(null, marks.get(2).getShape());
    });
    double text = place(driver.rows().getFirst()).getMinX();
    marks.forEach(mark -> assertTrue(place(mark).getMaxX() <= text));
    var read =
        HeadlessFx.call(() ->
            List.copyOf(
                (javafx.collections.ObservableList<?>)
                    driver.editor.queryAccessibleAttribute(AccessibleAttribute.CHILDREN)));
    assertTrue(read.containsAll(marks));
  }

  @Test
  void aLongTextIsNotReadWhole() {
    String line = "word ".repeat(200);
    EditorDriver driver =
        show(line, LineMarks.of(List.of(removed(gone(1, line)), LineMarks.PLAIN)));
    MarkNodes.Block block = (MarkNodes.Block) blocks(driver).getFirst().parts().getFirst();
    assertTrue(block.getAccessibleText().length() < 200);
    assertTrue(block.getAccessibleText().startsWith("Removed: word word"));
    assertTrue(block.getAccessibleText().endsWith("…"));
  }

  @Test
  void theFirstLabelsAreShownAndTheOthersCounted() {
    EditorDriver driver =
        show(
            TEXT,
            LineMarks.of(
                List.of(
                    labelled("A → B", "+work", "New", "Title", "Clocked"),
                    LineMarks.PLAIN,
                    LineMarks.PLAIN,
                    LineMarks.PLAIN,
                    LineMarks.PLAIN)));
    assertEquals(List.of("A → B", "+work", "New", "+2"), labels(driver, 0));
    MarkNodes.Labels own = HeadlessFx.call(() -> driver.editor.viewport().labelsOf(0));
    Node more = own.nodes().getLast();
    assertEquals("2 more: spoken Title, spoken Clocked", more.getAccessibleText());
    var end =
        HeadlessFx.call(() ->
            driver.editor.viewport().boundsOf(new TextPoint(0, 8), new TextPoint(0, 8)).getFirst());
    assertTrue(place(own).getMinX() > end.getMaxX());
    Bounds place = place(more);
    driver.click(new Point2D(place.getCenterX(), place.getCenterY()), 1, false);
    assertEquals(List.of("A → B", "+work", "New", "Title", "Clocked"), labels(driver, 0));
    driver.press(KeyCode.END);
    assertEquals(TEXT, driver.text());
  }

  private static List<String> labels(EditorDriver driver, int line) {
    return HeadlessFx.call(() ->
        driver.editor.viewport().labelsOf(line).nodes().stream()
            .map(node -> ((javafx.scene.control.Label) node).getText())
            .toList());
  }

  /** In a text that is written the labels have the room that is left, and no more. */
  @Test
  void theMarksOfATextThatIsWrittenMoveNoLine() {
    String wide = "x".repeat(72);
    String text = wide + "\nTwo\nThree\n";
    Mark all =
        new Mark(
            Optional.of(Kind.CHANGED),
            true,
            List.of(new Range(0, 4)),
            List.of(new Label("Deadline 12 → 15 Dec", "a"), new Label("+work", "b")),
            List.of(gone(1, "Gone")));
    LineMarks marks = LineMarks.of(List.of(all, all, all, LineMarks.PLAIN, LineMarks.PLAIN));
    EditorDriver driver = EditorDriver.show(text);
    List<Bounds> before = driver.rows().stream().map(LineMarksTest::place).toList();
    driver.run(() -> driver.editor.setMarks(marks.beside()));
    assertEquals(before, driver.rows().stream().map(LineMarksTest::place).toList());
    assertTrue(blocks(driver).isEmpty());
    assertTrue(
        HeadlessFx.call(() ->
            ((javafx.scene.shape.Path) driver.editor.lookup(".change-added"))
                .getElements()
                .isEmpty()));
    assertEquals(List.of("Deadline 12 → 15 Dec", "+work"), labels(driver, 1));
    assertEquals(6, HeadlessFx.call(() -> driver.editor.viewport().besides().size()));
    // Those of the first line have no room, but the margin says them.
    assertTrue(
        HeadlessFx.call(() ->
                driver.editor.viewport().besides().stream()
                    .map(Node::getAccessibleText)
                    .collect(Collectors.joining()))
            .contains(", a, b"));
  }

  @Test
  void theMarksGoWithTheirLinesUntilThereAreOthers() {
    EditorDriver driver = EditorDriver.show(TEXT);
    LineMarks marks =
        LineMarks.of(
                List.of(
                    LineMarks.PLAIN,
                    LineMarks.PLAIN,
                    labelled("New"),
                    LineMarks.PLAIN,
                    LineMarks.PLAIN))
            .beside();
    driver.run(() -> driver.editor.setMarks(marks));
    driver.moveTo(0, 3);
    driver.press(KeyCode.ENTER);
    driver.press(KeyCode.ENTER);
    assertEquals(1, HeadlessFx.call(() -> driver.editor.marks().at(4).labels().size()));
    assertEquals(List.of("New"), labels(driver, 4));
    driver.replace(0, 0, 3, 0, "");
    assertEquals(1, HeadlessFx.call(() -> driver.editor.marks().at(1).labels().size()));
    driver.replace(0, 0, driver.editor.document().lineCount() - 1, 0, "");
    driver.type("x");
    driver.run(() -> driver.editor.load("Another"));
    assertTrue(HeadlessFx.call(() -> driver.editor.marks().isEmpty()));
  }

  @Test
  void longStretchesAreHiddenAndShownAgain() {
    String text =
        IntStream.range(0, 30).mapToObj(i -> "Line " + i).collect(Collectors.joining("\n"));
    List<Mark> marks = new ArrayList<>();
    IntStream.rangeClosed(0, 30).forEach(i -> marks.add(i == 20 ? added(0, 4) : LineMarks.PLAIN));
    EditorDriver driver = show(text, LineMarks.of(marks));
    TreeMap<Integer, Integer> stretches = new TreeMap<>();
    stretches.put(0, 16);
    stretches.put(23, 29);
    driver.run(() -> driver.editor.foldUnchanged(stretches, count -> "… " + count + " lines"));
    assertEquals(8, driver.rows().size());
    assertEquals("Line 0", driver.displayed().getFirst(), "without the sign of a fold");
    List<MarkNodes.Between> gaps = blocks(driver);
    assertEquals(2, gaps.size());
    assertEquals("… 16 lines", ((javafx.scene.control.Label) gaps.get(0).parts().get(0)).getText());
    driver.moveTo(0, 0);
    driver.press(KeyCode.DOWN);
    assertEquals(17, driver.caret().line());
    Bounds gap = place(gaps.get(0));
    driver.click(new Point2D(gap.getCenterX(), gap.getCenterY()), 1, false);
    assertEquals(24, driver.rows().size());
    assertEquals(1, blocks(driver).size());
    driver.run(driver.editor::unfoldUnchanged);
    assertEquals(30, driver.rows().size());
    assertEquals(0, blocks(driver).size());
  }

  /** On a page, a paragraph is cut where something of it is gone. */
  @Test
  void aParagraphOfAPageHasWhatIsGoneBetweenItsLines() {
    EditorDriver driver = EditorDriver.show("");
    driver.run(() -> {
      OrgMode mode = OrgMode.install(driver.editor, OrgSample.SETTINGS);
      driver.editor.load("* Title\nFirst part\nsecond part\nthird part\n");
      driver.editor.setPage(true, null);
      mode.setPage(true);
    });
    int joined = driver.rows().size();
    driver.run(() ->
        driver.editor.setMarks(
            LineMarks.of(
                List.of(
                    labelled("TODO → DONE"),
                    LineMarks.PLAIN,
                    removed(gone(1, "gone part")),
                    LineMarks.PLAIN,
                    LineMarks.PLAIN,
                    LineMarks.PLAIN))));
    assertEquals(joined + 1, driver.rows().size());
    driver.moveTo(1, 2);
    driver.press(KeyCode.DOWN);
    assertEquals(2, driver.caret().line());
    assertOutside(driver);
    Bounds block = place(blocks(driver).getFirst());
    RowView below = driver.rows().stream().filter(row -> row.line() == 2).findFirst().orElseThrow();
    assertTrue(block.getMaxY() <= place(below).getMinY() + 1);
    assertEquals(List.of("TODO → DONE"), labels(driver, 0));
  }

  @Test
  void theLineOfTheCaretStaysWhereItIsWhenTheMarksCome() {
    String text =
        IntStream.range(0, 200).mapToObj(i -> "Line " + i).collect(Collectors.joining("\n"));
    EditorDriver driver = EditorDriver.show(text);
    driver.moveTo(100, 0);
    double y = driver.caretBounds().getMinY();
    List<Mark> marks = new ArrayList<>();
    IntStream.rangeClosed(0, 200)
        .forEach(i -> marks.add(i % 3 == 0 ? removed(gone(2, "a", "b")) : LineMarks.PLAIN));
    driver.run(() -> driver.editor.setMarks(LineMarks.of(marks)));
    assertEquals(y, driver.caretBounds().getMinY(), 1);
    driver.run(() -> driver.editor.goToChange(3));
    assertTrue(driver.caretBounds().getMinY() > 0);
    assertTrue(place(blocks(driver).getFirst()).getMinY() >= -60);
    // To the end and back by the wheel, over every line.
    for (int i = 0; i < 60; i++) {
      driver.run(() -> driver.editor.scrollByPixels(300));
    }
    assertEquals(199, driver.rows().getLast().line());
    for (int i = 0; i < 60; i++) {
      driver.run(() -> driver.editor.scrollByPixels(-300));
    }
    assertEquals(0, driver.rows().getFirst().line());
  }

  /** 1 MB of short lines, marked all over: the work of a step of the wheel, median and worst. */
  @Test
  void aLargeTextScrollsWithItsMarks() {
    for (boolean page : new boolean[] {false, true}) {
      List<String> lines = new ArrayList<>();
      List<Mark> marks = new ArrayList<>();
      int size = 0;
      while (size < 1_000_000) {
        int i = lines.size();
        String line =
            i % 40 == 0
                ? "* TODO Entry " + i
                : i % 6 == 5 ? "" : "Some words of the line " + i + " that goes on for a while";
        lines.add(line);
        size += line.length() + 1;
        marks.add(
            switch (i % 5) {
              case 0 -> i % 40 == 0 ? labelled("TODO → DONE", "+work") : added(0, line.length());
              case 1 -> removed(gone(1, "What was here before " + i));
              case 2 -> added(0, Math.min(10, line.length()));
              default -> LineMarks.PLAIN;
            });
      }
      marks.add(LineMarks.PLAIN);
      EditorDriver driver = EditorDriver.show("");
      driver.run(() -> {
        OrgMode mode = OrgMode.install(driver.editor, OrgSample.SETTINGS);
        driver.editor.load(String.join("\n", lines));
        if (page) {
          driver.editor.setPage(true, null);
          mode.setPage(true);
        }
        driver.editor.setMarks(LineMarks.of(marks));
      });
      double[] works = new double[300];
      for (int i = -50; i < works.length; i++) {
        long before = System.nanoTime();
        HeadlessFx.run(() -> {
          driver.editor.scrollByPixels(120);
          driver.scene.getRoot().layout();
        });
        if (i >= 0) {
          works[i] = (System.nanoTime() - before) / 1e6;
        }
      }
      java.util.Arrays.sort(works);
      System.out.printf(
          Locale.ROOT,
          "MEASURE scroll of 1 MB with marks, %s: median %.2f ms, 99th percentile %.2f ms%n",
          page ? "page" : "source",
          works[150],
          works[296]);
      assertTrue(works[150] < 16, "median " + works[150] + " ms");
      HeadlessFx.run(() -> driver.scene.getWindow().hide());
    }
  }
}
