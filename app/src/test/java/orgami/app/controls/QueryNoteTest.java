package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** The line under the characters that a query error is about: where it begins and where it ends. */
@ExtendWith(HeadlessFx.class)
class QueryNoteTest {
  private static final String QUERY = "seeds and nope:x or tag:shop";

  private TextField field;
  private QueryNote note;
  private Scene scene;

  private void show(String text, int offset, int length) {
    if (scene == null) {
      StackPane root =
          HeadlessFx.call(() -> {
            field = new TextField(text);
            field.setMaxWidth(400);
            StackPane overlay = new StackPane();
            note = new QueryNote(field, overlay);
            StackPane both = new StackPane(field, overlay);
            both.setAlignment(Pos.TOP_CENTER);
            return both;
          });
      scene = Snapshots.show(root, 600, 200);
    }
    HeadlessFx.run(() -> note.show("Not known", offset, length));
    HeadlessFx.awaitLayout(scene);
  }

  private double width(String text) {
    return HeadlessFx.call(() -> {
      Text measured = new Text(text);
      measured.setFont(field.getFont());
      return measured.getLayoutBounds().getWidth();
    });
  }

  /** From the left edge of the field to the start of its text, and to the one of the line. */
  private double[] line() {
    return HeadlessFx.call(() -> {
      Node mark = scene.lookup(".query-mark");
      Bounds box = field.localToScene(field.getLayoutBounds());
      Bounds line = mark.localToScene(mark.getLayoutBounds());
      double text = box.getMinX() + field.getInsets().getLeft();
      return new double[] {line.getMinX() - text, line.getMaxX() - text};
    });
  }

  @Test
  void theLineIsAsLongAsWhatIsWrong() {
    for (String wrong : new String[] {"nope:x", "seeds and nope:x", "tag:shop", QUERY}) {
      int offset = QUERY.indexOf(wrong);
      show(QUERY, offset, wrong.length());
      double[] line = line();
      assertEquals(width(QUERY.substring(0, offset)), line[0], 2, wrong);
      assertEquals(width(QUERY.substring(0, offset + wrong.length())), line[1], 2, wrong);
    }
  }

  @Test
  void whereSomethingIsMissingTheLineIsShortAndStillThere() {
    show(QUERY, QUERY.length(), 0);
    double[] line = line();
    assertEquals(width(QUERY), line[0], 2);
    assertTrue(line[1] - line[0] > 4 && line[1] - line[0] < 12, "a mark");
  }
}
