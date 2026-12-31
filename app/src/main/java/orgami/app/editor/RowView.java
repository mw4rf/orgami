package orgami.app.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.PathElement;
import javafx.scene.text.HitInfo;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.scene.text.TextLineInfo;
import orgami.app.controls.PageMeasures;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.TextLine;

/**
 * The node of one line of the document, which wraps on several lines of the screen. Columns are
 * those of the document: what is being composed and the sign of a fold are not counted. Shapes and
 * points are in the coordinates of this node.
 *
 * <p>Pictures are below the text and are no part of it: a click on one goes to the text above.
 */
final class RowView extends TextFlow {
  /** The height of a line of text is not known before the first layout. */
  static final double NO_WRAP = -1;

  static final PseudoClass FIRST = PseudoClass.getPseudoClass("first");
  static final PseudoClass LAST = PseudoClass.getPseudoClass("last");
  private static final PseudoClass CHECKED = PseudoClass.getPseudoClass("checked");
  private static final PseudoClass FOLDED = PseudoClass.getPseudoClass("folded");

  /** The class of the characters of a page. */
  private static final String PAGE_RUN = "page-run";

  /** The class of characters without width. */
  private static final String HIDDEN = "page-hidden";

  /** Keeps the height of a line of which nothing is shown; it is no part of the text. */
  private static final String NOTHING = "\u200b";

  private static final List<String> COMPOSED = List.of("composed");

  /** The space above a picture, and below the last one. */
  private static final double PICTURE_GAP = 4;

  /** Of a line in a page that is too narrow for it. */
  private static final double MIN_WIDTH = 80;

  /**
   * The styled ranges that a line shows; what follows is plain. Each one is a node to lay out: a
   * line of 100,000 characters with 2,900 links and as many bold words took a second for each key.
   */
  static final int MAX_STYLED = 500;

  /** A run of characters of one style. */
  private record Run(String text, List<String> classes) {}

  /** Called when something else than this class makes the layout void, such as a new font. */
  private final Runnable stale;

  /** The last child of a line whose fold hides others. */
  private final FoldMark foldMark;

  /** The nodes of the pictures, after all the others; not managed, so that no text flows round. */
  private final List<Node> pictureNodes = new ArrayList<>();

  /** What a line of a page has beside its text, after the runs. */
  private final SignNodes signs;

  private List<LinePicture> pictures = List.of();

  /** The width that a text in the place of a picture may take. */
  private double pictureRoom;

  /** The height of the text alone. */
  private double textHeight;

  private int line = -1;
  private TextLine text;
  private LineStyle style;
  private boolean folded;
  private int composedAt;
  private Composition composition = Composition.NONE;
  private int displayedLength;
  private double measuredFor = Double.NaN;

  /** The size of the text of the page, and where the line starts in it. */
  private double em;

  private double pageX;

  private boolean busy;

  /** How many times the runs were made and the text was laid out, for the tests. */
  int fills;

  int measures;

  <T extends FoldMark.Folds & SignNodes.Signs> RowView(Runnable stale, T folds) {
    this.stale = stale;
    foldMark = new FoldMark(this::line, folds);
    signs = new SignNodes(this::line, folds);
    // Its parent would give it its preferred width, on one line.
    setManaged(false);
    setMouseTransparent(true);
    getStyleClass().add("line");
  }

  int line() {
    return line;
  }

  /**
   * Shows a line; does nothing when it already shows the same one in the same way.
   *
   * @param newPictures what is shown below the text
   * @param room the width that the pictures may take
   * @param newComposition what is being composed in this line, before the column {@code at}
   */
  void fill(
      int newLine,
      TextLine newText,
      LineStyle newStyle,
      boolean newFolded,
      List<LinePicture> newPictures,
      double room,
      Composition newComposition,
      int at) {
    line = newLine;
    int newAt = newComposition.isEmpty() ? 0 : at;
    if (!newPictures.equals(pictures) || room != pictureRoom && !pictures.isEmpty()) {
      showPictures(newPictures);
    }
    pictureRoom = room;
    if (newText == text
        && newStyle.equals(style)
        && newFolded == folded
        && newAt == composedAt
        && newComposition.equals(composition)) {
      return;
    }
    text = newText;
    style = newStyle;
    folded = newFolded;
    composedAt = newAt;
    composition = newComposition;
    fills++;
    busy = true;
    try {
      List<String> classes = new ArrayList<>(style.classes());
      classes.addFirst("line");
      if (!getStyleClass().equals(classes)) {
        getStyleClass().setAll(classes);
      }
      LineFrame frame = frame();
      pseudoClassStateChanged(FIRST, frame != null && frame.first());
      pseudoClassStateChanged(LAST, frame != null && frame.last());
      pseudoClassStateChanged(CHECKED, frame != null && frame.checked());
      pseudoClassStateChanged(FOLDED, frame != null && folded);
      List<Node> before = signs.nodes();
      if (signs.show(frame == null ? PLAIN_FRAME : frame, folded)) {
        getChildren().removeAll(before);
      }
      show(runs());
    } finally {
      busy = false;
    }
    measuredFor = Double.NaN;
  }

