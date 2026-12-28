package orgami.app.spike.editor;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodRequests;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import orgami.app.spike.editor.text.OrgDocument;
import orgami.app.spike.editor.text.OrgDocument.Edit;
import orgami.app.spike.editor.text.TextPoint;

/**
 * In-house editor: the rows of an {@link OrgDocument} laid out from the first visible one, one text
 * flow each, reused from one layout to the next. A prototype to judge the cost: no accessibility,
 * no drag and drop, no context menu, no blinking caret, no auto-scroll, no right-to-left text.
 */
final class FlowEditor extends Region implements OrgEditor {
  private static final double PADDING = 8;

  private final OrgDocument document = new OrgDocument();
  private final Pane content = new Pane();
  private final Path selectionShape = shape("selection-shape");
  private final Path caretShape = shape("caret-shape");
  private final ScrollBar scrollBar = new ScrollBar();
  private final List<RowView> pool = new ArrayList<>();

  /**
   * Views in use, from the row {@code top}; the first one starts {@code topOffset} pixels above.
   */
  private final List<RowView> shown = new ArrayList<>();

  private int top;
  private double topOffset;
  private TextPoint anchor = TextPoint.START;
  private TextPoint caret = TextPoint.START;
  private double wantedX = Double.NaN;
  private boolean blockCaret;
  private boolean followCaret;

  /** Text of the input method at the caret, displayed but not in the document. */
  private String composed = "";

