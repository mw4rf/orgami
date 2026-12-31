package orgami.app.theme;

import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.shape.SVGPath;

/** The icons of the interface: lines on a square of 16 units, drawn in {@code -og-icon}. */
public enum Icon {
  SIDEBAR("M2.5 3.5h11v9h-11z M6.5 3.5v9"),
  INSPECTOR("M2.5 3.5h11v9h-11z M9.5 3.5v9"),
  BACK("M9.5 4L5.5 8l4 4"),
  FORWARD("M6.5 4l4 4-4 4"),
  ADD("M8 3.5v9 M3.5 8h9"),
  SEARCH("M7 3a4 4 0 1 1 0 8a4 4 0 1 1 0-8z M10 10l3 3"),
  FOLDER("M2.5 12.5v-9h4l1.5 2h5.5v7z"),
  SCHEDULED("M3 4.5h10v8.5h-10z M3 7.5h10 M5.5 3v2.5 M10.5 3v2.5"),
  DEADLINE("M4.5 13.5v-10 M4.5 3.5h7.5l-2 2.75l2 2.75h-7.5"),
  CHECK("M4.5 8.2l2.4 2.4l4.6-5"),
  CLOSE("M4.5 4.5l7 7 M11.5 4.5l-7 7"),
  REMOVE("M3.5 8h9"),
  FIT("M2.5 6v-3.5h3.5 M10 2.5h3.5v3.5 M13.5 10v3.5h-3.5 M6 13.5h-3.5v-3.5"),
  UP("M8 12.5v-9 M4.5 7l3.5-3.5l3.5 3.5"),
  DOWN("M8 3.5v9 M4.5 9l3.5 3.5l3.5-3.5"),
  /** To the right with a tail: what is chosen opens. */
  GO("M3 8h10 M9.5 4.5l3.5 3.5l-3.5 3.5"),
  /** Up and to the right: it opens elsewhere. */
  OPEN("M4.5 11.5l7-7 M6 4.5h5.5v5.5"),
  SORT("M3.5 4.5h9 M3.5 8h6 M3.5 11.5h3"),
  RESET("M4 5.5a4.8 4.8 0 1 1-.6 4 M3.5 2.8v3h3"),
  PENCIL("M3 13l.7-3.2l6.9-6.9l2.5 2.5l-6.9 6.9z M9 4.5l2.5 2.5"),
  MENU("M2.5 4h11 M2.5 8h11 M2.5 12h11"),
  /** A sheet with a turned corner: a file. */
  PAGE("M4 2.5h5l3 3v8h-8z M9 2.5v3h3"),
  BOX("M3 3h10v10h-10z"),
  BOX_CHECKED("M3 3h10v10h-10z M5.3 8.1l2 2l3.6-4.2"),
  HEADING("M3 4.5h10 M5 8h8 M5 11.5h5"),
  BOOKMARK("M4.5 2.5h7v11l-3.5-3l-3.5 3z"),
  /** The mark of the application: a bird folded in paper. */
  BIRD(
      "M1.5 2.5L8.8 5.6L7.2 10.4z M8.8 5.6L11.4 3.2L14.8 4.8L12.2 5.3L10.6 10.6L7.2 10.4"
          + " M8.8 5.6L10.6 10.6L6.4 13.8L4.2 13.8L7.2 10.4");

  /** Side of the square on which the paths are drawn. */
  private static final double SIZE = 16;

  private final String path;

  Icon(String path) {
    this.path = path;
  }

  /** Makes a node that shows the icon; the text that explains it belongs to its owner. */
  public Node node() {
    SVGPath shape = new SVGPath();
    shape.setContent(path);
    shape.getStyleClass().add("icon-shape");
    shape.setManaged(false);
    Region box = new IconBox(shape);
    box.getStyleClass().add("icon");
    box.setMouseTransparent(true);
    return box;
  }

  /** Keeps the drawing at its place in the square, whatever the bounds of its lines. */
  private static final class IconBox extends Region {
    IconBox(SVGPath shape) {
      getChildren().add(shape);
      setMinSize(SIZE, SIZE);
      setPrefSize(SIZE, SIZE);
      setMaxSize(SIZE, SIZE);
    }
  }
}
