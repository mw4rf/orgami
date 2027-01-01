package orgami.app.editor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.HLineTo;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.VLineTo;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import orgami.app.controls.PageMeasures;
import orgami.app.editor.AgeLines.AgeNode;
import orgami.app.editor.LineMarks.Kind;
import orgami.app.editor.LineMarks.Removed;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.Touch;
import orgami.app.editor.MarkNodes.Beside;
import orgami.app.editor.MarkNodes.Between;
import orgami.app.editor.MarkNodes.Labels;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextLine;
import orgami.app.editor.text.TextPoint;
import orgami.engine.preferences.EditorPreferences.LineNumbers;

/**
 * The visible rows of a document, with the caret, the selection and the scroll bars. Only these
 * have nodes; a node goes with its line while the line is visible, and to another one after.
 *
 * <p>A row shows a line. On a page it shows a whole paragraph, whose lines the document has as rows
 * of their own: a row here has the number of that of its first line, {@link #startOf(int)} and
 * {@link #next} go from one to another, and {@link RowText} says which character is which.
 *
 * <p>No height is known for the lines that are not visible. What is kept is the line at the top and
 * how far it is scrolled, and the scroll bar counts lines, not pixels.
 *
 * <p>It is not managed by its parent: a layout here, as for each key typed, lays out nothing else.
 * Points are in the coordinates of this node, which are those of the editor.
 */
final class Viewport extends Region {
  static final double PADDING = 8;

  /** Under the last line of a page. */
  private static final double PAGE_END = 24;

  /** What is laid out to know the height of a page; the height of the rest is guessed. */
  private static final double MEASURED = 1_500;

  private static final double MIN_WRAP_WIDTH = 40;

  /** The room between the numbers of the lines and the text. */
  private static final double GUTTER_GAP = 12;

  private static final int LEAST_DIGITS = 2;

  /** Between the end of a line and its labels. */
  private static final double LABEL_GAP = 12;

  /** The height of the sign of a place where something was removed. */
  private static final double GONE = 9;

  /** Between an age and what is beside it. */
  private static final double AGE_GAP = 4;

  /** The digits that the width of a character is taken from. */
  private static final String UNIT = "0000000000";

  private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current");
  private static final PseudoClass BLOCK = PseudoClass.getPseudoClass("block");

  /** What the control knows and this draws. */
  interface Model extends FoldMark.Folds, SignNodes.Signs, MarkNodes.Words {
    Selection selection();

    /** What the caret and the selection have of a line, for its style. */
    Touch touch(int line);

    boolean caretUpstream();

    boolean blockCaret();

    Composition composition();

    /** Whether the keyboard writes here. */
    boolean focused();

    /** Shows the lines without change that a fold hides. */
    void showGap(int header);
  }

  /**
   * A place found on the screen.
   *
   * @param upstream whether the caret stands after the character before it rather than before the
   *     one after it: at the end of a wrapped line rather than at the start of the next one
   */
  record Place(TextPoint point, boolean upstream) {}

  private final TextDocument document;
  private final Model model;
  private LineStyler styler = LineStyler.PLAIN;
  private LinePictures pictures = LinePictures.NONE;
  private boolean wrapping = true;

  /** The most characters that a line of the screen has; 0 for as many as there is room for. */
  private int columns;

  private LineNumbers numbers = LineNumbers.OFF;

  /** The number of the first line, from 0: the text may be a part of a file. */
  private int firstNumber;

  private boolean currentLineHighlighted;

  private final Pane rows = new Pane();
  private final Path selectionShape = shape("selection");
  private final Path caretShape = shape("caret");
  private final Rectangle currentLine = new Rectangle();
  private final Pane gutter = new Pane();
  private final Text unit = new Text(UNIT);
  private final ScrollBar vertical = bar(Orientation.VERTICAL);
  private final ScrollBar horizontal = bar(Orientation.HORIZONTAL);

  /** The nodes in use, by line; more than the visible ones between two layouts. */
  private final Map<TextLine, RowView> views = new HashMap<>();

  private final List<RowView> free = new ArrayList<>();

  /** The visible lines, from the top. */
  private final List<RowView> shown = new ArrayList<>();

  /** A place in the line at the top, and the height of this line above the edge. */
  private TextPoint top = TextPoint.START;

  private double topOffset = -PADDING;
  private double scrollX;
  private double widest;
  private boolean dirty = true;
  private boolean followCaret;
  private boolean settingBars;

  /** Whether the lines are those of a page, with its margins. */
  private boolean page;

  /** The width of the text of a page in units of its size, as it is read; 0 for all there is. */
  private int pageColumns;

  /** What is above the first line and is scrolled with it, or null. */
  private Region head;

  /** The height that the head had, so that a page at its top stays there. */
  private double headHeight = PADDING;

  /** Has the size of the text of the page, whatever that of a line is. */
  private final Text pageUnit = new Text(" ");

  /** The height that a row had, which is good for the same text only. */
  private record Known(RowText text, double height) {}

  /** The heights of the rows of a page that were laid out for a width, by their first lines. */
  private final Map<TextLine, Known> heights = new HashMap<>();

  private double heightsFor = -1;

  /** Where the caret is to be on the screen, once that can be done; NaN for nowhere. */
  private double caretWanted = Double.NaN;

  private LineMarks marks = LineMarks.NONE;

  /** What stands between the lines, by the line below it, while the marks are the same. */
  private final Map<Integer, Between> betweens = new HashMap<>();

  /** The heights of these for the width that the text has. */
  private final Map<Integer, Double> betweenHeights = new HashMap<>();

  /** Those in use, from the top, each at its place. */
  private final Set<Between> betweenShown = new HashSet<>();

  private final Map<Integer, Labels> labels = new HashMap<>();

  /** How many lines the passages have that were opened. */
  private final Map<Removed, Integer> opened = new IdentityHashMap<>();

  /** What is beside the text: a lane for the changes, and room for others. */
  private final Pane margin = new Pane();

  /** How old the lines are, or null while that is not shown. */
  private AgeLines ages;

  /** The lines that ages are being looked for, or null. */
  private AgeLines awaited;

  /** The ages in sight, beside the lane of the changes. */
  private final Pane ageLane = new Pane();

  /** Measures the ages. Away, but visible, or JavaFX would not style it. */
  private final Text ageUnit = new Text();

  private double agesWidth;

  /** The font that the width is right for; null after other ages. */
  private Font agesFont;

  private final Path addedShape = shape("change-added");
  private final Path addedLine = shape("change-added-line");

  /** Counts for the tests. */
  int layouts;

  int createdViews;

  Viewport(TextDocument document, Model model) {
    this.document = document;
    this.model = model;
    setManaged(false);
    getStyleClass().add("viewport");
    rows.setManaged(false);
    selectionShape.setViewOrder(1);
    caretShape.setViewOrder(-1);
    // The tint is behind what is selected, and the line that says the same is over all of it.
    addedShape.setViewOrder(1.5);
    addedLine.setViewOrder(-0.5);
    margin.setManaged(false);
    margin.setMouseTransparent(true);
    ageLane.setManaged(false);
    ageLane.setPickOnBounds(false);
    ageLane.setCursor(Cursor.DEFAULT);
    ageUnit.setManaged(false);
    ageUnit.relocate(0, -100_000);
    ageUnit.getStyleClass().add("line-age");
    pageUnit.getStyleClass().add("page-unit");
    pageUnit.setManaged(false);
    pageUnit.setVisible(false);
    currentLine.setViewOrder(2);
    currentLine.setManaged(false);
    currentLine.setMouseTransparent(true);
    currentLine.setVisible(false);
    currentLine.getStyleClass().add("current-line");
    gutter.setManaged(false);
    gutter.setMouseTransparent(true);
    // Away, but visible, or JavaFX would not style it.
    unit.setManaged(false);
    unit.relocate(0, -100_000);
    unit.layoutBoundsProperty()
        .addListener((_, _, _) -> {
          if (measuresCharacters()) {
            invalidate();
          }
        });
    getChildren()
        .addAll(
            currentLine,
            addedShape,
            selectionShape,
            rows,
            addedLine,
            margin,
            ageLane,
            ageUnit,
            gutter,
            caretShape,
            unit,
            vertical,
            horizontal);
    // Not subscribe, which calls at once: the control is still being made.
    vertical.valueProperty().addListener((bar, old, now) -> scrollToFraction(now.doubleValue()));
    horizontal.valueProperty().addListener((bar, old, now) -> scrollToX(now.doubleValue()));
    document.addListener(this::follow);
  }