  FlowEditor() {
    getStyleClass().addAll("org-editor", "flow-editor");
    setFocusTraversable(true);
    setAccessibleRole(AccessibleRole.TEXT_AREA);
    setCursor(Cursor.TEXT);
    Rectangle clip = new Rectangle();
    clip.widthProperty().bind(widthProperty());
    clip.heightProperty().bind(heightProperty());
    setClip(clip);
    content.setManaged(false);
    content.getChildren().addAll(selectionShape, caretShape);
    caretShape.setViewOrder(-1);
    selectionShape.setViewOrder(1);
    caretShape.visibleProperty().bind(focusedProperty());
    scrollBar.setOrientation(Orientation.VERTICAL);
    scrollBar.setCursor(Cursor.DEFAULT);
    scrollBar.valueProperty().subscribe(this::scrollToValue);
    getChildren().addAll(content, scrollBar);

    addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    addEventHandler(KeyEvent.KEY_TYPED, this::keyTyped);
    addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    addEventHandler(MouseEvent.MOUSE_PRESSED, this::mousePressed);
    addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> choose(anchor, placeAt(event)));
    setOnInputMethodTextChanged(this::inputMethodChanged);
    setInputMethodRequests(new Requests());
  }

  private static Path shape(String styleClass) {
    Path path = new Path();
    path.setManaged(false);
    path.setMouseTransparent(true);
    path.getStyleClass().add(styleClass);
    return path;
  }

  // OrgEditor

  @Override
  public Region view() {
    return this;
  }

  @Override
  public Node keyTarget() {
    return this;
  }

  @Override
  public void load(String text) {
    document.load(text);
    top = 0;
    topOffset = 0;
    choose(TextPoint.START, TextPoint.START);
  }

  @Override
  public String text() {
    return document.text();
  }

  @Override
  public int lineCount() {
    return document.lineCount();
  }

  @Override
  public String line(int index) {
    return document.line(index);
  }

  @Override
  public TextPoint anchor() {
    return anchor;
  }

  @Override
  public TextPoint caret() {
    return caret;
  }

  @Override
  public void select(TextPoint newAnchor, TextPoint newCaret) {
    document.seal();
    choose(newAnchor, newCaret);
  }

  @Override
  public void replace(TextPoint start, TextPoint end, String text) {
    document.seal();
    edit(start, end, text);
    document.seal();
  }

  @Override
  public void undo() {
    replay(document.nextUndo(), true);
  }

  @Override
  public void redo() {
    replay(document.nextRedo(), false);
  }

  private void replay(Edit edit, boolean undo) {
    if (edit != null) {
      TextPoint end = edit.start().after(edit.removed());
      document.replay(undo, () -> edit(edit.start(), end, edit.inserted()));
    }
  }

  @Override
  public void fold(int header, int last) {
    TextPoint header0 = new TextPoint(header, document.line(header).length());
    document.fold(header, last);
    anchor = document.isHidden(anchor.line()) ? header0 : anchor;
    caret = document.isHidden(caret.line()) ? header0 : caret;
    requestLayout();
  }

  @Override
  public void unfold(int header) {
    document.unfold(header);
    requestLayout();
  }

  @Override
  public boolean isHidden(int line) {
    return document.isHidden(line);
  }

  @Override
  public void setBlockCaret(boolean block) {
    blockCaret = block;
    requestLayout();
  }

  // Editing

  private void edit(TextPoint start, TextPoint end, String text) {
    reveal(start.line());
    reveal(end.line());
    TextPoint after = document.replace(start, end, text);
    choose(after, after);
  }

  /** Replaces the selection; an insertion joins the previous one in the undo history. */
  private void type(String text) {
    if (!anchor.equals(caret) || text.equals("\n")) {
      document.seal();
    }
    edit(min(), max(), text);
  }

  private void delete(TextPoint other) {
    document.seal();
    if (anchor.equals(caret)) {
      boolean before = other.compareTo(caret) < 0;
      edit(before ? other : caret, before ? caret : other, "");
    } else {
      edit(min(), max(), "");
    }
  }

  private void choose(TextPoint newAnchor, TextPoint newCaret) {
    anchor = document.clamp(newAnchor);
    caret = document.clamp(newCaret);
    reveal(anchor.line());
    reveal(caret.line());
    wantedX = Double.NaN;
    followCaret = true;
    requestLayout();
  }

  private void reveal(int line) {
    document.headerHiding(line).ifPresent(this::unfold);
  }

  private TextPoint min() {
    return anchor.compareTo(caret) < 0 ? anchor : caret;
  }

  private TextPoint max() {
    return anchor.compareTo(caret) < 0 ? caret : anchor;
  }

  // Keys

  private void keyTyped(KeyEvent event) {
    String text = event.getCharacter();
    boolean command = event.isMetaDown() || (event.isControlDown() && !event.isAltDown());
    if (!command && !text.isEmpty() && text.charAt(0) >= ' ' && text.charAt(0) != 0x7f) {
      type(text);
      event.consume();
    }
  }

  private void keyPressed(KeyEvent event) {
    boolean shortcut = event.isShortcutDown();
    boolean word = event.isAltDown();
    TextPoint target = null;
    boolean handled = true;
    switch (event.getCode()) {
      case LEFT -> target = shortcut ? atColumn(0) : word ? wordFrom(false) : step(false);
      case RIGHT ->
          target = shortcut ? atColumn(Integer.MAX_VALUE) : word ? wordFrom(true) : step(true);
      case HOME -> target = atColumn(0);
      case END -> target = atColumn(Integer.MAX_VALUE);
      case UP, DOWN, PAGE_UP, PAGE_DOWN -> moveVertically(event);
      case BACK_SPACE -> delete(word ? wordFrom(false) : step(false));
      case DELETE -> delete(word ? wordFrom(true) : step(true));
      case ENTER -> type("\n");
      case TAB -> type("\t");
      case A -> handled = shortcut && run(() -> selectAll());
      case C -> handled = shortcut && run(this::copy);
      case X ->
          handled =
              shortcut
                  && run(() -> {
                    copy();
                    delete(caret);
                  });
      case V -> handled = shortcut && run(this::paste);
      case Z -> handled = shortcut && run(event.isShiftDown() ? this::redo : this::undo);
      default -> handled = false;
    }
    if (target != null) {
      document.seal();
      choose(event.isShiftDown() ? anchor : target, target);
    }
    if (handled) {
      event.consume();
    }
  }

  private static boolean run(Runnable action) {
    action.run();
    return true;
  }

  private void selectAll() {
    int last = document.lineCount() - 1;
    choose(TextPoint.START, new TextPoint(last, document.line(last).length()));
  }

  private void copy() {
    if (!anchor.equals(caret)) {
      ClipboardContent clip = new ClipboardContent();
      clip.putString(document.text(min(), max()));
      Clipboard.getSystemClipboard().setContent(clip);
    }
  }

  private void paste() {
    String text = Clipboard.getSystemClipboard().getString();
    if (text != null) {
      document.seal();
      type(text.replace("\r\n", "\n").replace('\r', '\n'));
      document.seal();
    }
  }

  private TextPoint atColumn(int column) {
    return document.clamp(new TextPoint(caret.line(), column));
  }

  private TextPoint step(boolean forward) {
    return move(forward, BreakIterator.getCharacterInstance(Locale.ROOT));
  }

  private TextPoint wordFrom(boolean forward) {
    return move(forward, BreakIterator.getWordInstance(Locale.ROOT));
  }

  private TextPoint move(boolean forward, BreakIterator breaks) {
    String line = document.line(caret.line());
    if (caret.column() == (forward ? line.length() : 0)) {
      int row = document.rowOfLine(caret.line()) + (forward ? 1 : -1);
      if (row < 0 || row >= document.rowCount()) {
        return caret;
      }
      int target = document.lineOfRow(row);
      return new TextPoint(target, forward ? 0 : document.line(target).length());
    }
    breaks.setText(line);
    int column = caret.column();
    do {
      column = forward ? breaks.following(column) : breaks.preceding(column);
    } while (column > 0 && column < line.length() && Character.isWhitespace(line.charAt(column)));
    return new TextPoint(caret.line(), column);
  }

  private void moveVertically(KeyEvent event) {
    document.seal();
    showCaret();
    Rectangle2D bar = caretBounds();
    double x = Double.isNaN(wantedX) ? bar.getMinX() : wantedX;
    boolean down =
        switch (event.getCode()) {
          case DOWN, PAGE_DOWN -> true;
          default -> false;
        };
    boolean page =
        switch (event.getCode()) {
          case PAGE_UP, PAGE_DOWN -> true;
          default -> false;
        };
    double distance = page ? getHeight() - bar.getHeight() : bar.getHeight();
    double y = bar.getMinY() + bar.getHeight() / 2 + (down ? distance : -distance);
    if (page) {
      scrollBy(down ? distance : -distance);
      y -= down ? distance : -distance;
    } else if (y < 0 || y > getHeight()) {
      double by = y < 0 ? y - bar.getHeight() : y - getHeight() + bar.getHeight();
      scrollBy(by);
      y -= by;
    }
    layoutRows();
    TextPoint target = placeAt(new Point2D(x, y));
    choose(event.isShiftDown() ? anchor : target, target);
    wantedX = x;
  }

  // Mouse

  private void mousePressed(MouseEvent event) {
    requestFocus();
    document.seal();
    TextPoint place = placeAt(event);
    choose(event.isShiftDown() ? anchor : place, place);
    event.consume();
  }

  private TextPoint placeAt(MouseEvent event) {
    return placeAt(new Point2D(event.getX(), event.getY()));
  }

  private TextPoint placeAt(Point2D point) {
    RowView row = shown.getFirst();
    for (RowView candidate : shown) {
      if (candidate.getLayoutY() <= point.getY()) {
        row = candidate;
      }
    }
    return document.clamp(new TextPoint(row.line(), row.columnAt(point)));
  }

  private void scrolled(ScrollEvent event) {
    scrollBy(-event.getDeltaY());
    event.consume();
  }

  // Input methods

  private void inputMethodChanged(InputMethodEvent event) {
    composed = "";
    if (!event.getCommitted().isEmpty()) {
      type(event.getCommitted());
    }
    StringBuilder text = new StringBuilder();
    for (InputMethodTextRun run : event.getComposed()) {
      text.append(run.getText());
    }
    if (!text.isEmpty() && !anchor.equals(caret)) {
      delete(caret);
    }
    composed = text.toString();
    followCaret = true;
    requestLayout();
    event.consume();
  }

  private final class Requests implements InputMethodRequests {
    @Override
    public Point2D getTextLocation(int offset) {
      Rectangle2D bar = caretBounds();
      Point2D place = localToScreen(bar.getMinX(), bar.getMaxY());
      return place == null ? Point2D.ZERO : place;
    }

    @Override
    public int getLocationOffset(int x, int y) {
      return 0;
    }

    @Override
    public void cancelLatestCommittedText() {}

    @Override
    public String getSelectedText() {
      return document.text(min(), max());
    }
  }

  // Layout

  @Override
  protected void layoutChildren() {
    double barWidth = scrollBar.prefWidth(-1);
    scrollBar.resizeRelocate(getWidth() - barWidth, 0, barWidth, getHeight());
    layoutRows();
    if (followCaret) {
      followCaret = false;
      showCaret();
    }
    drawCaretAndSelection();
    scrollBar.setMax(Math.max(0, document.rowCount() - 1));
    scrollBar.setVisibleAmount(shown.size());
    scrollBar.setValue(top);
  }

  private void layoutRows() {
    top = Math.clamp(top, 0, document.rowCount() - 1);
    double width = Math.max(50, getWidth() - scrollBar.prefWidth(-1) - 2 * PADDING);
    double y = -topOffset;
    int used = 0;
    shown.clear();
    for (int row = top; row < document.rowCount() && y < getHeight(); row++) {
      if (used == pool.size()) {
        pool.add(new RowView());
        content.getChildren().add(pool.getLast());
      }
      RowView view = pool.get(used++);
      int line = document.lineOfRow(row);
      boolean composing = !composed.isEmpty() && line == caret.line();
      boolean folded =
          (row + 1 < document.rowCount() ? document.lineOfRow(row + 1) : document.lineCount())
              > line + 1;
      view.show(
          line,
          document.line(line),
          folded,
          composing ? caret.column() : 0,
          composing ? composed : "");
      view.setVisible(true);
      double height = view.heightFor(width);
      view.resizeRelocate(PADDING, y, width, height);
      view.layout();
      shown.add(view);
      y += height;
    }
    for (RowView view : pool.subList(used, pool.size())) {
      view.setVisible(false);
    }
  }

  private void scrollBy(double pixels) {
    topOffset += pixels;
    layoutRows();
    while (topOffset < 0 && top > 0) {
      top--;
      layoutRows();
      topOffset += shown.getFirst().getHeight();
    }
    topOffset = Math.max(0, topOffset);
    while (topOffset >= shown.getFirst().getHeight() && top < document.rowCount() - 1) {
      topOffset -= shown.getFirst().getHeight();
      top++;
      layoutRows();
    }
    requestLayout();
  }

  private void scrollToValue(Number value) {
    if (value.intValue() != top) {
      top = value.intValue();
      topOffset = 0;
      requestLayout();
    }
  }

  private void showCaret() {
    int row = document.rowOfLine(caret.line());
    if (row < top || row >= top + shown.size()) {
      top = row;
      topOffset = 0;
      layoutRows();
      scrollBy(-getHeight() / 2);
      layoutRows();
    }
    Rectangle2D bar = caretBounds();
    if (bar.getMinY() < 0) {
      scrollBy(bar.getMinY());
    } else if (bar.getMaxY() > getHeight()) {
      scrollBy(Math.min(bar.getMinY(), bar.getMaxY() - getHeight()));
    }
    layoutRows();
  }

  private RowView viewOf(int line) {
    int index = document.rowOfLine(line) - top;
    return index >= 0 && index < shown.size() ? shown.get(index) : null;
  }

  /** The bar before the caret, in the coordinates of this node; empty when it is not visible. */
  private Rectangle2D caretBounds() {
    RowView view = viewOf(caret.line());
    return view == null ? Rectangle2D.EMPTY : view.caretBounds(caret.column() + composed.length());
  }

  private void drawCaretAndSelection() {
    RowView caretRow = viewOf(caret.line());
    caretShape.getElements().clear();
    if (caretRow != null) {
      caretShape
          .getElements()
          .setAll(caretRow.caretOutline(caret.column() + composed.length(), blockCaret));
    }
    selectionShape.getElements().clear();
    if (!anchor.equals(caret)) {
      TextPoint start = min();
      TextPoint end = max();
      for (RowView view : shown) {
        int line = view.line();
        if (line >= start.line() && line <= end.line()) {
          int from = line == start.line() ? start.column() : 0;
          int to = line == end.line() ? end.column() : document.line(line).length();
          selectionShape.getElements().addAll(view.rangeOutline(from, to));
        }
      }
    }
  }

  @Override
  protected double computePrefWidth(double height) {
    return 600;
  }

  @Override
  protected double computePrefHeight(double width) {
    return 400;
  }
}
