package orgami.app.spike.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.SyntaxDecorator;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.RichParagraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;

/**
 * Defects of the incubating {@code CodeArea} in JavaFX 27.0.1.1 that weigh on DEC-023, without any
 * code of the prototype. A failure after an upgrade means that the control has changed, and that
 * the comparison should be read again.
 */
@ExtendWith(HeadlessFx.class)
class RichTextAreaLimitsTest {
  private CodeArea area;
  private Scene scene;

  @BeforeEach
  void show() {
    Stage stage =
        HeadlessFx.call(() -> {
          area = new CodeArea();
          scene = new Scene(area, 600, 400);
          Stage created = new Stage();
          created.setScene(scene);
          return created;
        });
    HeadlessFx.show(stage, 600, 400);
  }

  /** The first visible row moves down by the number of removed lines instead of up. */
  @Test
  void removingLinesAboveTheViewportLeavesItBlank() {
    String text =
        IntStream.range(0, 5_000).mapToObj(Integer::toString).collect(Collectors.joining("\n"));
    run(() -> area.setText(text));
    run(() -> area.select(TextPos.ofLeading(4_000, 0)));
    assertNotEquals(0, displayedLines(area));

    run(() -> area.replaceText(TextPos.ZERO, TextPos.ofLeading(1_000, 0), ""));

    assertEquals(3_000, (int) HeadlessFx.call(() -> area.getCaretPosition().index()));
    assertEquals(0, displayedLines(area));
  }

  /** The undo history keeps what the decorator displays, not the text of the model. */
  @Test
  void undoLosesTheTextOfLinesHiddenByTheDecorator() {
    run(() -> area.setText("head\nhidden\ntail"));
    run(() -> area.setSyntaxDecorator(new HidingDecorator()));

    run(() -> area.replaceText(TextPos.ofLeading(0, 4), TextPos.ofLeading(2, 0), ""));
    run(area::undo);

    assertNotEquals("head\nhidden\ntail", HeadlessFx.call(area::getText));
  }

  private static final class HidingDecorator implements SyntaxDecorator {
    @Override
    public RichParagraph createRichParagraph(CodeTextModel model, int index) {
      String text = model.getPlainText(index);
      return text.equals("hidden")
          ? RichParagraph.of(Region::new)
          : RichParagraph.builder().addSegment(text).build();
    }

    @Override
    public void handleChange(
        CodeTextModel model, TextPos start, TextPos end, int top, int lines, int bottom) {}
  }

  private void run(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.run(Platform::requestNextPulse);
    HeadlessFx.awaitLayout(scene);
  }

  private int displayedLines(Node node) {
    return HeadlessFx.call(() -> count(node));
  }

  private int count(Node node) {
    Bounds bounds = node.localToScene(node.getBoundsInLocal());
    int here =
        node instanceof TextFlow && bounds.getMaxY() > 0 && bounds.getMinY() < scene.getHeight()
            ? 1
            : 0;
    return node instanceof Parent parent
        ? here + parent.getChildrenUnmodifiable().stream().mapToInt(this::count).sum()
        : here;
  }
}