  private static Path shape(String styleClass) {
    Path path = new Path();
    path.setManaged(false);
    path.setMouseTransparent(true);
    path.getStyleClass().add(styleClass);
    return path;
  }

  private static ScrollBar bar(Orientation orientation) {
    ScrollBar bar = new ScrollBar();
    bar.setOrientation(orientation);
    bar.setCursor(Cursor.DEFAULT);
    bar.setManaged(false);
    bar.setMin(0);
    bar.setFocusTraversable(false);
    return bar;
  }

  Path caretNode() {
    return caretShape;
  }

  ScrollBar verticalBar() {
    return vertical;
  }

  ScrollBar horizontalBar() {
    return horizontal;
  }

  List<RowView> shown() {
    return shown;
  }

  void setStyler(LineStyler newStyler) {
    styler = newStyler;
    invalidate();
  }

  /**
   * Has the lines stand as on a page, or as in a text editor.
   *
   * @param newHead what is above the first line; null for nothing
   */
  void setPage(boolean value, Region newHead) {
    if (page == value && head == newHead) {
      return;
    }
    page = value;
    if (head != null) {
      getChildren().remove(head);
    }
    getChildren().remove(pageUnit);
    head = newHead;
    if (page) {
      getChildren().add(pageUnit);
    }
    if (head != null) {
      head.setManaged(false);
      getChildren().add(head);
    }
    heights.clear();
    headHeight = before();
    scrollToTop();
  }

  boolean isPage() {
    return page;
  }

  /** Has the text of a page in a column in the middle, as wide as the page to read has it. */
  void setPageColumns(int wide) {
    if (pageColumns != wide) {
      pageColumns = wide;
      invalidate();
    }
  }

  /** What is free on each side of the text of a page, besides its own margins. */
  private double pageSide() {
    double side = Math.floor((getWidth() - textWidth()) / 2);
    return ages == null ? side : Math.max(ageRoom(), side);
  }

  /** Whether something is in what is above the first line. */
  boolean isInHead(Object target) {
    for (Node node = target instanceof Node one ? one : null;
        node != null;
        node = node.getParent()) {
      if (node == head) {
        return true;
      }
    }
    return false;
  }

  /** The room above the first line. */
  private double before() {
    if (!page) {
      return PADDING;
    }
    return head == null || getWidth() <= 0 ? 0 : Math.ceil(head.prefHeight(textWidth()));
  }

  private double after() {
    return page ? PAGE_END : PADDING;
  }

  private double em() {
    return pageUnit.getFont().getSize();
  }

  void setPictures(LinePictures newPictures) {
    pictures = newPictures;
    invalidate();
  }

  /** Whether long lines go on below. Those of a page always do, as on the page to read. */
  boolean isWrapping() {
    return page || wrapping;
  }

  void setWrapping(boolean wrap) {
    wrapping = wrap;
    scrollX = 0;
    widest = 0;
    followCaret = true;
    invalidate();
  }

  /** Lays the text out in a column of so many characters in the middle; 0 for the whole width. */
  void setColumns(int characters) {
    if (columns != characters) {
      columns = characters;
      followCaret = true;
      invalidate();
    }
  }

  void setNumbers(LineNumbers shown) {
    if (numbers != shown) {
      numbers = shown;
      followCaret = true;
      invalidate();
    }
  }

  /** What numbers are beside the lines. A page has none, as when it is read. */
  LineNumbers numbers() {
    return page ? LineNumbers.OFF : numbers;
  }

  void setFirstNumber(int line) {
    firstNumber = line;
    invalidate();
  }

  int firstNumber() {
    return firstNumber;
  }

  void setCurrentLineHighlighted(boolean highlighted) {
    currentLineHighlighted = highlighted;
    invalidate();
  }

  // Marks

  /** Shows other marks. What is in sight stays where it is as far as it can. */
  void setMarks(LineMarks newMarks) {
    if (newMarks == marks) {
      return;
    }
    keepingInPlace(() -> {
      marks = newMarks;
      opened.clear();
      forgetNodes();
    });
  }

  LineMarks marks() {
    return marks;
  }

  // Ages

  /** Has the lines followed as they are now, for the ages that are being looked for. */
  void awaitAges() {
    awaited = new AgeLines(document);
  }

  /**
   * Shows how old the lines are that {@link #awaitAges} has seen, or nothing any more with null.
   * What is in sight stays where it is as far as it can.
   */
  void setAges(LineAges newAges) {
    if (newAges == null && ages == null) {
      awaited = null;
      return;
    }
    if (newAges != null && awaited == null) {
      throw new IllegalStateException("nobody has waited for them");
    }
    keepingInPlace(() -> {
      ages = newAges == null ? null : awaited;
      awaited = null;
      if (ages != null) {
        ages.show(newAges);
      }
      agesFont = null;
    });
  }

  /** How old a line is; empty while ages are not shown. */
  Optional<LineAges.Age> ageOf(int line) {
    return ages == null ? Optional.empty() : Optional.of(ages.at(line));
  }

  /** The room of the ages on the left, which is the same whatever is typed or scrolled. */
  private double ageRoom() {
    ageUnit.applyCss();
    if (!ageUnit.getFont().equals(agesFont)) {
      agesFont = ageUnit.getFont();
      agesWidth = 0;
      for (String text : ages.texts()) {
        ageUnit.setText(text);
        agesWidth = Math.max(agesWidth, ageUnit.getLayoutBounds().getWidth());
      }
      ageUnit.setText("");
    }
    return Math.ceil(agesWidth) + 2 * AGE_GAP;
  }

  /** Draws the age of the first line of each stretch of lines that are as old. */
  private void drawAges() {
    List<AgeNode> drawn = new ArrayList<>();
    if (ages != null) {
      double right =
          page
              ? pageSide() + 8 - AGE_GAP
              : textLeft() - (numbersWidth() > 0 ? numbersWidth() : Beside.WIDTH + 2) - AGE_GAP;
      LineAges.Age before = ageAbove(shown.getFirst());
      double end = Double.NEGATIVE_INFINITY;
      for (RowView view : shown) {
        if (view.isAway()) {
          continue;
        }
        RowText text = view.text();
        for (int line = text.firstLine(); line <= text.lastLine(); line++) {
          LineAges.Age age = ages.at(line);
          if (age.equals(before)) {
            continue;
          }
          before = age;
          double middle =
              view.getLayoutY()
                  + (line == text.firstLine()
                      ? view.middleOfVisualLine(0)
                      : view.topOf(new TextPoint(line, 0)) + view.heightOfVisualLine() / 2);
          if (middle < end && !drawn.isEmpty()) {
            // Two lines of the file that are one of the page: the first one tells both.
            drawn.getLast().add(age);
            continue;
          }
          AgeNode node = ageNode(drawn.size());
          node.show(age);
          double height = node.getLayoutBounds().getHeight();
          node.setX(Math.round(right - node.getLayoutBounds().getWidth()));
          node.setY(Math.round(middle - height / 2));
          end = middle + height;
          drawn.add(node);
        }
      }
    }
    List<Node> nodes = ageLane.getChildren();
    if (nodes.size() > drawn.size()) {
      nodes.subList(drawn.size(), nodes.size()).clear();
    }
  }

  private AgeNode ageNode(int index) {
    List<Node> nodes = ageLane.getChildren();
    if (index == nodes.size()) {
      AgeNode node = new AgeNode();
      nodes.add(node);
      node.applyCss();
    }
    return (AgeNode) nodes.get(index);
  }

  /** The age of the line in sight above a row, if there is one: on a page a blank one is not. */
  private LineAges.Age ageAbove(RowView view) {
    int row = document.rowOfLine(view.line()) - 1;
    while (page && row > 0 && document.line(document.lineOfRow(row)).isBlank()) {
      row--;
    }
    return row < 0 ? null : ages.at(document.lineOfRow(row));
  }

  /** The ages in sight, from the top, for the tests. */
  List<AgeNode> agesShown() {
    return ageLane.getChildren().stream().map(AgeNode.class::cast).toList();
  }