  private static final LineFrame PLAIN_FRAME =
      new LineFrame(0, 0, 0, LineFrame.NONE, 0, false, false, false, false, false);

  /** How the line stands in a page, or null in a text editor. */
  private LineFrame frame() {
    return style == null ? null : style.frame().orElse(null);
  }

  /** Whether the line takes no room. */
  boolean isAway() {
    return frame() != null && frame().away();
  }

  private boolean showsFoldMark() {
    return folded && signs.mark() == null;
  }

  private List<Run> runs() {
    List<Run> runs = textRuns();
    if (frame() != null
        && runs.stream().allMatch(run -> run.text().isEmpty() || run.classes().contains(HIDDEN))) {
      runs.removeIf(run -> run.text().isEmpty());
      runs.add(new Run(NOTHING, List.of(PAGE_RUN)));
    }
    return runs;
  }

  private List<Run> textRuns() {
    String shown = DisplayText.of(text.content());
    displayedLength = shown.length();
    List<Run> runs = new ArrayList<>();
    int column = 0;
    List<StyledRange> ranges = style.ranges();
    for (StyledRange range : ranges.subList(0, Math.min(ranges.size(), MAX_STYLED))) {
      int start = Math.clamp(range.start(), column, displayedLength);
      int end = Math.clamp(range.end(), start, displayedLength);
      add(runs, shown, column, start, List.of());
      add(runs, shown, start, end, range.classes());
      column = end;
    }
    add(runs, shown, column, displayedLength, frame() == null ? List.of() : List.of(PAGE_RUN));
    if (!composition.isEmpty() && composedAt >= displayedLength) {
      addComposition(runs);
    }
    if (runs.isEmpty() && !showsFoldMark()) {
      runs.add(new Run("", List.of()));
    }
    return runs;
  }

  /** Adds a range of the text, cut where the composition goes. */
  private void add(List<Run> runs, String shown, int start, int end, List<String> classes) {
    if (start >= end) {
      return;
    }
    if (!composition.isEmpty() && composedAt >= start && composedAt < end) {
      if (composedAt > start) {
        runs.add(new Run(shown.substring(start, composedAt), classes));
      }
      addComposition(runs);
      runs.add(new Run(shown.substring(composedAt, end), classes));
    } else {
      runs.add(new Run(shown.substring(start, end), classes));
    }
  }

  private void addComposition(List<Run> runs) {
    String shown = DisplayText.of(composition.text());
    displayedLength += shown.length();
    int column = 0;
    for (StyledRange clause : composition.ranges()) {
      if (clause.start() > column) {
        runs.add(new Run(shown.substring(column, clause.start()), composed(COMPOSED)));
      }
      runs.add(new Run(shown.substring(clause.start(), clause.end()), composed(clause.classes())));
      column = clause.end();
    }
    if (column < shown.length()) {
      runs.add(new Run(shown.substring(column), composed(COMPOSED)));
    }
  }

  private List<String> composed(List<String> classes) {
    if (frame() == null) {
      return classes;
    }
    List<String> all = new ArrayList<>(classes);
    all.addFirst(PAGE_RUN);
    return all;
  }

  /** Changes the nodes that differ, so that a key typed creates none. */
  private void show(List<Run> runs) {
    ObservableList<Node> nodes = getChildren();
    nodes.removeAll(pictureNodes);
    nodes.removeAll(signs.nodes());
    nodes.remove(foldMark);
    if (nodes.size() > runs.size()) {
      nodes.remove(runs.size(), nodes.size());
    }
    for (int i = 0; i < runs.size(); i++) {
      Run run = runs.get(i);
      if (i == nodes.size()) {
        Text node = new Text();
        node.getStyleClass().add("text");
        nodes.add(node);
      }
      Text node = (Text) nodes.get(i);
      if (!node.getText().equals(run.text())) {
        node.setText(run.text());
      }
      List<String> old = node.getStyleClass();
      if (!old.subList(1, old.size()).equals(run.classes())) {
        List<String> classes = new ArrayList<>(run.classes());
        classes.addFirst("text");
        node.getStyleClass().setAll(classes);
      }
    }
    if (showsFoldMark()) {
      nodes.add(foldMark);
    }
    nodes.addAll(signs.nodes());
    nodes.addAll(pictureNodes);
  }

