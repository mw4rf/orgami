package orgami.app.spike.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.PathElement;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import orgami.app.spike.editor.text.OrgToken;
import orgami.app.spike.editor.text.OrgTokenizer;

/** One line of the in-house editor. Its shapes are given in the coordinates of its parent. */
final class RowView extends TextFlow {
  private int line = -1;
  private String text;
  private boolean folded;
  private int composedAt;
  private String composed = "";
  private double measuredWidth = -1;
  private double measuredHeight;

  RowView() {
    // Its parent would give it its preferred width, on one line.
    setManaged(false);
  }

  int line() {
    return line;
  }

  /** Displays a line; does nothing when it already shows the same text. */
  void show(int newLine, String newText, boolean newFolded, int newComposedAt, String newComposed) {
    line = newLine;
    if (newText.equals(text)
        && newFolded == folded
        && newComposedAt == composedAt
        && newComposed.equals(composed)) {
      return;
    }
    text = newText;
    folded = newFolded;
    composedAt = newComposedAt;
    composed = newComposed;
    measuredWidth = -1;
    List<Node> runs = new ArrayList<>();
    int column = 0;
    for (OrgToken token : OrgTokenizer.tokenize(text)) {
      addRun(runs, column, token.start(), null);
      addRun(runs, token.start(), token.end(), token.kind().styleClass());
      column = token.end();
    }
    addRun(runs, column, text.length(), null);
    if (!composed.isEmpty() && composedAt == text.length()) {
      runs.add(run(composed, "composed"));
    }
    if (folded) {
      runs.add(run(" …", "fold-mark"));
    }
    if (runs.isEmpty()) {
      runs.add(run("", null));
    }
    getChildren().setAll(runs);
  }

  /** Adds a range of the text, cut where the text of the input method goes. */
  private void addRun(List<Node> runs, int start, int end, String styleClass) {
    if (!composed.isEmpty() && composedAt >= start && composedAt < end) {
      if (composedAt > start) {
        runs.add(run(text.substring(start, composedAt), styleClass));
      }
      runs.add(run(composed, "composed"));
      runs.add(run(text.substring(composedAt, end), styleClass));
    } else if (start < end) {
      runs.add(run(text.substring(start, end), styleClass));
    }
  }

  private static Text run(String text, String styleClass) {
    Text run = new Text(text);
    run.getStyleClass().add("text");
    if (styleClass != null) {
      run.getStyleClass().add(styleClass);
    }
    return run;
  }

  double heightFor(double width) {
    if (width != measuredWidth) {
      applyCss();
      measuredHeight = Math.ceil(prefHeight(width));
      measuredWidth = width;
    }
    return measuredHeight;
  }

  int columnAt(Point2D inParent) {
    return getHitInfo(parentToLocal(inParent)).getInsertionIndex();
  }

  Rectangle2D caretBounds(int column) {
    double minX = Double.MAX_VALUE;
    double minY = Double.MAX_VALUE;
    double maxY = -Double.MAX_VALUE;
    for (PathElement element : getCaretShape(column, true)) {
      Point2D point = pointOf(element);
      minX = Math.min(minX, point.getX());
      minY = Math.min(minY, point.getY());
      maxY = Math.max(maxY, point.getY());
    }
    // On an empty line the shape is a single point.
    double height = maxY - minY < 1 ? getHeight() : maxY - minY;
    return new Rectangle2D(minX + getLayoutX(), minY + getLayoutY(), 0, height);
  }

  List<PathElement> caretOutline(int column, boolean block) {
    if (block && column < text.length() + composed.length()) {
      return rangeOutline(column, column + 1);
    }
    Rectangle2D bar = caretBounds(column);
    double width = block ? bar.getHeight() / 2 : 0;
    return List.of(
        new MoveTo(bar.getMinX(), bar.getMinY()),
        new LineTo(bar.getMinX(), bar.getMaxY()),
        new LineTo(bar.getMinX() + width, bar.getMaxY()),
        new LineTo(bar.getMinX() + width, bar.getMinY()),
        new ClosePath());
  }

  List<PathElement> rangeOutline(int start, int end) {
    return Arrays.stream(getRangeShape(start, end, false)).map(this::translated).toList();
  }

  private PathElement translated(PathElement element) {
    double x = getLayoutX();
    double y = getLayoutY();
    return switch (element) {
      case MoveTo move -> new MoveTo(move.getX() + x, move.getY() + y);
      case LineTo to -> new LineTo(to.getX() + x, to.getY() + y);
      default -> element;
    };
  }

  private static Point2D pointOf(PathElement element) {
    return switch (element) {
      case MoveTo move -> new Point2D(move.getX(), move.getY());
      case LineTo to -> new Point2D(to.getX(), to.getY());
      default -> throw new IllegalStateException("Unexpected element in the shape of a caret");
    };
  }
}