  /** Changes what stands between the lines, with the line of the caret where it was. */
  private void keepingInPlace(Runnable change) {
    refresh();
    boolean atTop = top.line() == 0 && topOffset <= -headHeight;
    RowView kept = shown.isEmpty() ? null : shownAt(model.selection().caret().line());
    if (kept == null || kept.getLayoutY() < 0 || kept.getLayoutY() >= textHeight()) {
      kept = shown.stream().filter(view -> view.getLayoutY() >= 0).findFirst().orElse(kept);
    }
    int line = kept == null ? -1 : kept.line();
    double y = kept == null ? 0 : kept.getLayoutY();
    change.run();
    if (line >= 0 && !atTop) {
      int row = rowOf(line);
      setTop(row, viewOf(row).above() - y);
    }
    invalidate();
  }

  private void forgetNodes() {
    for (Between between : betweens.values()) {
      rows.getChildren().remove(between);
    }
    for (Labels one : labels.values()) {
      rows.getChildren().remove(one);
    }
    betweens.clear();
    labels.clear();
    forgetHeights();
  }

  private void forgetHeights() {
    betweenHeights.clear();
    heights.clear();
  }

  private final class Openings implements MarkNodes.Opened {
    @Override
    public int lines(Removed removed) {
      return opened.getOrDefault(removed, removed.first());
    }

    @Override
    public void show(Removed removed, int lines) {
      keepingInPlace(() -> {
        opened.put(removed, lines);
        for (int line : List.copyOf(betweens.keySet())) {
          if (marks.at(line).removed().stream().anyMatch(one -> one == removed)) {
            rows.getChildren().remove(betweens.remove(line));
            betweenHeights.remove(line);
          }
        }
      });
    }
  }

  private final Openings openings = new Openings();

  /** The header of the hidden lines whose words stand before a line, or -1. */
  private int gapBefore(int line) {
    int header = marks.gapBefore(line);
    return header >= 0
            && !document.isHidden(header)
            && document.foldOf(header).equals(OptionalInt.of(line - 1))
        ? header
        : -1;
  }

  private boolean isGap(int header) {
    return marks
        .gapOf(header)
        .filter(gap -> document.foldOf(header).equals(OptionalInt.of(gap.last())))
        .isPresent();
  }

  /**
   * What stands before a line, laid out, or null.
   *
   * @param line the number of lines for what stands after the last one
   */
  private Between betweenAt(int line) {
    int gap = gapBefore(line);
    List<Removed> removed = marks.at(line).removed();
    if (gap < 0 && removed.isEmpty()) {
      drop(line);
      return null;
    }
    Between between = betweens.get(line);
    if (between != null && between.gap != gap >= 0) {
      drop(line);
      between = null;
    }
    if (between == null) {
      between =
          new Between(
              removed,
              openings,
              gap < 0 ? null : marks.gapOf(gap).orElseThrow().words(),
              () -> model.showGap(gap),
              model,
              () -> {
                betweenHeights.remove(line);
                invalidate();
              });
      betweens.put(line, between);
      rows.getChildren().add(between);
      // Visible, or JavaFX would not style it, but away until it is placed.
      between.relocate(0, -100_000);
    }
    between.measure(betweenWidth(line));
    betweenHeights.put(line, between.getHeight());
    return between;
  }

  private void drop(int line) {
    Between old = betweens.remove(line);
    if (old != null) {
      rows.getChildren().remove(old);
    }
    betweenHeights.remove(line);
  }

  private double betweenHeight(int line) {
    Between between = betweenAt(line);
    return between == null ? 0 : between.getHeight();
  }

  /** The height of what stands before a line as it was laid out, or else a guess. */
  private double guessedBetween(int line) {
    if (gapBefore(line) < 0 && marks.at(line).removed().isEmpty()) {
      return 0;
    }
    Double known = betweenHeights.get(line);
    if (known != null) {
      return known;
    }
    int lines = gapBefore(line) < 0 ? 0 : 1;
    for (Removed removed : marks.at(line).removed()) {
      lines += openings.lines(removed);
    }
    return lines * 1.4 * em();
  }

  /** Where what stands before a line starts: on a page with the text of its section. */
  private double betweenLeft(int line) {
    if (!page) {
      return 0;
    }
    int beside = Math.min(line, document.lineCount() - 1);
    int depth = styler.style(document, beside, Touch.NONE).frame().map(LineFrame::depth).orElse(0);
    return PageMeasures.margin(em(), depth) + PageMeasures.side();
  }

  private double betweenWidth(int line) {
    double left = betweenLeft(line);
    return Math.max(MIN_WRAP_WIDTH, textWidth() - left - (page ? PageMeasures.side() : 0));
  }

  /** Lays out what stands above a row, below it and at its end. */
  private void measureMarks(RowView view, int next) {
    int line = view.line();
    boolean between = marks.isBetween();
    double above = between ? betweenHeight(line) : 0;
    double below = 0;
    List<LineMarks.Label> texts = marks.at(line).labels();
    if (texts.isEmpty() || view.isAway()) {
      Labels old = labels.remove(line);
      if (old != null) {
        rows.getChildren().remove(old);
      }
    } else {
      Labels own =
          labels.computeIfAbsent(
              line,
              _ -> {
                Labels made = new Labels(texts, model, () -> keepingInPlace(this::forgetHeights));
                rows.getChildren().add(made);
                made.relocate(0, -100_000);
                return made;
              });
      double room = textWidth() - (page ? view.pageX() + PageMeasures.side() : 0);
      double left = room - view.endOfText() - LABEL_GAP;
      if (!own.fit(left)) {
        if (marks.isWriting()) {
          own.squeeze(left);
        } else {
          own.wrap(room);
          below = own.getHeight() + 2;
        }
      }
    }
    double tail = between && next == document.rowCount() ? betweenHeight(document.lineCount()) : 0;
    view.setAround(above, below, tail);
  }

  /** Places what goes with a row that was placed. */
  private void placeMarks(RowView view) {
    double y = Math.round(view.getLayoutY());
    int line = view.line();
    if (view.above() > 0) {
      placeBetween(line, y - view.above());
    }
    if (view.tail() > 0) {
      placeBetween(document.lineCount(), y + view.getHeight() + view.labelsBelow());
    }
    Labels own = labels.get(line);
    if (own != null) {
      boolean below = view.labelsBelow() > 0;
      double x = below ? view.startOfText() : view.endOfText() + LABEL_GAP;
      double middle = view.middleOfVisualLine(view.visualLineCount() - 1);
      own.relocate(
          Math.round(view.getLayoutX() + x),
          Math.round(y + (below ? view.getHeight() : middle - own.getHeight() / 2)));
    }
  }

  private void placeBetween(int line, double y) {
    Between between = betweens.get(line);
    double left = page ? pageSide() + betweenLeft(line) : textLeft() - scrollX;
    between.relocate(left, y);
    betweenShown.add(between);
  }

  /** Draws the added text of the lines in sight, and the signs beside them. */
  private void drawMarks() {
    List<PathElement> tint = new ArrayList<>();
    List<PathElement> under = new ArrayList<>();
    List<Beside> signs = new ArrayList<>();
    if (!marks.isEmpty()) {
      for (RowView view : shown) {
        drawAdded(view, tint, under);
        drawBeside(view, signs);
      }
    }
    addedShape.getElements().setAll(tint);
    addedLine.getElements().setAll(under);
    List<Node> nodes = margin.getChildren();
    if (nodes.size() > signs.size()) {
      nodes.subList(signs.size(), nodes.size()).clear();
    }
  }

  private void drawAdded(RowView view, List<PathElement> tint, List<PathElement> under) {
    if (view.isAway()) {
      return;
    }
    RowText text = view.text();
    for (int line = text.firstLine(); line <= text.lastLine(); line++) {
      for (LineMarks.Range range : marks.at(line).added()) {
        int length = text.content(line).length();
        int from = text.start(line) + Math.min(range.start(), length);
        int to = text.start(line) + Math.min(range.end(), length);
        translate(view, view.range(from, to), tint);
        translate(view, view.underline(from, to), under);
      }
    }
  }

