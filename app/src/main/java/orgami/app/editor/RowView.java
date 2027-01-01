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
import orgami.app.editor.text.TextPoint;

/**
 * The node of one line of the document, or of the lines that make a paragraph on a page, which
 * wraps on several lines of the screen. Places are those of its {@link RowText}: what is being
 * composed and the sign of a fold are not counted. Shapes and points are in the coordinates of this
 * node.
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

  private RowText text;

  /** Of each line; that of the first one says how the row stands in a page. */
  private List<LineStyle> styles = List.of();

  private boolean folded;
  private int composedAt;
  private Composition composition = Composition.NONE;
  private int displayedLength;
  private double measuredFor = Double.NaN;

  /** The size of the text of the page, and where the line starts in it. */
  private double em;

  private double pageX;

  /** What stands above the row, what its labels need below it, and what is below the last row. */
  private double above;

  private double labelsBelow;
  private double tail;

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

  /** The line that it shows, or the first one. */
  int line() {
    return text == null ? -1 : text.firstLine();
  }

  RowText text() {
    return text;
  }

  /**
   * Shows lines; does nothing when it already shows the same ones in the same way.
   *
   * @param newStyles that of each line
   * @param newPictures what is shown below the text
   * @param room the width that the pictures may take
   * @param newComposition what is being composed in this row, before the place {@code at}
   */
  void fill(
      RowText newText,
      List<LineStyle> newStyles,
      boolean newFolded,
      List<LinePicture> newPictures,
      double room,
      Composition newComposition,
      int at) {
    int newAt = newComposition.isEmpty() ? 0 : at;
    if (!newPictures.equals(pictures) || room != pictureRoom && !pictures.isEmpty()) {
      showPictures(newPictures);
    }
    pictureRoom = room;
    boolean sameText = text != null && newText.isSameText(text);
    // The numbers of the lines may be others.
    text = newText;
    if (sameText
        && newStyles.equals(styles)
        && newFolded == folded
        && newAt == composedAt
        && newComposition.equals(composition)) {
      return;
    }
    styles = List.copyOf(newStyles);
    folded = newFolded;
    composedAt = newAt;
    composition = newComposition;
    fills++;
    busy = true;
    try {
      List<String> classes = new ArrayList<>(styles.getFirst().classes());
      classes.addFirst("line");
      if (!getStyleClass().equals(classes)) {
        getStyleClass().setAll(classes);
      }
      LineFrame frame = frame();
      pseudoClassStateChanged(FIRST, frame != null && frame.first());
      pseudoClassStateChanged(LAST, frame != null && isLast());
      pseudoClassStateChanged(CHECKED, frame != null && frame.checked());
      pseudoClassStateChanged(FOLDED, frame != null && folded);
      List<Node> before = signs.nodes();
      if (signs.show(frame == null ? PLAIN_FRAME : frame, isLast(), folded)) {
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

  /** How the row stands in a page, or null in a text editor. */
  private LineFrame frame() {
    return styles.isEmpty() ? null : styles.getFirst().frame().orElse(null);
  }

  /** Whether the row has the last line of its paragraph, table or block. */
  private boolean isLast() {
    return styles.getLast().frame().filter(LineFrame::last).isPresent();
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
    String shown = text.shown();
    displayedLength = shown.length();
    List<Run> runs = new ArrayList<>();
    int place = 0;
    for (int i = 0; i < styles.size(); i++) {
      int line = text.firstLine() + i;
      // With the line break after it, which has the look of what goes on over it.
      int end = i < styles.size() - 1 ? text.start(line + 1) : shown.length();
      place = addLine(runs, shown, place, end, styles.get(i));
    }
    if (styles.size() > 1) {
      merge(runs);
    }
    if (!composition.isEmpty() && composedAt >= displayedLength) {
      addComposition(runs);
    }
    if (runs.isEmpty() && !showsFoldMark()) {
      runs.add(new Run("", List.of()));
    }
    return runs;
  }

  /** Makes one of the runs that follow each other with the same look, as over a line break. */
  private static void merge(List<Run> runs) {
    List<Run> all = List.copyOf(runs);
    runs.clear();
    for (Run run : all) {
      if (!runs.isEmpty() && runs.getLast().classes().equals(run.classes())) {
        runs.add(new Run(runs.removeLast().text() + run.text(), run.classes()));
      } else {
        runs.add(run);
      }
    }
  }

  private List<String> plain() {
    return frame() == null ? List.of() : List.of(PAGE_RUN);
  }

  /** Adds the runs of one line, with its line break if another follows, and returns its end. */
  private int addLine(List<Run> runs, String shown, int from, int to, LineStyle style) {
    int place = from;
    List<StyledRange> ranges = style.ranges();
    for (StyledRange range : ranges.subList(0, Math.min(ranges.size(), MAX_STYLED))) {
      int start = Math.clamp((long) from + range.start(), place, to);
      int end = Math.clamp((long) from + range.end(), start, to);
      add(runs, shown, place, start, List.of());
      add(runs, shown, start, end, range.classes());
      place = end;
    }
    add(runs, shown, place, to, plain());
    return to;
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

  /** Sets the room of what is displayed around the row and is no part of it. */
  void setAround(double newAbove, double newLabels, double newTail) {
    above = newAbove;
    labelsBelow = newLabels;
    tail = newTail;
  }

  double above() {
    return above;
  }

  double labelsBelow() {
    return labelsBelow;
  }

  double tail() {
    return tail;
  }

  /** The height of the row with all that goes with it. */
  double unitHeight() {
    return above + getHeight() + labelsBelow + tail;
  }

  /** Where the text starts in this node. */
  double startOfText() {
    return snappedLeftInset();
  }

  /** Where the last line of the screen ends, with the sign of a fold. */
  double endOfText() {
    if (isAway()) {
      return 0;
    }
    double end = 0;
    for (Rectangle2D bar : caretAt(displayed(text.length()), true)) {
      end = Math.max(end, bar.getMaxX());
    }
    return showsFoldMark() ? Math.max(end, foldMark.getBoundsInParent().getMaxX()) : end;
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
      if (goesOnBelow() && pictureNodes.isEmpty()) {
        // To the pixel or not: else each line would be a little lower than on the page to read.
        resize(own, visualLine(visualLineCount() - 1).bounds().getMaxY() + getLineSpacing());
      }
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
    return frame() == null || goesOnBelow() ? getLineSpacing() : 0;
  }

  /** Whether the next row of the page has another line of the same paragraph. */
  private boolean goesOnBelow() {
    return frame() != null && !isLast() && !frame().ground();
  }

  // Places and points

  private int displayed(int place) {
    return place > composedAt ? place + composition.text().length() : place;
  }

  private int place(int displayed) {
    int length = composition.text().length();
    int place = displayed <= composedAt ? displayed : Math.max(composedAt, displayed - length);
    return Math.clamp(place, 0, text.length());
  }

  /** A place in the row, and whether it belongs to the character before it. */
  record Hit(int place, boolean upstream) {}

  Hit hit(double x, double y) {
    if (isAway()) {
      return new Hit(0, false);
    }
    double inside = Math.clamp(y, 0, Math.max(0, textHeight - 1));
    HitInfo hit = getHitInfo(new Point2D(x, inside));
    TextPoint point = text.point(place(Math.min(hit.getInsertionIndex(), displayedLength)));
    int line = point.line();
    int start = text.start(line);
    int column = Boundaries.snap(text.content(line), point.column());
    int prefix = prefix(line);
    if (line > text.firstLine() && column <= prefix) {
      // Between the last character of a line and the first one of the next, where the text may
      // wrap: the caret stays on the line of the screen that was clicked.
      return visualLineOf(start + prefix, false) == visualLineAt(inside)
          ? new Hit(start + prefix, false)
          : new Hit(start - 1, false);
    }
    // What is drawn in the place of these characters is not the text.
    return column < prefix
        ? new Hit(prefix, false)
        : new Hit(start + column, !hit.isLeading() && column > prefix);
  }

  private int visualLineAt(double y) {
    int index = visualLineCount() - 1;
    while (index > 0 && visualLine(index).bounds().getMinY() > y) {
      index--;
    }
    return index;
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

  /** The state of the title that the line is, or null. */
  Node task() {
    return isAway() ? null : signs.task();
  }

  boolean isOnTask(double x, double y) {
    return task() != null && signs.isOnTask(x, y);
  }

  boolean isOnSign(double x, double y) {
    return sign() != null && signs.isOnMark(x, y);
  }

  /** The characters at the start of a line that are not shown, or drawn as something else. */
  int prefix(int line) {
    int prefix = styles.get(line - text.firstLine()).frame().map(LineFrame::prefix).orElse(0);
    return Math.min(prefix, text.content(line).length());
  }

  /** The lines of the screen that this line takes. */
  int visualLineCount() {
    return isAway() ? 1 : getLayoutInfo().getTextLineCount();
  }

  /** The line of the screen that shows the caret. */
  int visualLineOf(int place, boolean upstream) {
    if (isAway()) {
      return 0;
    }
    List<TextLineInfo> lines = getLayoutInfo().getTextLines(false);
    int at = displayed(place) - (upstream ? 1 : 0);
    for (int i = 0; i < lines.size() - 1; i++) {
      if (at < lines.get(i).end()) {
        return i;
      }
    }
    return lines.size() - 1;
  }

  /** The height of the line of the screen that has a place of its text; 0 for its start. */
  double topOf(TextPoint point) {
    int column = Math.max(point.column(), prefix(point.line()));
    return text.place(point) == 0 || isAway()
        ? 0
        : visualLine(visualLineOf(text.start(point.line()) + column, false)).bounds().getMinY();
  }

  private TextLineInfo visualLine(int index) {
    return getLayoutInfo().getTextLine(index, false);
  }

  int startOfVisualLine(int index) {
    int place = place(visualLine(index).start());
    int line = text.lineOf(place);
    // Not among the blanks that are not shown.
    return line == text.firstLine() ? place : Math.max(place, text.start(line) + prefix(line));
  }

  /** The end of a line of the screen; before a line break that it wraps at, never after it. */
  int endOfVisualLine(int index) {
    int place = place(visualLine(index).end());
    int line = text.lineOf(place);
    boolean wrapsAtBreak =
        index < visualLineCount() - 1
            && line > text.firstLine()
            && place <= text.start(line) + prefix(line);
    return wrapsAtBreak ? text.start(line) - 1 : place;
  }

  /** Whether a place is just before the end of one of the lines, inside the row. */
  boolean isBeforeBreak(int place) {
    return place < text.length() && text.lineOf(place + 1) != text.lineOf(place);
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
  List<Rectangle2D> caret(int place, boolean upstream, boolean inComposition) {
    int at =
        inComposition && !composition.isEmpty()
            ? composedAt + composition.caret()
            : displayed(place);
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

  /**
   * A line under a range of characters, at the foot of its {@link #range}: the one of JavaFX is
   * drawn through small characters that share a line with large ones.
   */
  List<PathElement> underline(int start, int end) {
    List<PathElement> line = new ArrayList<>();
    double left = 0;
    double right = 0;
    double foot = 0;
    boolean open = false;
    for (PathElement element : range(start, end)) {
      if (element instanceof MoveTo move) {
        if (open) {
          line.add(new MoveTo(left, foot));
          line.add(new LineTo(right, foot));
        }
        open = true;
        left = move.getX();
        right = left;
        foot = move.getY() - 1;
      } else if (element instanceof LineTo to) {
        left = Math.min(left, to.getX());
        right = Math.max(right, to.getX());
        foot = Math.max(foot, to.getY() - 1);
      }
    }
    if (open) {
      line.add(new MoveTo(left, foot));
      line.add(new LineTo(right, foot));
    }
    return line;
  }

  /** The outline of a range of characters. */
  List<PathElement> range(int start, int end) {
    return start == end || isAway()
        ? List.of()
        : Arrays.asList(getRangeShape(displayed(start), displayed(end), false));
  }
}
