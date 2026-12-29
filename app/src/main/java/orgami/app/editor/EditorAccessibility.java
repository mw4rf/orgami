package orgami.app.editor;

import java.util.List;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.text.Text;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

/**
 * What the editor answers to a screen reader. Offsets are those of the whole text, folded lines and
 * line breaks included; lines are those of the document, not those of the screen: the places where
 * a line wraps are known for the visible ones only.
 */
final class EditorAccessibility {
  private final EditorControl editor;
  private final TextDocument document;
  private final Viewport viewport;

  EditorAccessibility(EditorControl editor, TextDocument document, Viewport viewport) {
    this.editor = editor;
    this.document = document;
    this.viewport = viewport;
  }

  /** Whether {@link #query} answers for an attribute; the others are left to the node. */
  static boolean answers(AccessibleAttribute attribute) {
    return switch (attribute) {
      case TEXT,
          EDITABLE,
          FONT,
          CARET_OFFSET,
          SELECTION_START,
          SELECTION_END,
          LINE_FOR_OFFSET,
          LINE_START,
          LINE_END,
          OFFSET_AT_POINT,
          BOUNDS_FOR_RANGE,
          CHILDREN,
          VERTICAL_SCROLLBAR,
          HORIZONTAL_SCROLLBAR ->
          true;
      default -> false;
    };
  }

  /** Answers as the text controls of JavaFX do; null for a parameter that has no meaning. */
  Object query(AccessibleAttribute attribute, Object... parameters) {
    Selection selection = editor.selection();
    return switch (attribute) {
      case TEXT -> document.text();
      case EDITABLE -> editor.isEditable();
      case FONT ->
          viewport.shown().isEmpty()
              ? null
              : ((Text) viewport.shown().getFirst().getChildren().getFirst()).getFont();
      case CARET_OFFSET -> document.offsetOf(selection.caret());
      case SELECTION_START -> document.offsetOf(selection.start());
      case SELECTION_END -> document.offsetOf(selection.end());
      case LINE_FOR_OFFSET ->
          parameter(parameters, 0) instanceof Integer offset
              ? document.pointAt(offset).line()
              : null;
      case LINE_START ->
          parameter(parameters, 0) instanceof Integer line && isLine(line)
              ? document.offsetOf(new TextPoint(line, 0))
              : null;
      case LINE_END ->
          parameter(parameters, 0) instanceof Integer line && isLine(line) ? endOf(line) : null;
      case OFFSET_AT_POINT ->
          parameter(parameters, 0) instanceof Point2D point ? offsetAt(point) : null;
      case BOUNDS_FOR_RANGE ->
          parameter(parameters, 0) instanceof Integer first
                  && parameter(parameters, 1) instanceof Integer last
              ? boundsOf(first, last)
              : null;
      case CHILDREN -> viewport.accessibleChildren();
      case VERTICAL_SCROLLBAR -> viewport.verticalBar();
      case HORIZONTAL_SCROLLBAR -> viewport.horizontalBar();
      default -> throw new IllegalArgumentException("Not answered here: " + attribute);
    };
  }

  private static Object parameter(Object[] parameters, int index) {
    return index < parameters.length ? parameters[index] : null;
  }

  private boolean isLine(int line) {
    return line >= 0 && line < document.lineCount();
  }

  /** With the line break, as the text controls of JavaFX count it. */
  private int endOf(int line) {
    return line == document.lineCount() - 1
        ? document.length()
        : document.offsetOf(new TextPoint(line + 1, 0));
  }

  private Integer offsetAt(Point2D onScreen) {
    Point2D point = viewport.screenToLocal(onScreen);
    return point == null || viewport.shown().isEmpty()
        ? null
        : document.offsetOf(viewport.placeAt(point.getX(), point.getY()).point());
  }

  /** The boxes of the visible characters from the first to the last one, on the screen. */
  private Bounds[] boundsOf(int first, int last) {
    List<Rectangle2D> boxes =
        viewport.boundsOf(
            document.pointAt(first), document.pointAt(Math.min(document.length(), last + 1)));
    return boxes.stream()
        .map(box ->
            viewport.localToScreen(
                new BoundingBox(box.getMinX(), box.getMinY(), box.getWidth(), box.getHeight())))
        .toArray(Bounds[]::new);
  }
}
