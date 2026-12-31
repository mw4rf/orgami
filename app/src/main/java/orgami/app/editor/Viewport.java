package orgami.app.editor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import javafx.scene.text.Text;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextLine;
import orgami.app.editor.text.TextPoint;
import orgami.engine.preferences.EditorPreferences.LineNumbers;

/**
 * The visible lines of a document, with the caret, the selection and the scroll bars. Only these
 * lines have nodes; a node goes with its line while the line is visible, and to another one after.
 *
 * <p>No height is known for the lines that are not visible. What is kept is the line at the top and
 * how far it is scrolled, and the scroll bar counts lines, not pixels.
 *
 * <p>It is not managed by its parent: a layout here, as for each key typed, lays out nothing else.
 * Points are in the coordinates of this node, which are those of the editor.
 */
final class Viewport extends Region {
  static final double PADDING = 8;
  private static final double MIN_WRAP_WIDTH = 40;

  /** The room between the numbers of the lines and the text. */
  private static final double GUTTER_GAP = 12;

  private static final int LEAST_DIGITS = 2;

  /** The digits that the width of a character is taken from. */
  private static final String UNIT = "0000000000";

  private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current");
  private static final PseudoClass BLOCK = PseudoClass.getPseudoClass("block");

  /** What the control knows and this draws. */
  interface Model extends FoldMark.Folds {
    Selection selection();

    boolean caretUpstream();

    boolean blockCaret();

    Composition composition();

    /** Whether the keyboard writes here. */
    boolean focused();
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
        .addAll(currentLine, selectionShape, rows, gutter, caretShape, unit, vertical, horizontal);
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

  void setPictures(LinePictures newPictures) {
    pictures = newPictures;
    invalidate();
  }