  private void showPictures(List<LinePicture> shown) {
    pictures = shown;
    busy = true;
    try {
      getChildren().removeAll(pictureNodes);
      pictureNodes.clear();
      for (LinePicture picture : shown) {
        Node node =
            switch (picture) {
              case LinePicture.Drawn drawn -> {
                ImageView view = new ImageView(drawn.image());
                view.setFitWidth(drawn.width());
                view.setFitHeight(drawn.height());
                view.getStyleClass().add("picture");
                view.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
                view.setAccessibleText(drawn.name());
                yield view;
              }
              case LinePicture.Told told -> {
                Label label = new Label(told.name());
                label.getStyleClass().add("picture-told");
                yield label;
              }
            };
        node.setManaged(false);
        pictureNodes.add(node);
      }
      getChildren().addAll(pictureNodes);
    } finally {
      busy = false;
    }
    measuredFor = Double.NaN;
  }

  /** Takes this node away until it is filled again, without keeping an image for it. */
  void hide() {
    if (!pictures.isEmpty()) {
      showPictures(List.of());
    }
    setVisible(false);
  }

  /**
   * Lays the line out in a page: after its margin and its signs. Some lines take no room.
   *
   * @param width of the page
   * @param size of the text of the page
   */
  void measurePage(double width, double size) {
    boolean away = isAway();
    if (isVisible() == away) {
      setVisible(!away);
      measuredFor = Double.NaN;
    }
    if (away) {
      pageX = 0;
      resize(width, 0);
      return;
    }
    LineFrame frame = frame();
    if (frame == null) {
      pageX = 0;
      measure(width);
      return;
    }
    em = size;
    signs.nodes().forEach(Node::applyCss);
    double pad = frame.ground() ? PageMeasures.block(em) : 0;
    pageX =
        PageMeasures.margin(em, frame.depth())
            + PageMeasures.list(em, frame.indent() + 1)
            + frame.signs() * PageMeasures.sign(em)
            + signs.width(em)
            + pad;
    measure(Math.max(MIN_WIDTH, width - pageX - pad));
  }

  /** Where the line starts in its page. */
  double pageX() {
    return pageX;
  }

  private void placeSigns() {
    if (signs.nodes().isEmpty()) {
      return;
    }
    double size = 0;
    for (Node node : getChildren()) {
      if (node instanceof Text one) {
        size = Math.max(size, one.getFont().getSize());
      }
    }
    signs.place(
        em,
        snappedLeftInset(),
        snappedTopInset() + PageMeasures.line(size) / 2,
        getWidth(),
        getHeight(),
        snappedRightInset());
  }

  /** The nodes of what is below the text, for a screen reader. */
  List<Node> pictureNodes() {
    return Collections.unmodifiableList(pictureNodes);
  }

  @Override
  public void requestLayout() {
    super.requestLayout();
    // Null while the constructor of the superclass runs.
    if (stale != null && !busy) {
      measuredFor = Double.NaN;
      stale.run();
    }
  }

  /** Lays the text out for a width, or on one line for {@link #NO_WRAP}. */
  void measure(double width) {
    if (width == measuredFor) {
      return;
    }
    measures++;
    busy = true;
    try {
      applyCss();
      double own = width == NO_WRAP ? Math.ceil(prefWidth(-1)) + 1 : width;
      textHeight = Math.ceil(prefHeight(own));
      // The flow has it between its own lines only; the next line of the document is as far.
      double height = heightOfText();
      for (Node picture : pictureNodes) {
        height += PICTURE_GAP;
        if (picture instanceof Label told) {
          told.resize(Math.min(pictureRoom, Math.ceil(told.prefWidth(-1))), told.prefHeight(-1));
        }
        picture.relocate(snappedLeftInset(), height);
        height += Math.ceil(picture.getLayoutBounds().getHeight());
      }
      resize(own, pictureNodes.isEmpty() ? height : height + PICTURE_GAP);
      layout();
      placeSigns();
    } finally {
      busy = false;
    }
    measuredFor = width;
  }

  /** The height of the text, as far as the next line, without the pictures. */
  double heightOfText() {
    return textHeight + spacingBelow();
  }

  /**
   * On a page only the lines of a paragraph are so far apart: the space after its last one, and
   * after the other lines, is that of the page.
   */
  private double spacingBelow() {
    LineFrame frame = frame();
    return frame != null && (frame.last() || frame.ground()) ? 0 : getLineSpacing();
  }

  // Columns and points

  private int displayed(int column) {
    return column > composedAt ? column + composition.text().length() : column;
  }

