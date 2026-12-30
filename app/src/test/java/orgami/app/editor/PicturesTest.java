package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

/** What is below a line moves the next lines and changes nothing else. */
@ExtendWith(HeadlessFx.class)
class PicturesTest {
  private static final double HEIGHT = 80;

  private static EditorDriver show(String text) {
    EditorDriver driver = EditorDriver.show(text);
    LinePicture.Drawn drawn =
        HeadlessFx.call(
            () -> new LinePicture.Drawn(new WritableImage(4, 4), 100, HEIGHT, "a name"));
    LinePicture told = new LinePicture.Told("not there");
    driver.run(() ->
        driver.editor.setPictures((_, line, _) -> line == 1 ? List.of(drawn, told) : List.of()));
    return driver;
  }

  @Test
  void aPictureIsBelowItsLineAndTheNextLineBelowThePicture() {
    EditorDriver driver = show("one\ntwo\nthree");
    List<RowView> rows = driver.rows();

    double plain = HeadlessFx.call(() -> rows.getFirst().getHeight());
    double withPicture = HeadlessFx.call(() -> rows.get(1).getHeight());
    assertTrue(withPicture > plain + HEIGHT, "a line of " + withPicture);
    assertEquals(
        HeadlessFx.call(() -> rows.get(1).getLayoutY()) + withPicture,
        HeadlessFx.call(() -> rows.get(2).getLayoutY()));
    assertEquals(List.of("one", "two", "three"), driver.displayed());
    assertEquals("one\ntwo\nthree", driver.text());
  }

  @Test
  void theCaretIsAsHighAsInALineWithout() {
    EditorDriver driver = show("one\ntwo\nthree");
    driver.moveTo(0, 1);
    double height = driver.caretBounds().getHeight();
    driver.moveTo(1, 1);
    assertEquals(height, driver.caretBounds().getHeight());
    driver.moveTo(1, 3);
    assertEquals(height, driver.caretBounds().getHeight());
  }

  @Test
  void aClickOnAPictureGoesToTheTextAbove() {
    EditorDriver driver = show("one\ntwo\nthree");
    Point2D text = driver.pointOf(1, 2);

    driver.click(new Point2D(text.getX(), text.getY() + HEIGHT / 2), 1, false);

    assertEquals(new TextPoint(1, 2), driver.caret());
  }

  @Test
  void theLinesAboveAndBelowAreReachedWithTheKeys() {
    EditorDriver driver = show("one\ntwo\nthree");
    driver.moveTo(0, 2);
    driver.run(() -> driver.editor.move(Motion.DOWN, false));
    assertEquals(new TextPoint(1, 2), driver.caret());
    driver.run(() -> driver.editor.move(Motion.DOWN, false));
    assertEquals(2, driver.caret().line());
    driver.run(() -> driver.editor.move(Motion.UP, false));
    assertEquals(1, driver.caret().line());
  }

  @Test
  void aScreenReaderFindsThePictureAndTheSameText() {
    EditorDriver driver = show("one\ntwo\nthree");

    RowView row = driver.rows().get(1);
    List<Node> pictures = HeadlessFx.call(row::pictureNodes);
    ImageView image = (ImageView) pictures.getFirst();
    assertEquals(AccessibleRole.IMAGE_VIEW, image.getAccessibleRole());
    assertEquals("a name", image.getAccessibleText());
    assertTrue(
        HeadlessFx.call(() -> driver.editor.viewport().accessibleChildren()).containsAll(pictures));
  }

  @Test
  void typingInTheLineKeepsThePictureBelowIt() {
    EditorDriver driver = show("one\ntwo\nthree");
    driver.moveTo(1, 3);
    driver.type(" and more");

    assertEquals("two and more", driver.displayed().get(1));
    RowView row = driver.rows().get(1);
    assertEquals(2, HeadlessFx.call(() -> row.pictureNodes().size()));
    driver.run(() -> driver.editor.setPictures(LinePictures.NONE));
    RowView without = driver.rows().get(1);
    assertEquals(0, HeadlessFx.call(() -> without.pictureNodes().size()));
  }
}
