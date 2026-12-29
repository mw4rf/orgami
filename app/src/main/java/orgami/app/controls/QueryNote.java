package orgami.app.controls;

import javafx.geometry.Bounds;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * What is wrong in the text of a field: a line under the characters concerned and, below the field,
 * an explanation that starts there.
 */
public final class QueryNote {
  /** Where something is missing there is no character to underline. */
  private static final double MIN_MARK = 7;

  private static final double GAP = 5;
  private static final double MARGIN = 8;

  private final TextField field;
  private final StackPane overlay;
  private final Region mark = new Region();
  private final Label problem = new Label();
  private int start;
  private int end;

  /**
   * @param overlay what lies over the content of the window
   */
  public QueryNote(TextField field, StackPane overlay) {
    this.field = field;
    this.overlay = overlay;
    mark.getStyleClass().add("query-mark");
    problem.getStyleClass().add("query-problem");
    for (Region node : new Region[] {mark, problem}) {
      node.setManaged(false);
      node.setMouseTransparent(true);
      node.setVisible(false);
      overlay.getChildren().add(node);
    }
    field.localToSceneTransformProperty().addListener((_, _, _) -> place());
    field.layoutBoundsProperty().addListener((_, _, _) -> place());
    overlay.layoutBoundsProperty().addListener((_, _, _) -> place());
    // A long text moves in its field with the caret, once the field has seen the caret move.
    field.caretPositionProperty().addListener((_, _, _) -> field.requestLayout());
    field
        .needsLayoutProperty()
        .addListener((_, _, needed) -> {
          if (!needed) {
            place();
          }
        });
  }

  /**
   * Shows a problem until {@link #hide}.
   *
   * @param offset of the first character concerned
   * @param length 0 if something is missing at the offset
   */
  public void show(String text, int offset, int length) {
    start = offset;
    end = offset + length;
    problem.setText(text);
    field.setAccessibleHelp(text);
    mark.setVisible(true);
    problem.setVisible(true);
    place();
  }

  public void hide() {
    mark.setVisible(false);
    problem.setVisible(false);
    field.setAccessibleHelp(null);
  }

  private void place() {
    if (!problem.isVisible() || !(field.getSkin() instanceof TextFieldSkin skin)) {
      return;
    }
    int length = field.getLength();
    Bounds box = overlay.sceneToLocal(field.localToScene(field.getLayoutBounds()));
    double left = field.getInsets().getLeft();
    double right = box.getWidth() - field.getInsets().getRight();
    double from = skin.getCharacterBounds(Math.min(start, length)).getMinX();
    double to = Math.max(from + MIN_MARK, skin.getCharacterBounds(Math.min(end, length)).getMinX());
    // The part concerned may be out of sight in a long text.
    from = Math.clamp(from, left, Math.max(left, right - MIN_MARK));
    to = Math.clamp(to, from + MIN_MARK, Math.max(from + MIN_MARK, right));
    mark.resizeRelocate(
        Math.round(box.getMinX() + from), box.getMaxY() - GAP, Math.round(to - from), 2);

    problem.applyCss();
    double width = Math.min(problem.prefWidth(-1), overlay.getWidth() - 2 * MARGIN);
    double x = Math.min(box.getMinX() + from - MARGIN, overlay.getWidth() - MARGIN - width);
    problem.resizeRelocate(
        Math.round(Math.max(MARGIN, x)), box.getMaxY() + GAP, width, problem.prefHeight(width));
  }
}