  private void drawBeside(RowView view, List<Beside> signs) {
    int first = view.line();
    double y = view.getLayoutY();
    if (marks.at(first).gone()) {
      double at = view.above() > 0 ? y - view.above() + 2 : y - GONE / 2;
      sign(signs, null, at, GONE, saidOfGone(first));
    }
    int lines = document.lineCount();
    if (view.text().has(lines - 1) || next(rowOf(view.line())) == document.rowCount()) {
      if (marks.at(lines).gone()) {
        double end = y + view.getHeight() + view.labelsBelow();
        sign(signs, null, view.tail() > 0 ? end + 2 : end - GONE, GONE, saidOfGone(lines));
      }
    }
    int last = isGap(first) ? view.text().lastLine() : lastBehind(view);
    boolean any = false;
    boolean all = true;
    for (int line = first; line <= last; line++) {
      boolean inRow = view.text().has(line);
      LineMarks.Mark mark = marks.at(line);
      any |= mark.kind().isPresent() || !inRow && mark.gone();
      all &= mark.kind().equals(Optional.of(Kind.ADDED)) && inRow;
    }
    if (any) {
      double height = Math.max(3, view.getHeight() + view.labelsBelow());
      sign(signs, all ? Kind.ADDED : Kind.CHANGED, y, height, said(view, all));
    }
  }

  /** The last line that the fold of a row hides, or the last one of the row. */
  private int lastBehind(RowView view) {
    return document.foldOf(view.line()).orElse(view.text().lastLine());
  }

  private String said(RowView view, boolean all) {
    StringBuilder text = new StringBuilder();
    for (int line = view.line(); line <= view.text().lastLine() && text.length() < 1_000; line++) {
      text.append(view.text().content(line), 0, Math.min(1_000, view.text().content(line).length()))
          .append(' ');
    }
    String said =
        model.text(
            all ? "editor.marks.added" : "editor.marks.changed", MarkNodes.spoken(text.toString()));
    // There may be no room for them at the end of the line.
    return Stream.concat(
            Stream.of(said),
            marks.isWriting()
                ? marks.at(view.line()).labels().stream().map(LineMarks.Label::spoken)
                : Stream.empty())
        .collect(Collectors.joining(", "));
  }

  /** What is displayed there says itself what it was. */
  private String saidOfGone(int line) {
    return model.text(
        marks.at(line).removed().isEmpty() ? "editor.marks.gone" : "editor.marks.gone.here");
  }

  private void sign(List<Beside> signs, Kind kind, double y, double height, String said) {
    List<Node> nodes = margin.getChildren();
    if (signs.size() == nodes.size()) {
      nodes.add(new Beside());
    }
    Beside sign = (Beside) nodes.get(signs.size());
    sign.show(kind, said);
    // On a page in the margin that its lines have; else between the numbers and the text.
    double x = page ? pageSide() + 8 : textLeft() - Beside.WIDTH - 2;
    sign.resizeRelocate(x, Math.round(y), Beside.WIDTH, Math.round(height));
    signs.add(sign);
  }

  /** The signs in the margin, for the tests. */
  List<Beside> besides() {
    return margin.getChildren().stream().map(Beside.class::cast).toList();
  }

  /** What stands between the lines in sight, from the top. */
  List<Between> betweenShown() {
    return betweenShown.stream().sorted(Comparator.comparingDouble(Node::getLayoutY)).toList();
  }

  /** The labels of a line in sight, or null. */
  Labels labelsOf(int line) {
    return labels.get(line);
  }

  /** The passage under a point, if one is displayed there. */
  Optional<Removed> removedAt(double x, double y) {
    refresh();
    return partAt(x, y)
        .filter(MarkNodes.Block.class::isInstance)
        .map(MarkNodes.Block.class::cast)
        .map(MarkNodes.Block::removed);
  }

  private Optional<Node> partAt(double x, double y) {
    for (Between between : betweenShown) {
      if (between.getBoundsInParent().contains(x, y)) {
        double inX = x - between.getLayoutX();
        double inY = y - between.getLayoutY();
        return between.parts().stream()
            .filter(part -> part.getBoundsInParent().contains(inX, inY))
            .findFirst();
      }
    }
    for (RowView view : shown) {
      Labels own = labels.get(view.line());
      if (own != null) {
        double inX = x - own.getLayoutX();
        double inY = y - own.getLayoutY();
        Optional<Node> label =
            own.nodes().stream()
                .filter(node -> node.getBoundsInParent().contains(inX, inY))
                .findFirst();
        if (label.isPresent()) {
          return label;
        }
      }
    }
    return Optional.empty();
  }

  /** Does what a mark under a point does when it is pressed; false if there is none. */
  boolean pressMark(double x, double y) {
    refresh();
    Optional<Node> part = partAt(x, y);
    if (part.isPresent() && part.get() instanceof MarkNodes.Pressed pressed) {
      if (pressed instanceof MarkNodes.Block block && !block.removed().opens()) {
        return false;
      }
      pressed.press();
      return true;
    }
    return false;
  }

  /** The lines that are displayed before a line, as they are copied; none if it is hidden. */
  List<String> removedLinesBefore(int line) {
    if (line < document.lineCount() && document.isHidden(line)
        || line == document.lineCount() && document.isHidden(line - 1)) {
      return List.of();
    }
    return marks.at(line).removed().stream()
        .flatMap(one -> one.lines().stream().limit(openings.lines(one)))
        .map(LineMarks.Former::text)
        .toList();
  }

  /** Opens or closes the passages before a line that open; false if there is none. */
  boolean pressRemovedAt(int line) {
    List<Removed> opening = marks.at(line).removed().stream().filter(Removed::opens).toList();
    for (Removed removed : opening) {
      boolean closes = openings.lines(removed) > removed.first();
      openings.show(removed, closes ? removed.first() : removed.lines().size());
    }
    return !opening.isEmpty();
  }

  /** Brings a line in view with what stands before it, away from the edges if it was not there. */
  void showChange(int line) {
    refresh();
    document.reveal(line);
    int row = rowOf(line);
    RowView view = viewOf(row);
    RowView there = shownAt(line);
    double begin = there == null ? -1 : there.getLayoutY() - there.above();
    double end = begin + view.unitHeight();
    if (there == null || begin < 0 || end > textHeight()) {
      setTop(row, -Math.min(textHeight() / 4, Math.max(0, textHeight() - view.unitHeight())));
    }
    invalidate();
  }

  private void follow(TextChange change) {
    if (ages != null) {
      ages.follow(change);
    }
    if (awaited != null) {
      awaited.follow(change);
    }
    marks = marks.follow(change.start().line(), change.oldEnd().line(), change.newEnd().line());
    if (change.addedLines() != 0 && !labels.isEmpty()) {
      labels.values().forEach(rows.getChildren()::remove);
      labels.clear();
    }
    if (change.start().equals(TextPoint.START) && document.end().equals(change.newEnd())) {
      widest = 0;
    }
    TextPoint moved = document.clamp(change.moved(top, true));
    if (page && change.start().compareTo(top) < 0 && change.oldEnd().compareTo(top) <= 0) {
      // All that is at the top is still there, perhaps in the paragraph above: it stays in place.
      top = moved;
      invalidate();
      return;
    }
    if (moved.line() != top.line()
        && change.start().line() <= top.line()
        && change.oldEnd().line() >= top.line()) {
      topOffset = 0;
    }
    top = page ? new TextPoint(moved.line(), 0) : moved;
    invalidate();
  }

  /** Something displayed changed: the next pulse lays out, or whoever needs places before it. */
  void invalidate() {
    invalidateHere();
    if (page && getParent() != null) {
      // A page is as high as its text.
      getParent().requestLayout();
    }
  }

  /** The same, when the height of the text is no concern. */
  void invalidateHere() {
    dirty = true;
    requestLayout();
  }

  /** Makes the caret visible at the next layout. */
  void followCaret() {
    followCaret = true;
    invalidate();
  }

  // Rows

  /** Whether a row of the document is shown as one with the row before it. */
  private boolean joins(int row) {
    if (!page || row == 0) {
      return false;
    }
    int line = document.lineOfRow(row);
    return styler.joins(document, line)
        && document.lineOfRow(row - 1) == line - 1
        && document.foldOf(line - 1).isEmpty()
        && document.foldOf(line).isEmpty()
        && (!marks.isBetween() || marks.at(line).removed().isEmpty());
  }

