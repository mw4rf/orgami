package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javafx.geometry.Point2D;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

@ExtendWith(HeadlessFx.class)
class EditorMouseTest {
  private EditorDriver driver;
  private EditorControl editor;

  private void show(String text) {
    driver = EditorDriver.show(text);
    editor = driver.editor;
  }

  @Test
  void aClickPutsTheCaretAndShiftExtends() {
    show("one two\nthree\n");
    driver.click(driver.pointOf(1, 2), 1, false);
    assertEquals(Selection.at(new TextPoint(1, 2)), driver.selection());
    driver.click(driver.pointOf(0, 4), 1, true);
    assertEquals(new Selection(new TextPoint(1, 2), new TextPoint(0, 4)), driver.selection());
    driver.click(driver.pointOf(1, 4), 1, true);
    assertEquals(new Selection(new TextPoint(1, 2), new TextPoint(1, 4)), driver.selection());
    driver.click(new Point2D(500, 500), 1, false);
    assertEquals(new TextPoint(2, 0), driver.caret());
    driver.click(new Point2D(500, 12), 1, false);
    assertEquals(new TextPoint(0, 7), driver.caret());
  }

  @Test
  void aClickNeverFallsInsideACluster() {
    show("👩🏽‍🚀👩🏽‍🚀");
    Point2D first = driver.pointOf(0, 0);
    double middle = driver.pointOf(0, 7).getX();
    for (double x = first.getX(); x < 2 * middle; x += 1) {
      double at = x;
      HeadlessFx.run(() ->
          driver.mouse(
              MouseEvent.MOUSE_PRESSED,
              new Point2D(at, first.getY()),
              MouseButton.PRIMARY,
              1,
              false));
      assertTrue(List.of(0, 7, 14).contains(driver.caret().column()), "at " + x);
    }
  }

  @Test
  void aClickAtTheEndOfAWrappedLineStaysOnIt() {
    show("word ".repeat(200));
    double y = driver.caretBounds().getMinY();
    driver.click(new Point2D(670, y + 4), 1, false);
    assertTrue(driver.caret().column() > 20);
    assertEquals(y, driver.caretBounds().getMinY());
  }

  @Test
  void aDoubleClickSelectsAWordAndADragGoesOnByWords() {
    show("one two three four");
    driver.click(driver.pointOf(0, 9), 2, false);
    assertEquals("three", driver.selectedText());

    press(driver.pointOf(0, 9), 2);
    drag(driver.pointOf(0, 15));
    assertEquals("three four", driver.selectedText());
    drag(driver.pointOf(0, 5));
    assertEquals("two three", driver.selectedText());
    assertEquals(new TextPoint(0, 4), driver.caret());
    drag(driver.pointOf(0, 10));
    assertEquals("three", driver.selectedText());
  }

  @Test
  void aTripleClickSelectsALineWithoutTheHiddenOnes() {
    show("one two\nthree\nfour\nfive");
    driver.click(driver.pointOf(1, 2), 3, false);
    assertEquals("three\n", driver.selectedText());
    press(driver.pointOf(1, 2), 3);
    drag(driver.pointOf(2, 1));
    assertEquals("three\nfour\n", driver.selectedText());
    driver.click(driver.pointOf(3, 1), 3, false);
    assertEquals("five", driver.selectedText());

    driver.run(() -> editor.fold(0, 2));
    driver.click(driver.pointOf(0, 1), 3, false);
    assertEquals("one two", driver.selectedText());
  }

  @Test
  void aDragSelectsAndScrollsAtTheEdges() {
    show(SampleText.text(500));
    driver.moveTo(200, 0);
    Point2D start = driver.pointOf(200, 0);
    press(start, 1);
    drag(new Point2D(300, 590));
    assertFalse(HeadlessFx.call(editor::isScrollingByMouse));
    drag(new Point2D(300, 700));
    int reached = driver.caret().line();
    HeadlessFx.waitUntil(
        "the text scrolls down", () -> editor.selection().caret().line() > reached + 5);
    assertEquals(new TextPoint(200, 0), driver.selection().anchor());

    drag(new Point2D(300, -200));
    HeadlessFx.waitUntil("and up", () -> editor.selection().caret().line() < 195);
    assertEquals(new TextPoint(200, 0), driver.selection().anchor());

    driver.run(() ->
        driver.mouse(
            MouseEvent.MOUSE_RELEASED, new Point2D(300, -200), MouseButton.PRIMARY, 1, false));
    assertFalse(HeadlessFx.call(editor::isScrollingByMouse));
  }

  @Test
  void aPressOnTheScrollBarIsNotForTheText() {
    show(SampleText.text(500));
    driver.moveTo(3, 1);
    driver.click(new Point2D(EditorDriver.WIDTH - 3, 300), 1, false);
    assertEquals(new TextPoint(3, 1), driver.caret());
  }

  @Test
  void theSignOfAFoldOpensIt() {
    show("one\ntwo\nthree");
    driver.run(() -> editor.fold(0, 1));
    Point2D end = driver.pointOf(0, 3);
    driver.click(end.add(14, 0), 1, false);
    assertEquals(List.of("one", "two", "three"), driver.displayed());
  }

  @Test
  void theMenuOffersWhatCanBeDone() {
    show("one two");
    driver.type("x");
    driver.select(0, 1, 0, 4);
    requestMenu(driver.pointOf(0, 2));
    assertEquals("one", driver.selectedText(), "the selection is kept");
    assertEquals(
        List.of("undo true", "redo false", "cut true", "copy true", "select-all true"),
        items().stream().filter(item -> !item.startsWith("paste")).toList());
    HeadlessFx.run(() ->
        editor.menu().getItems().stream()
            .filter(item -> "undo".equals(item.getId()))
            .findFirst()
            .orElseThrow()
            .fire());
    assertEquals("one two", driver.text());

    driver.run(() -> editor.editableProperty().set(false));
    requestMenu(driver.pointOf(0, 6));
    assertEquals(new TextPoint(0, 6), driver.caret(), "a click outside moves the caret");
    assertEquals(
        List.of(
            "undo false",
            "redo false",
            "cut false",
            "copy false",
            "paste false",
            "select-all true"),
        items());
    driver.press(KeyCode.ESCAPE);
  }

  private void requestMenu(Point2D at) {
    driver.run(() -> {
      driver.mouse(MouseEvent.MOUSE_PRESSED, at, MouseButton.SECONDARY, 1, false);
      editor.fireEvent(
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              at.getX(),
              at.getY(),
              at.getX(),
              at.getY(),
              false,
              null));
    });
  }

  private List<String> items() {
    return HeadlessFx.call(() ->
        editor.menu().getItems().stream()
            .filter(item -> item.getId() != null)
            .map(EditorMouseTest::describe)
            .toList());
  }

  private static String describe(MenuItem item) {
    return item.getId() + " " + !item.isDisable();
  }

  private void press(Point2D at, int count) {
    driver.run(() -> driver.mouse(MouseEvent.MOUSE_PRESSED, at, MouseButton.PRIMARY, count, false));
  }

  private void drag(Point2D at) {
    driver.run(() -> driver.mouse(MouseEvent.MOUSE_DRAGGED, at, MouseButton.PRIMARY, 1, false));
  }
}