  private int column(int displayed) {
    int length = composition.text().length();
    int column = displayed <= composedAt ? displayed : Math.max(composedAt, displayed - length);
    return Math.clamp(column, 0, text.content().length());
  }

  /** A place in the line, and whether it belongs to the character before it. */
  record Hit(int column, boolean upstream) {}

  Hit hit(double x, double y) {
    if (isAway()) {
      return new Hit(0, false);
    }
    double inside = Math.clamp(y, 0, Math.max(0, textHeight - 1));
    HitInfo hit = getHitInfo(new Point2D(x, inside));
    int column =
        Boundaries.snap(text.content(), column(Math.min(hit.getInsertionIndex(), displayedLength)));
    int prefix = frame() == null ? 0 : Math.min(frame().prefix(), text.content().length());
    // What is drawn in the place of these characters is not the text.
    return column < prefix
        ? new Hit(prefix, false)
        : new Hit(column, !hit.isLeading() && column > prefix);
  }

  boolean isOnFoldMark(double x, double y) {
    return showsFoldMark() && foldMark.getBoundsInParent().contains(x, y);
  }

  /** The sign that this line hides others, or null. */
  FoldMark foldMark() {
    return showsFoldMark() ? foldMark : null;
  }

  /** The box or the triangle of the line, or null. */
  Node sign() {
    return isAway() ? null : signs.mark();
  }

  boolean isOnSign(double x, double y) {
    return sign() != null && signs.isOnMark(x, y);
  }

  /** The characters at the start of the line that are drawn as something else. */
  int prefix() {
    return frame() == null ? 0 : frame().prefix();
  }

  /** The lines of the screen that this line takes. */
  int visualLineCount() {
    return isAway() ? 1 : getLayoutInfo().getTextLineCount();
  }

  /** The line of the screen that shows the caret. */
  int visualLineOf(int column, boolean upstream) {
    if (isAway()) {
      return 0;
    }
    List<TextLineInfo> lines = getLayoutInfo().getTextLines(false);
    int at = displayed(column) - (upstream ? 1 : 0);
    for (int i = 0; i < lines.size() - 1; i++) {
      if (at < lines.get(i).end()) {
        return i;
      }
    }
    return lines.size() - 1;
  }

  private TextLineInfo visualLine(int index) {
    return getLayoutInfo().getTextLine(index, false);
  }

  int startOfVisualLine(int index) {
    return column(visualLine(index).start());
  }

  int endOfVisualLine(int index) {
    return column(visualLine(index).end());
  }

  double heightOfVisualLine() {
    return visualLine(0).bounds().getHeight();
  }

  /** The height at which a click falls on a line of the screen. */
  double middleOfVisualLine(int index) {
    if (isAway()) {
      return 0;
    }
    Rectangle2D bounds = visualLine(index).bounds();
    return (bounds.getMinY() + bounds.getMaxY()) / 2;
  }

  /**
   * The bars of the caret: two half ones where left-to-right and right-to-left text meet.
   *
   * @param inComposition whether it is the caret of the input method, in the composed text
   */
  List<Rectangle2D> caret(int column, boolean upstream, boolean inComposition) {
    int at =
        inComposition && !composition.isEmpty()
            ? composedAt + composition.caret()
            : displayed(column);
    boolean before = upstream && at > 0 && !(inComposition && !composition.isEmpty());
    return caretAt(before ? at - 1 : at, !before);
  }

  /** The bar before a character of the composition. */
  Rectangle2D composedCharacter(int offset) {
    int at = composedAt + Math.clamp(offset, 0, composition.text().length());
    return caretAt(at, true).getFirst();
  }

  private List<Rectangle2D> caretAt(int displayed, boolean leading) {
    List<Rectangle2D> bars = new ArrayList<>(1);
    Point2D from = Point2D.ZERO;
    for (PathElement element : getCaretShape(displayed, leading)) {
      switch (element) {
        case MoveTo move -> from = new Point2D(move.getX(), move.getY());
        case LineTo to ->
            bars.add(
                new Rectangle2D(
                    Math.min(from.getX(), to.getX()),
                    Math.min(from.getY(), to.getY()),
                    0,
                    Math.abs(to.getY() - from.getY())));
        default -> {}
      }
    }
    // The shape of an empty line may be a point.
    if (bars.isEmpty() || bars.getFirst().getHeight() < 1) {
      double top = snappedTopInset();
      double high = Math.max(0, textHeight - top - snappedBottomInset());
      return List.of(new Rectangle2D(from.getX(), top, 0, high));
    }
    return bars;
  }

  /** The outline of a range of characters. */
  List<PathElement> range(int start, int end) {
    return start == end || isAway()
        ? List.of()
        : Arrays.asList(getRangeShape(displayed(start), displayed(end), false));
  }
}