  private int startOf(int row) {
    int start = row;
    while (joins(start)) {
      start--;
    }
    return start;
  }

  /** The row after one, or the number of rows. */
  private int next(int row) {
    int next = row + 1;
    while (next < document.rowCount() && joins(next)) {
      next++;
    }
    return next;
  }

  /** The row that shows a line, or the header that hides it. */
  private int rowOf(int line) {
    return startOf(document.rowOfLine(line));
  }

  /** The first line of the row that shows a line. */
  int firstLineWith(int line) {
    return document.lineOfRow(rowOf(line));
  }

  /** The last line of the row that shows a line. */
  int lastLineWith(int line) {
    return document.lineOfRow(next(rowOf(line)) - 1);
  }

  // Scrolling

  /** Brings a place in view, at the top if it is not there already. */
  void show(TextPoint point) {
    refresh();
    if (document.reveal(point.line()) || !isInSight(point.line())) {
      int row = rowOf(point.line());
      RowView view = viewOf(row);
      setTop(row, view.above() + view.topOf(new TextPoint(point.line(), 0)));
    }
    invalidate();
  }

  /**
   * Whether something of a line may be in view: of a paragraph of a page only some lines may be.
   */
  private boolean isInSight(int line) {
    RowView view = shownAt(line);
    if (view == null || line == view.line() && view.above() == 0) {
      return view != null;
    }
    double y = view.getLayoutY() + view.topOf(new TextPoint(line, 0));
    return y >= 0 && y < textHeight();
  }

  void scrollToTop() {
    top = TextPoint.START;
    topOffset = -before();
    scrollX = 0;
    invalidate();
  }

  void scrollBy(double pixels) {
    refresh();
    topOffset += pixels;
    invalidateHere();
  }

  /** Has the line of the caret at a height of the screen, as soon as it can be laid out. */
  void showCaretAt(double y) {
    caretWanted = y;
    invalidate();
  }

  /** Where the line of the caret is on the screen, seen or not. */
  double caretY() {
    refresh();
    TextPoint caret = model.selection().caret();
    int row = rowOf(caret.line());
    double y = -topOffset;
    int from = rowOf(top.line());
    y += heightOf(from, row) - heightOf(row, from);
    return y + caretInUnit(viewOf(row)).getMinY();
  }

  void scrollToX(double x) {
    if (!settingBars && !isWrapping()) {
      scrollX = Math.max(0, x);
      invalidate();
    }
  }

  void scrollByX(double pixels) {
    scrollToX(Math.min(scrollX + pixels, Math.max(0, widest - textWidth())));
  }

  /**
   * Goes to a part of the document, in proportion of its lines: what is at half of them comes at
   * half of the height, the first line at the top and the last one at the bottom.
   */
  private void scrollToFraction(double fraction) {
    if (settingBars) {
      return;
    }
    if (page) {
      double y = fraction * pageHeight() - before();
      int row = 0;
      int next = next(row);
      while (next < document.rowCount() && y >= heightOfRow(row, next)) {
        y -= heightOfRow(row, next);
        row = next;
        next = next(row);
      }
      setTop(row, y);
      invalidateHere();
      return;
    }
    double line = fraction * document.rowCount();
    int row = Math.clamp((long) line, 0, document.rowCount() - 1);
    setTop(row, (line - row) * viewOf(row).unitHeight() - fraction * textHeight());
    if (fraction == 0) {
      topOffset = -before();
    }
    invalidate();
  }

  /** The inverse of {@link #scrollToFraction}: the height where both proportions are the same. */
  private double fraction() {
    double linesPerPixel = document.rowCount() / textHeight();
    int row = document.rowOfLine(shown.getFirst().line());
    double y = -topOffset;
    for (RowView view : shown) {
      double height = view.unitHeight();
      double found = (row - y / height) / (linesPerPixel - 1 / height);
      if (found <= y + height) {
        return Math.clamp(found / textHeight(), 0, 1);
      }
      y += height;
      row++;
    }
    return 1;
  }

  private void setTop(int row, double offset) {
    top = new TextPoint(document.lineOfRow(row), 0);
    topOffset = offset;
  }

  /** The height that the lines have, without the scroll bar. */
  double textHeight() {
    return isWrapping() ? getHeight() : Math.max(0, getHeight() - horizontal.prefHeight(-1));
  }

  private double textWidth() {
    if (page) {
      double wide = getWidth() - (ages == null ? 0 : ageRoom());
      return Math.max(MIN_WRAP_WIDTH, PageMeasures.column(em(), pageColumns, wide));
    }
    double room = Math.max(MIN_WRAP_WIDTH, room() - gutterWidth());
    return isColumn() ? Math.min(room, columnWidth()) : room;
  }

  /** What the numbers, the ages and the text have together. */
  private double room() {
    return getWidth() - vertical.prefWidth(-1) - 2 * PADDING;
  }

  private boolean isColumn() {
    return !page && wrapping && columns > 0;
  }

  private double columnWidth() {
    return Math.ceil(columns * characterWidth());
  }

  /** Where the text begins. The column stays in the middle as long as the numbers fit beside it. */
  private double textLeft() {
    double middle = isColumn() ? Math.floor((room() - columnWidth()) / 2) : 0;
    return PADDING + Math.max(gutterWidth(), middle);
  }

  private double characterWidth() {
    return unit.getLayoutBounds().getWidth() / UNIT.length();
  }

  private boolean measuresCharacters() {
    return !page && (columns > 0 || numbers != LineNumbers.OFF);
  }

  /** What is beside the text: the ages and the numbers. */
  private double gutterWidth() {
    double numbersWidth = numbersWidth();
    return ages == null
        ? numbersWidth
        : ageRoom() + (numbersWidth > 0 ? numbersWidth : Beside.WIDTH + 2);
  }

  private double numbersWidth() {
    if (numbers() == LineNumbers.OFF) {
      return 0;
    }
    int digits = Integer.toString(firstNumber + document.lineCount()).length();
    return Math.ceil(Math.max(LEAST_DIGITS, digits) * characterWidth()) + GUTTER_GAP;
  }

  private double pictureWidth() {
    // The margins of a page are those of its lines.
    return page ? Math.max(MIN_WRAP_WIDTH, textWidth() - 8 * em()) : textWidth();
  }

  /** The height of a line of the screen where the caret is. */
  double lineHeight() {
    return viewOf(rowOf(model.selection().caret().line())).heightOfVisualLine();
  }

  // Layout

  @Override
  protected void layoutChildren() {
    rows.resize(getWidth(), getHeight());
    dirty = true;
    refresh();
    if (!shown.isEmpty()) {
      placeBars();
    }
  }

  // The height of a page

  /** The height that a page needs for all its text. */
  double heightFor(double width) {
    if (width > 0 && width != getWidth()) {
      resize(width, getHeight());
    }
    return Math.ceil(pageHeight());
  }

  private double pageHeight() {
    applyCss();
    double height = before();
    double measured = 0;
    Set<RowView> made = new HashSet<>();
    int next;
    for (int row = 0; row < document.rowCount(); row = next) {
      next = next(row);
      if (measured < MEASURED && knownHeight(row, next) < 0) {
        made.add(viewOf(row));
      }
      double high = heightOfRow(row, next);
      measured += high;
      height += high;
    }
    made.removeAll(shown);
    giveBack(made);
    return height + PAGE_END;
  }

  /** The height of the rows from one to another, which is not among them. */
  private double heightOf(int from, int to) {
    double height = 0;
    int next;
    for (int row = from; row < to; row = next) {
      next = next(row);
      height += heightOfRow(row, next);
    }
    return height;
  }

  /**
   * The height that a row had with the text that it has now, or -1.
   *
   * @param next the row after it
   */
  private double knownHeight(int row, int next) {
    if (heightsFor != textWidth()) {
      return -1;
    }
    int first = document.lineOfRow(row);
    Known known = heights.get(document.lineAt(first));
    return known != null && known.text().isTextOf(document, first, next - row)
        ? known.height()
        : -1;
  }