  boolean isWrapping() {
    return wrapping;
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

  LineNumbers numbers() {
    return numbers;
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

  private void follow(TextChange change) {
    if (change.start().equals(TextPoint.START) && document.end().equals(change.newEnd())) {
      widest = 0;
    }
    TextPoint moved = document.clamp(change.moved(top, true));
    if (moved.line() != top.line()
        && change.start().line() <= top.line()
        && change.oldEnd().line() >= top.line()) {
      topOffset = 0;
    }
    top = moved;
    invalidate();
  }

  /** Something displayed changed: the next pulse lays out, or whoever needs places before it. */
  void invalidate() {
    dirty = true;
    requestLayout();
  }

  /** Makes the caret visible at the next layout. */
  void followCaret() {
    followCaret = true;
    invalidate();
  }

  // Scrolling

  /** Brings a place in view, at the top if it is not there already. */
  void show(TextPoint point) {
    refresh();
    if (document.reveal(point.line()) || shownAt(point.line()) == null) {
      setTop(document.rowOfLine(point.line()), 0);
    }
    invalidate();
  }

  void scrollToTop() {
    top = TextPoint.START;
    topOffset = -PADDING;
    scrollX = 0;
    invalidate();
  }

  void scrollBy(double pixels) {
    refresh();
    topOffset += pixels;
    invalidate();
  }

  void scrollToX(double x) {
    if (!settingBars && !wrapping) {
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
    double line = fraction * document.rowCount();
    int row = Math.clamp((long) line, 0, document.rowCount() - 1);
    setTop(row, (line - row) * viewOf(row).getHeight() - fraction * textHeight());
    if (fraction == 0) {
      topOffset = -PADDING;
    }
    invalidate();
  }

  /** The inverse of {@link #scrollToFraction}: the height where both proportions are the same. */
  private double fraction() {
    double linesPerPixel = document.rowCount() / textHeight();
    int row = document.rowOfLine(shown.getFirst().line());
    double y = -topOffset;
    for (RowView view : shown) {
      double height = view.getHeight();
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
    return wrapping ? getHeight() : Math.max(0, getHeight() - horizontal.prefHeight(-1));
  }

  private double textWidth() {
    double room = Math.max(MIN_WRAP_WIDTH, room() - gutterWidth());
    return isColumn() ? Math.min(room, columnWidth()) : room;
  }

  /** What the numbers and the text have together. */
  private double room() {
    return getWidth() - vertical.prefWidth(-1) - 2 * PADDING;
  }

  private boolean isColumn() {
    return wrapping && columns > 0;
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
    return columns > 0 || numbers != LineNumbers.OFF;
  }

  private double gutterWidth() {
    if (numbers == LineNumbers.OFF) {
      return 0;
    }
    int digits = Integer.toString(firstNumber + document.lineCount()).length();
    return Math.ceil(Math.max(LEAST_DIGITS, digits) * characterWidth()) + GUTTER_GAP;
  }

  /** The height of a line of the screen where the caret is. */
  double lineHeight() {
    return viewOf(document.rowOfLine(model.selection().caret().line())).heightOfVisualLine();
  }

  // Layout

  @Override
  protected void layoutChildren() {
    dirty = true;
    refresh();
    if (!shown.isEmpty()) {
      placeBars();
    }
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
    placeRows();
    if (followCaret) {
      followCaret = false;
      showCaret();
    }
    draw();
  }

  /** The node of a row, laid out for the current width, wherever it is on the screen. */
  private RowView viewOf(int row) {
    int line = document.lineOfRow(row);
    TextLine text = document.lineAt(line);
    RowView view = views.get(text);
    if (view == null) {
      if (free.isEmpty()) {
        view = new RowView(this::invalidate, model);
        rows.getChildren().add(view);
        createdViews++;
      } else {
        view = free.removeLast();
      }
      views.put(text, view);
      // Visible, or JavaFX would not style it, but away until it is placed.
      view.relocate(0, -100_000);
      view.setVisible(true);
    }
    boolean composing = !model.composition().isEmpty() && line == model.selection().end().line();
    view.fill(
        line,
        text,
        styler.style(document, line),
        document.foldOf(line).isPresent(),
        pictures.of(document, line, textWidth()),
        textWidth(),
        composing ? model.composition() : Composition.NONE,
        composing ? model.selection().end().column() : 0);
    view.measure(wrapping ? textWidth() : RowView.NO_WRAP);
    return view;
  }

  private void placeRows() {
    int last = document.rowCount() - 1;
    int first = normaliseTop();
    double bottom = fill(first);
    double space = textHeight() - PADDING - bottom;
    boolean scrolled = first > 0 || topOffset > -PADDING;
    if (space > 0 && scrolled && shown.getLast().line() == document.lineOfRow(last)) {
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
  }

  /** Moves the reference to the line that is at the top, and returns its row. */
  private int normaliseTop() {
    int row = document.rowOfLine(top.line());
    if (document.lineOfRow(row) != top.line()) {
      topOffset = 0;
    }
    int last = document.rowCount() - 1;
    while (topOffset < 0 && row > 0) {
      row--;
      topOffset += viewOf(row).getHeight();
    }
    while (row < last && topOffset >= viewOf(row).getHeight()) {
      topOffset -= viewOf(row).getHeight();
      row++;
    }
    if (row == 0) {
      topOffset = Math.max(topOffset, -PADDING);
    }
    if (row == last) {
      topOffset = Math.min(topOffset, viewOf(row).getHeight());
    }
    top = new TextPoint(document.lineOfRow(row), 0);
    return row;
  }

  /** Places the lines from a row down to the bottom and returns where the last one ends. */
  private double fill(int first) {
    shown.clear();
    double y = -topOffset;
    double bottom = textHeight();
    double left = textLeft() - scrollX;
    for (int row = first; row < document.rowCount() && (y < bottom || shown.isEmpty()); row++) {
      RowView view = viewOf(row);
      view.relocate(left, Math.round(y));
      shown.add(view);
      y += view.getHeight();
      if (!wrapping) {
        widest = Math.max(widest, view.getWidth());
      }
    }
    return y;
  }

  private void showCaret() {
    TextPoint caret = model.selection().caret();
    int row = document.rowOfLine(caret.line());
    int first = document.rowOfLine(shown.getFirst().line());
    int last = document.rowOfLine(shown.getLast().line());
    Rectangle2D bar = caretIn(viewOf(row));
    double height = textHeight();
    if (row < first || row > last) {
      boolean near = row >= first - shown.size() && row <= last + shown.size();
      double middle = (bar.getMinY() + bar.getMaxY() - height) / 2;
      setTop(row, !near ? middle : row < first ? bar.getMinY() : bar.getMaxY() - height);
    } else {
      double y = -topOffset;
      for (RowView view : shown) {
        if (view.line() == caret.line()) {
          break;
        }
        y += view.getHeight();
      }
      if (y + bar.getMinY() < 0) {
        topOffset += y + bar.getMinY();
      } else if (y + bar.getMaxY() > height) {
        topOffset += Math.min(y + bar.getMinY(), y + bar.getMaxY() - height);
      }
    }
    if (!wrapping) {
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
      horizontal.setVisible(!wrapping && over > 0);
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

  /** The number of visible lines, those at the edges in part. */
  private double visibleRows() {
    double height = textHeight();
    double visible = 0;
    double y = -topOffset;
    for (RowView view : shown) {
      double end = y + view.getHeight();
      visible += (Math.min(end, height) - Math.max(y, 0)) / view.getHeight();
      y = end;
    }
    return visible;
  }

  // Drawing

  private Rectangle2D caretIn(RowView view) {
    return view.caret(model.selection().caret().column(), model.caretUpstream(), composing())
        .getFirst();
  }

  private boolean composing() {
    return !model.composition().isEmpty();
  }

  private RowView shownAt(int line) {
    for (RowView view : shown) {
      if (view.line() == line) {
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
      boolean character = caret.column() < document.line(caret.line()).length();
      if (model.blockCaret() && !composing() && character) {
        int end = Boundaries.nextCluster(document.line(caret.line()), caret.column());
        translate(view, view.range(caret.column(), end), outline);
      } else {
        for (Rectangle2D bar : view.caret(caret.column(), model.caretUpstream(), composing())) {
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
        int line = row.line();
        if (line >= start.line() && line <= end.line()) {
          int length = document.line(line).length();
          int from = line == start.line() ? start.column() : 0;
          int to = line == end.line() ? end.column() : length;
          translate(row, row.range(from, to), outline);
          if (line < end.line()) {
            // The line break, which has no width of its own.
            Rectangle2D bar = row.caret(length, false, false).getFirst();
            double width = bar.getHeight() / 3;
            rectangle(row, bar.getMinX(), bar.getMinY(), width, bar.getHeight(), outline);
          }
        }
      }
    }
    selectionShape.getElements().setAll(outline);
    drawCurrentLine(view, selection);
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
    boolean on = numbers != LineNumbers.OFF;
    // Text that is scrolled sideways goes behind the numbers.
    double edge = textLeft() - GUTTER_GAP / 4;
    for (Node node : List.of(rows, selectionShape, caretShape)) {
      if (on && !wrapping) {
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
    return new Place(new TextPoint(row.line(), hit.column()), hit.upstream());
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

  /** The horizontal place of the caret in its line, for {@link #vertically}. */
  double caretX() {
    refresh();
    return caretIn(viewOf(document.rowOfLine(model.selection().caret().line()))).getMinX();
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
      int line = view.line();
      if (line >= start.line() && line <= end.line()) {
        int from = line == start.line() ? start.column() : 0;
        int to = line == end.line() ? end.column() : document.line(line).length();
        if (from == to) {
          boxes.add(translate(view, view.caret(from, false, false).getFirst()));
        } else {
          double minX = Double.MAX_VALUE;
          double minY = Double.MAX_VALUE;
          double maxX = -Double.MAX_VALUE;
          double maxY = -Double.MAX_VALUE;
          for (PathElement element : view.range(from, to)) {
            Point2D point =
                switch (element) {
                  case MoveTo move -> new Point2D(move.getX(), move.getY());
                  case LineTo to2 -> new Point2D(to2.getX(), to2.getY());
                  default -> null;
                };
            if (point != null) {
              minX = Math.min(minX, point.getX());
              minY = Math.min(minY, point.getY());
              maxX = Math.max(maxX, point.getX());
              maxY = Math.max(maxY, point.getY());
            }
          }
          if (minX <= maxX) {
            boxes.add(translate(view, new Rectangle2D(minX, minY, maxX - minX, maxY - minY)));
          }
        }
      }
    }
    return boxes;
  }

  /** The start or the end of the line of the screen that a place is on. */
  Place edgeOfVisualLine(TextPoint point, boolean upstream, boolean end) {
    RowView view = viewOf(document.rowOfLine(point.line()));
    int visual = view.visualLineOf(point.column(), upstream);
    if (!end) {
      return new Place(new TextPoint(view.line(), view.startOfVisualLine(visual)), false);
    }
    boolean wrapped = visual < view.visualLineCount() - 1;
    int column = view.endOfVisualLine(visual);
    return new Place(new TextPoint(view.line(), column), wrapped);
  }

  /** The place some lines of the screen up or down; an end of the document past its ends. */
  Place vertically(TextPoint point, boolean upstream, double x, int lines) {
    int row = document.rowOfLine(point.line());
    RowView view = viewOf(row);
    int visual = view.visualLineOf(point.column(), upstream) + lines;
    while (visual < 0) {
      if (row == 0) {
        return new Place(TextPoint.START, false);
      }
      view = viewOf(--row);
      visual += view.visualLineCount();
    }
    while (visual >= view.visualLineCount()) {
      if (row == document.rowCount() - 1) {
        return new Place(document.endOf(view.line()), false);
      }
      visual -= view.visualLineCount();
      view = viewOf(++row);
    }
    RowView.Hit hit = view.hit(x, view.middleOfVisualLine(visual));
    return new Place(new TextPoint(view.line(), hit.column()), hit.upstream());
  }

  /**
   * What a screen reader finds here: the signs of the folds and the pictures, but not the lines,
   * whose text the editor gives as a whole.
   */
  ObservableList<Node> accessibleChildren() {
    ObservableList<Node> children = FXCollections.observableArrayList(vertical, horizontal);
    for (RowView view : shown) {
      if (view.foldMark() != null) {
        children.add(view.foldMark());
      }
      children.addAll(view.pictureNodes());
    }
    return children;
  }
}
