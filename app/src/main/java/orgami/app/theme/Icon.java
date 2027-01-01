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
  /** A calendar before another one: the other calendars. */
  CALENDARS("M2.5 4h11v9.5h-11z M2.5 7h11 M5.5 2.5v2.5 M10.5 2.5v2.5 M5.8 10.2l1.6 1.6 2.9-3"),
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
  /** A disc of which one half is hatched: the appearance. */
  CONTRAST(
      "M8 2.5a5.5 5.5 0 1 1 0 11a5.5 5.5 0 1 1 0-11z M8 2.5v11 M8 5.2h4.7 M8 8h5.4"
          + " M8 10.8h4.7"),
  LIST("M3 4.5h.4 M6 4.5h7 M3 8h.4 M6 8h7 M3 11.5h.4 M6 11.5h7"),
  /** Two links of a chain. */
  LINK(
      "M6.8 9.2a2.5 2.5 0 0 0 3.6 0l2.2-2.2a2.5 2.5 0 0 0-3.6-3.6l-1 1"
          + " M9.2 6.8a2.5 2.5 0 0 0-3.6 0l-2.2 2.2a2.5 2.5 0 0 0 3.6 3.6l1-1"),
  /** A clock with its hands: the time of now, and time that is measured. */
  CLOCK("M8 2.5a5.5 5.5 0 1 1 0 11a5.5 5.5 0 1 1 0-11z M8 5v3.2l2.3 1.4"),
  /** A sheet with lines: a note. */
  NOTE("M3.5 2.5h9v11h-9z M6 5.5h4 M6 8h4 M6 10.5h2"),
  /** Two marks of a quotation: words that name something. */
  QUOTE("M7 8.5h-3.5v-3.5h3.5v3.5c0 1.6-.9 2.6-2.5 3 M13 8.5h-3.5v-3.5h3.5v3.5c0 1.6-.9 2.6-2.5 3"),
  /** An arrow that goes down into a tray: what is captured. */
  TRAY("M8 2.5v6 M5.3 6l2.7 2.7l2.7-2.7 M2.5 9.5v4h11v-4"),
  /** The mark of a heading of Org. */
  STAR("M8 3.2v9.6 M3.85 5.6l8.3 4.8 M12.15 5.6l-8.3 4.8"),
  BELL(
      "M3.2 11.5h9.6c-1.1-1.1-1.3-2.4-1.3-4.7a3.5 3.5 0 0 0-7 0c0 2.3-.2 3.6-1.3 4.7z M6.8 13.6h2.4"),
  SYNC(
      "M13 6.6a5.2 5.2 0 0 0-9.3-1.7 M3.4 2.4v2.8h2.8 M3 9.4a5.2 5.2 0 0 0 9.3 1.7 M12.6 13.6v-2.8h-2.8"),
  SHIELD("M8 2.3l4.8 1.8v3.7c0 2.9-2 4.9-4.8 5.9c-2.8-1-4.8-3-4.8-5.9v-3.7z"),
  WINDOW("M2.5 3h11v10h-11z M2.5 6h11"),
  KEYBOARD("M1.8 4.5h12.4v7.5h-12.4z M4.4 7h.2 M6.8 7h.2 M9.2 7h.2 M11.5 7h.2 M5.2 9.6h5.6"),
  FILTER("M2.5 3.5h11l-4.2 5.2v4.3l-2.6-1.4v-2.9z"),
  MORE(
      "M3.5 7.5a.5 .5 0 1 1 0 1a.5 .5 0 1 1 0-1z M8 7.5a.5 .5 0 1 1 0 1a.5 .5 0 1 1 0-1z"
          + " M12.5 7.5a.5 .5 0 1 1 0 1a.5 .5 0 1 1 0-1z"),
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