  /** The height of a row of a page as it was laid out, or else as its text lets expect it. */
  private double heightOfRow(int row, int next) {
    double height = heightOfText(row, next);
    if (marks.isBetween()) {
      height += guessedBetween(document.lineOfRow(row));
      if (next == document.rowCount()) {
        height += guessedBetween(document.lineCount());
      }
    }
    return height;
  }

  /** The same without what stands above the row and below the last one. */
  private double heightOfText(int row, int next) {
    double known = knownHeight(row, next);
    if (known >= 0) {
      return known;
    }
    double em = em();
    int length = 0;
    for (int at = row; at < next; at++) {
      length += document.line(document.lineOfRow(at)).length();
    }
    double wide = length * em * 0.47;
    return wide == 0 ? 0 : 1.4 * em * Math.max(1, Math.ceil(wide / Math.max(em, textWidth())));
  }

  private void remember(RowText text, double height) {
    if (heightsFor != textWidth()) {
      forgetHeights();
      heightsFor = textWidth();
    }
    if (heights.size() > 2 * document.lineCount() + 100) {
      heights.clear();
    }
    heights.put(document.lineAt(text.firstLine()), new Known(text, height));
  }

  private void giveBack(Set<RowView> unused) {
    views
        .entrySet()
        .removeIf(entry -> {
          boolean goes = unused.contains(entry.getValue());
          if (goes) {
            entry.getValue().hide();
            free.add(entry.getValue());
          }
          return goes;
        });
  }

  /** Lays out the lines if something changed since the last time. */
  void refresh() {
    if (!dirty || getWidth() <= 0 || getHeight() <= 0) {
      return;
    }
    layouts++;
    if (measuresCharacters()) {
      unit.applyCss();
    }
    dirty = false;
    if (page) {
      applyCss();
      double now = before();
      if (topOffset <= -headHeight) {
        topOffset = -now;
      }
      headHeight = now;
    }
    placeRows();
    if (!Double.isNaN(caretWanted)) {
      double y = caretWanted;
      caretWanted = Double.NaN;
      int row = rowOf(model.selection().caret().line());
      setTop(row, caretInUnit(viewOf(row)).getMinY() - y);
      placeRows();
    }
    if (followCaret) {
      followCaret = false;
      showCaret();
    }
    placeHead();
    draw();
  }

  private void placeHead() {
    if (head == null) {
      return;
    }
    RowView first = shown.getFirst();
    double start = first.getLayoutY() - first.above();
    boolean inSight = first.line() == 0 && start > 0;
    head.setVisible(inSight);
    if (inSight) {
      head.resizeRelocate(pageSide(), start - headHeight, textWidth(), headHeight);
      head.layout();
    }
  }

  /** The node of a row, laid out for the current width, wherever it is on the screen. */
  private RowView viewOf(int row) {
    int line = document.lineOfRow(row);
    RowText text = RowText.of(document, line, next(row) - row);
    RowView view = views.get(document.lineAt(line));
    if (view == null) {
      if (free.isEmpty()) {
        view = new RowView(this::invalidate, model);
        rows.getChildren().add(view);
        createdViews++;
      } else {
        view = free.removeLast();
      }
      views.put(document.lineAt(line), view);
      // Visible, or JavaFX would not style it, but away until it is placed.
      view.relocate(0, -100_000);
      view.setVisible(true);
    }
    TextPoint end = model.selection().end();
    boolean composing = !model.composition().isEmpty() && text.has(end.line());
    view.fill(
        text,
        stylesOf(text),
        document.foldOf(line).isPresent() && !isGap(line),
        picturesOf(text),
        pictureWidth(),
        composing ? model.composition() : Composition.NONE,
        composing ? text.place(end) : 0);
    if (page) {
      view.measurePage(textWidth(), em());
      measureMarks(view, row + view.text().lastLine() - line + 1);
      remember(text, view.getHeight() + view.labelsBelow());
      return view;
    }
    if (!view.isVisible()) {
      view.setVisible(true);
    }
    view.measure(isWrapping() ? textWidth() : RowView.NO_WRAP);
    measureMarks(view, row + 1);
    return view;
  }

  private List<LineStyle> stylesOf(RowText text) {
    int first = text.firstLine();
    if (!page) {
      return List.of(styler.style(document, first));
    }
    List<LineStyle> styles = new ArrayList<>();
    boolean any = false;
    for (int line = first; line <= text.lastLine(); line++) {
      any |= model.touch(line).any();
    }
    for (int line = first; line <= text.lastLine(); line++) {
      // The marks of a paragraph are shown together: its lines are not seen as such.
      Touch touch = model.touch(line);
      styles.add(styler.style(document, line, new Touch(any, touch.anchor(), touch.caret())));
    }
    return styles;
  }

  private List<LinePicture> picturesOf(RowText text) {
    if (text.firstLine() == text.lastLine()) {
      return pictures.of(document, text.firstLine(), pictureWidth());
    }
    List<LinePicture> all = new ArrayList<>();
    for (int line = text.firstLine(); line <= text.lastLine(); line++) {
      all.addAll(pictures.of(document, line, pictureWidth()));
    }
    return all;
  }

  private void placeRows() {
    int last = document.rowCount() - 1;
    int first = normaliseTop();
    double bottom = fill(first);
    double space = textHeight() - after() - bottom;
    boolean scrolled = first > 0 || topOffset > -headHeight;
    if (space > 0 && scrolled && shown.getLast().text().has(document.lineOfRow(last))) {
      topOffset -= space;
      fill(normaliseTop());
    }
    views
        .entrySet()
        .removeIf(entry -> {
          boolean unused = !shown.contains(entry.getValue());
          if (unused) {
            entry.getValue().hide();
            free.add(entry.getValue());
          }
          return unused;
        });
    if (!betweens.isEmpty() || !labels.isEmpty()) {
      keepShownMarks();
    }
  }

  /** Gives up the nodes of the marks that are out of sight; their heights stay known. */
  private void keepShownMarks() {
    betweens
        .values()
        .removeIf(between -> !betweenShown.contains(between) && rows.getChildren().remove(between));
    Set<Integer> lines = new HashSet<>();
    shown.forEach(view -> lines.add(view.line()));
    labels
        .entrySet()
        .removeIf(entry ->
            !lines.contains(entry.getKey()) && rows.getChildren().remove(entry.getValue()));
  }

  /** Moves the reference to the line that is at the top, and returns its row. */
  private int normaliseTop() {
    int row = document.rowOfLine(top.line());
    if (document.lineOfRow(row) != top.line()) {
      topOffset = 0;
    } else if (page && (top.column() > 0 || joins(row))) {
      // An edit has made it a part of the paragraph above.
      row = startOf(row);
      topOffset += viewOf(row).above() + viewOf(row).topOf(top);
    }
    int last = startOf(document.rowCount() - 1);
    while (topOffset < 0 && row > 0) {
      row = startOf(row - 1);
      topOffset += viewOf(row).unitHeight();
    }
    while (row < last && topOffset >= viewOf(row).unitHeight()) {
      topOffset -= viewOf(row).unitHeight();
      row = next(row);
    }
    if (row == 0) {
      topOffset = Math.max(topOffset, -headHeight);
    }
    if (row == last) {
      topOffset = Math.min(topOffset, viewOf(row).unitHeight());
    }
    top = new TextPoint(document.lineOfRow(row), 0);
    return row;
  }

  /** Places the lines from a row down to the bottom and returns where the last one ends. */
  private double fill(int first) {
    shown.clear();
    betweenShown.clear();
    double y = -topOffset;
    double bottom = textHeight();
    double left = textLeft() - scrollX;
    for (int row = first;
        row < document.rowCount() && (y < bottom || shown.isEmpty());
        row = next(row)) {
      RowView view = viewOf(row);
      view.relocate(page ? pageSide() + view.pageX() : left, Math.round(y + view.above()));
      placeMarks(view);
      shown.add(view);
      y += view.unitHeight();
      if (!isWrapping()) {
        widest = Math.max(widest, view.getWidth());
      }
    }
    return y;
  }

