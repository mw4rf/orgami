package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

/** The questions that the platform asks for a screen reader, and what it is told. */
@ExtendWith(HeadlessFx.class)
class EditorAccessibilityTest {
  private static final String TEXT = "one\r\ntwo words\n\nlast";

  private EditorDriver driver;
  private EditorControl editor;

  private void show(String text) {
    driver = EditorDriver.show(text);
    editor = driver.editor;
  }

  private Object ask(AccessibleAttribute attribute, Object... parameters) {
    return HeadlessFx.call(() -> editor.queryAccessibleAttribute(attribute, parameters));
  }

  @Test
  void answersWithTheTextAndTheSelection() {
    show(TEXT);
    driver.select(1, 7, 1, 3);

    assertEquals(AccessibleRole.TEXT_AREA, ask(AccessibleAttribute.ROLE));
    assertEquals(TEXT, ask(AccessibleAttribute.TEXT));
    assertEquals(8, ask(AccessibleAttribute.CARET_OFFSET));
    assertEquals(8, ask(AccessibleAttribute.SELECTION_START));
    assertEquals(12, ask(AccessibleAttribute.SELECTION_END));
    assertEquals(true, ask(AccessibleAttribute.EDITABLE));
    assertEquals(true, ask(AccessibleAttribute.FOCUSED));
    assertTrue(ask(AccessibleAttribute.FONT) instanceof Font font && font.getSize() == 13);
    driver.run(() -> editor.editableProperty().set(false));
    assertEquals(false, ask(AccessibleAttribute.EDITABLE));

    driver.run(() -> editor.editableProperty().set(true));
    driver.compose("^", "");
    assertEquals(TEXT, ask(AccessibleAttribute.TEXT), "not what is being composed");
  }

  @Test
  void answersWithTheLines() {
    show(TEXT);

    assertEquals(0, ask(AccessibleAttribute.LINE_FOR_OFFSET, 3));
    assertEquals(1, ask(AccessibleAttribute.LINE_FOR_OFFSET, 5));
    assertEquals(3, ask(AccessibleAttribute.LINE_FOR_OFFSET, TEXT.length()));
    assertEquals(5, ask(AccessibleAttribute.LINE_START, 1));
    assertEquals(15, ask(AccessibleAttribute.LINE_END, 1));
    assertEquals(16, ask(AccessibleAttribute.LINE_START, 3));
    assertEquals(20, ask(AccessibleAttribute.LINE_END, 3));
    assertNull(ask(AccessibleAttribute.LINE_START, 4));
    assertNull(ask(AccessibleAttribute.LINE_END, -1));
    assertNull(ask(AccessibleAttribute.LINE_START));
  }

  @Test
  void answersWithPlacesOnTheScreen() {
    show(TEXT);
    // The range is that of a word, by its first and last characters.
    Bounds[] bounds = (Bounds[]) ask(AccessibleAttribute.BOUNDS_FOR_RANGE, 9, 13);
    assertEquals(1, bounds.length);
    Point2D start =
        HeadlessFx.call(() ->
            editor.localToScreen(
                driver
                    .editor
                    .viewport()
                    .boundsOf(new TextPoint(1, 4), new TextPoint(1, 9))
                    .getFirst()
                    .getMinX(),
                0));
    assertEquals(start.getX(), bounds[0].getMinX(), 0.1);
    assertTrue(bounds[0].getWidth() > 20);

    Point2D inside = new Point2D(bounds[0].getMinX() + 1, bounds[0].getCenterY());
    assertEquals(9, ask(AccessibleAttribute.OFFSET_AT_POINT, inside));
    assertEquals(2, ((Bounds[]) ask(AccessibleAttribute.BOUNDS_FOR_RANGE, 0, 8)).length);
  }

  /** The lines are no elements of their own: a screen reader would read the text twice. */
  @Test
  void hasTheScrollBarsForOnlyChildren() {
    show(TEXT);
    assertEquals(
        List.of(
            ask(AccessibleAttribute.VERTICAL_SCROLLBAR),
            ask(AccessibleAttribute.HORIZONTAL_SCROLLBAR)),
        ask(AccessibleAttribute.CHILDREN));
  }

  @Test
  void aScreenReaderSelectsAndShows() {
    show(SampleText.text(500));
    int offset = HeadlessFx.call(() -> editor.document().offsetOf(new TextPoint(400, 0)));
    driver.run(
        () -> editor.executeAccessibleAction(AccessibleAction.SHOW_TEXT_RANGE, offset, offset + 1));
    assertTrue(driver.rows().stream().anyMatch(row -> row.line() == 400));
    assertEquals(TextPoint.START, driver.caret());

    driver.run(
        () -> editor.executeAccessibleAction(AccessibleAction.SET_TEXT_SELECTION, 0, offset));
    assertEquals(new Selection(TextPoint.START, new TextPoint(400, 0)), driver.selection());
  }

  @Test
  void tellsWhatChanged() {
    show(TEXT);
    List<AccessibleAttribute> told = new ArrayList<>();
    HeadlessFx.run(() -> editor.announcer = told::add);

    driver.press(KeyCode.RIGHT);
    assertEquals(
        List.of(
            AccessibleAttribute.SELECTION_START,
            AccessibleAttribute.SELECTION_END,
            AccessibleAttribute.CARET_OFFSET),
        told);
    told.clear();
    driver.type("x");
    assertTrue(told.contains(AccessibleAttribute.TEXT));
    assertTrue(told.contains(AccessibleAttribute.CARET_OFFSET));
    told.clear();
    driver.compose("^", "");
    driver.run(() -> editor.scrollByLines(1));
    assertEquals(List.of(), told);
    driver.run(() -> editor.editableProperty().set(false));
    assertEquals(List.of(AccessibleAttribute.EDITABLE), told);
  }
}