  private void showCaret() {
    TextPoint caret = model.selection().caret();
    int row = rowOf(caret.line());
    int first = document.rowOfLine(shown.getFirst().line());
    int last = document.rowOfLine(shown.getLast().line());
    Rectangle2D bar = caretInUnit(viewOf(row));
    double height = textHeight();
    if (row < first || row > last) {
      boolean near = row >= first - shown.size() && row <= last + shown.size();
      double middle = (bar.getMinY() + bar.getMaxY() - height) / 2;
      setTop(row, !near ? middle : row < first ? bar.getMinY() : bar.getMaxY() - height);
    } else {
      double y = -topOffset;
      for (RowView view : shown) {
        if (view.text().has(caret.line())) {
          break;
        }
        y += view.unitHeight();
      }
      if (y + bar.getMinY() < 0) {
        topOffset += y + bar.getMinY();
      } else if (y + bar.getMaxY() > height) {
        topOffset += Math.min(y + bar.getMinY(), y + bar.getMaxY() - height);
      }
    }
    if (!isWrapping()) {
      double margin = Math.min(40, textWidth() / 4);
      if (bar.getMinX() < scrollX) {
        scrollX = Math.max(0, bar.getMinX() - margin);
      } else if (bar.getMinX() > scrollX + textWidth()) {
        scrollX = bar.getMinX() - textWidth() + margin;
      }
    }
    placeRows();
  }

  private void placeBars() {
    double width = getWidth();
    double height = getHeight();
    double barWidth = vertical.prefWidth(-1);
    double barHeight = horizontal.prefHeight(-1);
    vertical.resizeRelocate(width - barWidth, 0, barWidth, textHeight());
    horizontal.resizeRelocate(0, height - barHeight, width - barWidth, barHeight);

    settingBars = true;
    try {
      if (page) {
        placeBarOfPage();
        return;
      }
      double count = document.rowCount();
      double visible = visibleRows();
      vertical.setVisible(count - visible > 0.01);
      if (!vertical.isPressed()) {
        vertical.setMax(1);
        vertical.setVisibleAmount(visible / count);
        vertical.setValue(vertical.isVisible() ? fraction() : 0);
        vertical.setUnitIncrement(1 / count);
        vertical.setBlockIncrement(visible / count);
      }
      double over = Math.max(widest - textWidth(), scrollX);
      horizontal.setVisible(!isWrapping() && over > 0);
      if (!horizontal.isPressed()) {
        horizontal.setMax(Math.max(over, 1));
        horizontal.setVisibleAmount(horizontal.getMax() * textWidth() / Math.max(widest, 1));
        horizontal.setBlockIncrement(textWidth());
        horizontal.setUnitIncrement(20);
        horizontal.setValue(scrollX);
      }
    } finally {
      settingBars = false;
    }
  }

  private void placeBarOfPage() {
    horizontal.setVisible(false);
    double total = pageHeight();
    double above = headHeight + topOffset + heightOf(0, document.rowOfLine(top.line()));
    double most = Math.max(0, total - getHeight());
    vertical.setVisible(most > 0.5);
    if (!vertical.isPressed()) {
      vertical.setMax(most / total);
      vertical.setVisibleAmount(vertical.getMax() * getHeight() / total);
      vertical.setValue(Math.min(most, above) / total);
      vertical.setUnitIncrement(3 * em() / total);
      vertical.setBlockIncrement(getHeight() / total);
    }
  }

  /** The number of visible lines, those at the edges in part. */
  private double visibleRows() {
    double height = textHeight();
    double visible = 0;
    double y = -topOffset;
    for (RowView view : shown) {
      double end = y + view.unitHeight();
      visible += (Math.min(end, height) - Math.max(y, 0)) / view.unitHeight();
      y = end;
    }
    return visible;
  }

  // Drawing

  private Rectangle2D caretIn(RowView view) {
    return view.caret(
            view.text().place(model.selection().caret()), model.caretUpstream(), composing())
        .getFirst();
  }

  /** The same from the top of what stands before the row. */
  private Rectangle2D caretInUnit(RowView view) {
    Rectangle2D bar = caretIn(view);
    return new Rectangle2D(
        bar.getMinX(), bar.getMinY() + view.above(), bar.getWidth(), bar.getHeight());
  }

  private boolean composing() {
    return !model.composition().isEmpty();
  }

  private RowView shownAt(int line) {
    for (RowView view : shown) {
      if (view.text().has(line)) {
        return view;
      }
    }
    return null;
  }

  private void draw() {
    Selection selection = model.selection();
    TextPoint caret = composing() ? selection.end() : selection.caret();
    List<PathElement> outline = new ArrayList<>();
    RowView view = shownAt(caret.line());
    if (view != null) {
      int place = view.text().place(caret);
      boolean character = caret.column() < document.line(caret.line()).length();
      if (model.blockCaret() && !composing() && character) {
        int end = Boundaries.nextCluster(document.line(caret.line()), caret.column());
        translate(view, view.range(place, place + end - caret.column()), outline);
      } else {
        for (Rectangle2D bar : view.caret(place, model.caretUpstream(), composing())) {
          double width = model.blockCaret() ? bar.getHeight() / 2 : 0;
          rectangle(view, sharp(view, bar), bar.getMinY(), width, bar.getHeight(), outline);
        }
      }
    }
    caretShape.pseudoClassStateChanged(BLOCK, model.blockCaret() && !composing());
    caretShape.getElements().setAll(outline);

    outline.clear();
    if (!selection.isEmpty()) {
      TextPoint start = selection.start();
      TextPoint end = selection.end();
      for (RowView row : shown) {
        RowText text = row.text();
        if (text.lastLine() >= start.line() && text.firstLine() <= end.line() && !row.isAway()) {
          int from = text.has(start.line()) ? text.place(start) : 0;
          int to = text.has(end.line()) ? text.place(end) : text.length();
          translate(row, row.range(from, to), outline);
          if (text.lastLine() < end.line()) {
            // The line break, which has no width of its own.
            Rectangle2D bar = row.caret(text.length(), false, false).getFirst();
            double width = bar.getHeight() / 3;
            rectangle(row, bar.getMinX(), bar.getMinY(), width, bar.getHeight(), outline);
          }
        }
      }
    }
    selectionShape.getElements().setAll(outline);
    drawCurrentLine(view, selection);
    drawMarks();
    drawAges();
    drawNumbers(caret.line());
  }

  /** What is selected says enough by itself, and a caret that is not there has no line. */
  private void drawCurrentLine(RowView view, Selection selection) {
    boolean drawn =
        currentLineHighlighted && view != null && selection.isEmpty() && model.focused();
    currentLine.setVisible(drawn);
    if (drawn) {
      currentLine.setY(view.getLayoutY());
      currentLine.setWidth(getWidth());
      currentLine.setHeight(view.heightOfText());
    }
  }

  private void drawNumbers(int caretLine) {
    boolean on = numbers() != LineNumbers.OFF;
    // Text that is scrolled sideways goes behind the numbers.
    double edge = textLeft() - GUTTER_GAP / 4;
    for (Node node : List.of(rows, selectionShape, caretShape, addedShape, addedLine)) {
      if ((on || ages != null) && !isWrapping()) {
        Rectangle clip = node.getClip() instanceof Rectangle old ? old : new Rectangle();
        clip.setX(edge);
        clip.setWidth(getWidth());
        clip.setHeight(getHeight());
        node.setClip(clip);
      } else {
        node.setClip(null);
      }
    }
    List<Node> nodes = gutter.getChildren();
    int count = on ? shown.size() : 0;
    while (nodes.size() < count) {
      Text number = new Text();
      number.setTextOrigin(VPos.TOP);
      number.getStyleClass().add("line-number");
      nodes.add(number);
    }
    for (int i = 0; i < nodes.size(); i++) {
      Text node = (Text) nodes.get(i);
      node.setVisible(i < count);
      if (i < count) {
        int line = shown.get(i).line();
        boolean current = line == caretLine;
        int number =
            numbers == LineNumbers.RELATIVE && !current
                ? Math.abs(line - caretLine)
                : firstNumber + line + 1;
        node.setText(Integer.toString(number));
        node.pseudoClassStateChanged(CURRENT, current);
      }
    }
    gutter.applyCss();
    double right = textLeft() - GUTTER_GAP;
    for (int i = 0; i < count; i++) {
      Text node = (Text) nodes.get(i);
      node.setX(Math.round(right - node.getLayoutBounds().getWidth()));
      node.setY(shown.get(i).getLayoutY());
    }
  }

  /** A line of one pixel that lies between two of them is a pale one of two. */
  private static double sharp(RowView view, Rectangle2D bar) {
    return Math.floor(view.getLayoutX() + bar.getMinX()) + 0.5 - view.getLayoutX();
  }

  private static void rectangle(
      RowView view, double x, double y, double width, double height, List<PathElement> outline) {
    double left = view.getLayoutX() + x;
    double top = view.getLayoutY() + y;
    outline.add(new MoveTo(left, top));
    outline.add(new HLineTo(left + width));
    outline.add(new VLineTo(top + height));
    outline.add(new HLineTo(left));
    outline.add(new ClosePath());
  }

  private static void translate(RowView view, List<PathElement> from, List<PathElement> to) {
    double x = view.getLayoutX();
    double y = view.getLayoutY();
    for (PathElement element : from) {
      to.add(
          switch (element) {
            case MoveTo move -> new MoveTo(move.getX() + x, move.getY() + y);
            case LineTo line -> new LineTo(line.getX() + x, line.getY() + y);
            default -> element;
          });
    }
  }

  // Places

  /** The place under a point; above the first line and below the last one, the nearest. */
  Place placeAt(double x, double y) {
    refresh();
    RowView row = rowAt(y);
    RowView.Hit hit = row.hit(x - row.getLayoutX(), y - row.getLayoutY());
    return new Place(row.text().point(hit.place()), hit.upstream());
  }

  private RowView rowAt(double y) {
    RowView row = shown.getFirst();
    for (RowView candidate : shown) {
      if (candidate.getLayoutY() <= y) {
        row = candidate;
      }
    }
    return row;
  }

  boolean isOnScrollBar(double x, double y) {
    return Stream.of(vertical, horizontal)
        .anyMatch(bar -> bar.isVisible() && bar.getBoundsInParent().contains(x, y));
  }

  /** The header whose fold sign is under a point, or -1. */
  int foldMarkAt(double x, double y) {
    refresh();
    RowView row = rowAt(y);
    return row.isOnFoldMark(x - row.getLayoutX(), y - row.getLayoutY()) ? row.line() : -1;
  }

  /** The line whose box or triangle is under a point, or -1. */
  int signAt(double x, double y) {
    refresh();
    for (RowView row : shown) {
      if (row.isOnSign(x - row.getLayoutX(), y - row.getLayoutY())) {
        return row.line();
      }
    }
    return -1;
  }

  /** The line of a title whose state is under a point, or -1. */
  int taskAt(double x, double y) {
    refresh();
    for (RowView row : shown) {
      if (row.isOnTask(x - row.getLayoutX(), y - row.getLayoutY())) {
        return row.line();
      }
    }
    return -1;
  }

  /** The horizontal place of the caret in its line, for {@link #vertically}. */
  double caretX() {
    refresh();
    RowView view = viewOf(rowOf(model.selection().caret().line()));
    return caretIn(view).getMinX() + leftOf(view);
  }

  /** Where the text of a line is counted from: those of a page do not start at one place. */
  private double leftOf(RowView view) {
    return page ? pageSide() + view.pageX() : 0;
  }

  /** The place of the caret on the screen, or an empty rectangle if it is not visible. */
  Rectangle2D caretBounds() {
    refresh();
    TextPoint caret = composing() ? model.selection().end() : model.selection().caret();
    RowView view = shownAt(caret.line());
    return view == null ? Rectangle2D.EMPTY : translate(view, caretIn(view));
  }

  /** The bar before a character of what is being composed; that of the caret if nothing is. */
  Rectangle2D composedBounds(int offset) {
    refresh();
    RowView view = shownAt(model.selection().end().line());
    return !composing() || view == null
        ? caretBounds()
        : translate(view, view.composedCharacter(offset));
  }

  private static Rectangle2D translate(RowView view, Rectangle2D bar) {
    return new Rectangle2D(
        bar.getMinX() + view.getLayoutX(),
        bar.getMinY() + view.getLayoutY(),
        bar.getWidth(),
        bar.getHeight());
  }

  /** The boxes of the visible characters of a range. */
  List<Rectangle2D> boundsOf(TextPoint start, TextPoint end) {
    refresh();
    List<Rectangle2D> boxes = new ArrayList<>();
    for (RowView view : shown) {
      RowText text = view.text();
      int first = Math.max(text.firstLine(), start.line());
      int last = Math.min(text.lastLine(), end.line());
      for (int line = first; line <= last; line++) {
        int from = line == start.line() ? start.column() : 0;
        int to = line == end.line() ? end.column() : text.content(line).length();
        boxOf(view, text.start(line) + from, text.start(line) + to)
            .ifPresent(box -> boxes.add(translate(view, box)));
      }
    }
    return boxes;
  }

  private static Optional<Rectangle2D> boxOf(RowView view, int from, int to) {
    if (from == to) {
      return Optional.of(view.caret(from, false, false).getFirst());
    }
    double minX = Double.MAX_VALUE;
    double minY = Double.MAX_VALUE;
    double maxX = -Double.MAX_VALUE;
    double maxY = -Double.MAX_VALUE;
    for (PathElement element : view.range(from, to)) {
      Point2D point =
          switch (element) {
            case MoveTo move -> new Point2D(move.getX(), move.getY());
            case LineTo line -> new Point2D(line.getX(), line.getY());
            default -> null;
          };
      if (point != null) {
        minX = Math.min(minX, point.getX());
        minY = Math.min(minY, point.getY());
        maxX = Math.max(maxX, point.getX());
        maxY = Math.max(maxY, point.getY());
      }
    }
    return minX <= maxX
        ? Optional.of(new Rectangle2D(minX, minY, maxX - minX, maxY - minY))
        : Optional.empty();
  }

  /** The start or the end of the line of the screen that a place is on. */
  Place edgeOfVisualLine(TextPoint point, boolean upstream, boolean end) {
    RowView view = viewOf(rowOf(point.line()));
    RowText text = view.text();
    int place = text.place(point);
    int visual = view.visualLineOf(place, upstream);
    if (!end) {
      int prefix = view.prefix(text.firstLine());
      // Before the text of an item, not before its mark.
      return new Place(
          text.point(visual == 0 && place > prefix ? prefix : view.startOfVisualLine(visual)),
          false);
    }
    int last = view.endOfVisualLine(visual);
    boolean wrapped = visual < view.visualLineCount() - 1 && !view.isBeforeBreak(last);
    return new Place(text.point(last), wrapped);
  }

  /** The place some lines of the screen up or down; an end of the document past its ends. */
  Place vertically(TextPoint point, boolean upstream, double x, int lines) {
    int row = rowOf(point.line());
    RowView view = viewOf(row);
    int visual = view.visualLineOf(view.text().place(point), upstream) + lines;
    while (visual < 0) {
      if (row == 0) {
        return new Place(TextPoint.START, false);
      }
      row = startOf(row - 1);
      view = viewOf(row);
      visual += view.visualLineCount();
    }
    while (visual >= view.visualLineCount()) {
      int next = next(row);
      if (next == document.rowCount()) {
        return new Place(document.endOf(view.text().lastLine()), false);
      }
      visual -= view.visualLineCount();
      row = next;
      view = viewOf(row);
    }
    RowView.Hit hit = view.hit(x - leftOf(view), view.middleOfVisualLine(visual));
    return new Place(view.text().point(hit.place()), hit.upstream());
  }

  /**
   * What a screen reader finds here: the signs of the folds and the pictures, but not the lines,
   * whose text the editor gives as a whole.
   */
  ObservableList<Node> accessibleChildren() {
    ObservableList<Node> children = FXCollections.observableArrayList(vertical, horizontal);
    if (head != null) {
      children.addFirst(head);
    }
    for (RowView view : shown) {
      if (view.foldMark() != null) {
        children.add(view.foldMark());
      }
      if (view.sign() != null) {
        children.add(view.sign());
      }
      if (view.task() != null) {
        children.add(view.task());
      }
      children.addAll(view.pictureNodes());
      Labels own = labels.get(view.line());
      if (own != null) {
        children.addAll(own.nodes());
      }
    }
    betweenShown().forEach(between -> children.addAll(between.parts()));
    children.addAll(margin.getChildren());
    children.addAll(ageLane.getChildren());
    return children;
  }
}
