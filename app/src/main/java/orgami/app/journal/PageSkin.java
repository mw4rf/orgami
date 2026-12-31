package orgami.app.journal;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import javafx.event.EventHandler;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SkinBase;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.util.Subscription;
import orgami.app.controls.PageMeasures;
import orgami.app.journal.PagePart.Kind;
import orgami.app.journal.PageRow.Body;
import orgami.app.journal.PageRow.Heading;
import orgami.app.journal.PageRow.Title;

/**
 * Draws a {@link PageView} with nodes for the rows in sight only.
 *
 * <p>The height of a row is known once it has been laid out, and guessed from its text before. So
 * the place of the page is that of the first row in sight, and never moves when a guess turns out
 * wrong: the scroll bar does, a little.
 */
final class PageSkin extends SkinBase<PageView> {
  /** Under the last row. */
  static final double END = 24;

  /** Where the text of a row starts: the left padding of {@code .page-row}. */
  static final double TEXT_LEFT = 28;

  /** The distance from a line of a paragraph to the next one, in units of the size of the text. */
  private static final double LINE_HEIGHT = 1.55;

  /** What an arrow scrolls by when no part is near. */
  private static final double SCROLL = 48;

  /** Round the part that has the keyboard. */
  private static final double RING = 3;

  /** A height that is measured whole for the preferred one; the rest is guessed. */
  private static final double MEASURED = 1_500;

  private final PageView view;
  private final Viewport viewport = new Viewport();
  private final ScrollBar bar = new ScrollBar();

  /** Has the size of the text of the page. */
  private final Text unit = new Text(" ");

  private final Region ring = new Region();

  /** Where the text of a draft is written. */
  private final Region caret = new Region();

  private final EventHandler<KeyEvent> onKey = this::keyPressed;

  /** The rows that no fold hides, the title first. */
  private List<PageRow> rows = List.of();

  private final Map<PageRow, PageRowNode> nodes = new IdentityHashMap<>();
  private final Map<PageRow, Double> heights = new IdentityHashMap<>();
  private double measuredWidth = -1;
  private PageContent shown;

  /** The first row in sight, and how much of it is above. */
  private int anchor;

  private double offset;

  /** The part that has the keyboard: its row, and its place among those of the row. */
  private int row;

  private int part;
  private boolean byKeyboard;
  private boolean moving;
  private final Subscription subscriptions;

  PageSkin(PageView view) {
    super(view);
    this.view = view;
    ring.getStyleClass().add("page-focus-ring");
    ring.setManaged(false);
    ring.setMouseTransparent(true);
    ring.setViewOrder(-1);
    unit.getStyleClass().add("page-unit");
    unit.setManaged(false);
    unit.setMouseTransparent(true);
    unit.layoutBoundsProperty().addListener((_, _, _) -> widthChanged());
    caret.getStyleClass().add("page-caret");
    caret.setManaged(false);
    caret.setMouseTransparent(true);
    caret.setVisible(false);
    viewport.getChildren().addAll(unit, ring, caret);
    bar.setOrientation(Orientation.VERTICAL);
    bar.setFocusTraversable(false);
    getChildren().addAll(viewport, bar);
    bar.valueProperty()
        .addListener((_, _, value) -> {
          if (!moving) {
            scrollTo(value.doubleValue());
          }
        });
    viewport.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    viewport.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    viewport.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    view.addEventHandler(KeyEvent.KEY_PRESSED, onKey);
    subscriptions =
        Subscription.combine(
            view.contentProperty().subscribe(this::contentChanged),
            view.whereProperty().subscribe((_, _) -> remake()),
            view.whenProperty().subscribe((_, _) -> remake()),
            view.lineForTitleProperty().subscribe((_, _) -> remake()),
            view.boxesDisabledProperty().subscribe((_, _) -> remake()),
            view.marksTasksProperty().subscribe((_, _) -> remake()),
            view.draftProperty().subscribe((_, _) -> remake()),
            view.editOfferedProperty().subscribe((_, _) -> remake()),
            view.textWidthProperty().subscribe((_, _) -> widthChanged()),
            view.focusedProperty()
                .subscribe((_, focused) -> {
                  if (focused && !viewport.isPressed()) {
                    byKeyboard = true;
                    bringPartIntoView();
                  }
                  viewport.requestLayout();
                }));
  }

  @Override
  public void dispose() {
    subscriptions.unsubscribe();
    view.removeEventHandler(KeyEvent.KEY_PRESSED, onKey);
    super.dispose();
  }

  // --- Content ---------------------------------------------------------------------

  /** Where a part is, to find it in another state of the page. */
  private record Place(String section, int ordinal) {}

  private void contentChanged(PageContent now) {
    boolean same = now != null && shown != null && now.isOfSamePage(shown);
    Place place = same ? place() : null;
    shown = now;
    forget();
    heights.clear();
    rows = view.visibleRows();
    if (same) {
      anchor = Math.clamp(anchor, 0, rows.size() - 1);
      find(place);
    } else {
      anchor = 0;
      offset = 0;
      goToTitle();
    }
    viewport.requestLayout();
    view.requestLayout();
  }

  private void goToTitle() {
    row = 0;
    part = view.whereProperty().get().size();
  }

  private void remake() {
    boolean title = row == 0;
    forget();
    if (title) {
      goToTitle();
    }
    heights.clear();
    viewport.requestLayout();
  }

  private void widthChanged() {
    viewport.requestLayout();
    view.requestLayout();
  }

  /** The width of the rows in a page of some width. */
  private double column(double width) {
    int wanted = view.textWidthProperty().get();
    if (wanted == 0) {
      return width;
    }
    unit.applyCss();
    return PageMeasures.column(unit.getFont().getSize(), wanted, width);
  }

  double sideOf(double width) {
    return Math.floor((width - column(width)) / 2);
  }

  /** The height of the title, with what is over and under it, and of some lines of text. */
  double heightWithLines(int lines, double width) {
    if (rows.isEmpty()) {
      return 0;
    }
    unit.applyCss();
    contentHeight(column(width));
    return height(rows.getFirst()) + lines * LINE_HEIGHT * unit.getFont().getSize();
  }

  /** What is free under the last row: a draft has its caret there. */
  private double end() {
    return view.draftProperty().get() ? END + PageMeasures.line(unit.getFont().getSize()) : END;
  }

  private void forget() {
    viewport.getChildren().removeAll(nodes.values());
    nodes.clear();
  }

  void foldsChanged() {
    if (shown == null) {
      return;
    }
    PageRow first = rows.get(anchor);
    PageRow current = rows.get(row);
    rows = view.visibleRows();
    // Its triangle and what is said of it.
    for (PageRow one : List.copyOf(nodes.keySet())) {
      if (one instanceof Heading) {
        viewport.getChildren().remove(nodes.remove(one));
      }
    }
    anchor = nearest(first);
    if (rows.get(anchor) != first) {
      offset = 0;
    }
    int at = nearest(current);
    if (rows.get(at) != current) {
      part = 0;
    }
    row = at;
    viewport.requestLayout();
    view.requestLayout();
    view.notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  /** The row itself, or the heading that hides it: the last one that starts before it. */
  private int nearest(PageRow wanted) {
    int found = 0;
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i) == wanted) {
        return i;
      }
      if (i > 0 && rows.get(i).start() <= wanted.start()) {
        found = i;
      }
    }
    return found;
  }

  /** Returns the row that the top of the page is in; nothing at its start or without rows. */
  Optional<PageRow> top() {
    return anchor <= 0 || anchor >= rows.size() ? Optional.empty() : Optional.of(rows.get(anchor));
  }

  /** Scrolls to the last row. */
  void showEnd() {
    if (!rows.isEmpty()) {
      anchor = rows.size() - 1;
      offset = Double.MAX_VALUE;
      viewport.requestLayout();
    }
  }

  void showAtTop(PageRow wanted) {
    anchor = nearest(wanted);
    offset = 0;
    row = anchor;
    if (row == 0) {
      goToTitle();
    } else {
      part = 0;
    }
    viewport.requestLayout();
  }

  // --- Parts -------------------------------------------------------------------------

  /** How many parts a row has, without its node. */
  private int partCount(PageRow one) {
    int links = 0;
    Object last = null;
    for (PageRun run : one.runs()) {
      // A date is one too: it is a stop as a link is.
      Object link = run.target().orElse(null);
      if (link != null && link != last) {
        links++;
      }
      last = link;
    }
    return links
        + switch (one) {
          case Title _ -> view.whereProperty().get().size() + 1;
          case Heading heading -> PageRowNode.hasTask(view, heading) ? 2 : 1;
          case Body body -> body.box().isPresent() ? 1 : 0;
          default -> 0;
        };
  }

  private Place place() {
    int ordinal = part;
    int at = row;
    while (at > 0 && !(rows.get(at) instanceof Heading)) {
      at--;
      ordinal += partCount(rows.get(at));
    }
    return new Place(section(at), ordinal);
  }

  private String section(int at) {
    return rows.get(at) instanceof Heading heading ? heading.key() : "";
  }

  private void find(Place place) {
    int at = 0;
    while (at < rows.size() && !section(at).equals(place.section())) {
      at++;
    }
    if (at == rows.size() || at > 0 && !(rows.get(at) instanceof Heading)) {
      goToTitle();
      return;
    }
    int left = place.ordinal();
    row = at;
    part = 0;
    for (int i = at; i < rows.size() && (i == at || !(rows.get(i) instanceof Heading)); i++) {
      int count = partCount(rows.get(i));
      if (count == 0) {
        continue;
      }
      row = i;
      part = Math.min(left, count - 1);
      if (left < count) {
        return;
      }
      left -= count;
    }
  }

  private PagePart current() {
    PageRowNode node = rows.isEmpty() ? null : nodes.get(rows.get(row));
    return node == null || part >= node.parts().size() ? null : node.parts().get(part);
  }

  private boolean isInSight(int index, int which) {
    PageRowNode node = nodes.get(rows.get(index));
    if (node == null || which >= node.parts().size()) {
      return false;
    }
    Bounds bounds = bounds(node.parts().get(which).ringed());
    double height = viewport.getHeight();
    return bounds.getMinY() >= -1 && bounds.getMaxY() <= height + 1
        || bounds.getHeight() > height && bounds.getMaxY() > 0 && bounds.getMinY() < height;
  }

  private Bounds bounds(Node node) {
    return viewport.sceneToLocal(node.localToScene(node.getLayoutBounds()));
  }

  private void setCurrent(int newRow, int newPart) {
    row = newRow;
    part = newPart;
    viewport.requestLayout();
    view.notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
  }

  /** Goes to the next part, or scrolls towards it while it is not in sight. */
  private void move(int direction) {
    if (rows.isEmpty()) {
      return;
    }
    if (current() == null || !isInSight(row, part)) {
      // The page was scrolled away from it.
      int[] found = firstInSight(direction);
      if (found != null) {
        setCurrent(found[0], found[1]);
        return;
      }
    }
    int[] next = next(row, part, direction);
    if (next != null && isInSight(next[0], next[1])) {
      setCurrent(next[0], next[1]);
      return;
    }
    scrollBy(direction * SCROLL);
    if (next != null && isInSight(next[0], next[1])) {
      setCurrent(next[0], next[1]);
    }
  }

  private int[] next(int fromRow, int fromPart, int direction) {
    int at = fromRow;
    int which = fromPart + direction;
    while (true) {
      if (which >= 0 && which < partCount(rows.get(at))) {
        return new int[] {at, which};
      }
      at += direction;
      if (at < 0 || at >= rows.size()) {
        return null;
      }
      which = direction > 0 ? 0 : partCount(rows.get(at)) - 1;
    }
  }

  private int[] firstInSight(int direction) {
    int from = direction > 0 ? anchor : rows.size() - 1;
    int to = direction > 0 ? rows.size() : anchor - 1;
    for (int i = from; i != to; i += direction) {
      if (!nodes.containsKey(rows.get(i))) {
        if (direction > 0) {
          break;
        }
        continue;
      }
      int count = partCount(rows.get(i));
      for (int j = 0; j < count; j++) {
        int which = direction > 0 ? j : count - 1 - j;
        if (isInSight(i, which)) {
          return new int[] {i, which};
        }
      }
    }
    return null;
  }

  private void bringPartIntoView() {
    if (rows.isEmpty() || viewport.getHeight() <= 0) {
      return;
    }
    view.layout();
    if (!isInSight(row, part)) {
      anchor = row;
      offset = 0;
      viewport.requestLayout();
    }
  }

  // --- The keyboard --------------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (rows.isEmpty()
        || event.isShiftDown()
        || event.isControlDown()
        || event.isAltDown()
        || event.isMetaDown()) {
      return;
    }
    byKeyboard = true;
    double page = Math.max(SCROLL, viewport.getHeight() - SCROLL);
    switch (event.getCode()) {
      case DOWN -> move(1);
      case UP -> move(-1);
      case PAGE_DOWN -> scrollBy(page);
      case PAGE_UP -> scrollBy(-page);
      case HOME -> {
        anchor = 0;
        offset = 0;
        goToTitle();
        setCurrent(row, part);
      }
      case END -> {
        anchor = rows.size() - 1;
        offset = Double.MAX_VALUE;
        relayout();
        int[] last = firstInSight(-1);
        if (last != null) {
          setCurrent(last[0], last[1]);
        }
      }
      case LEFT, RIGHT -> {
        if (!(rows.get(row) instanceof Heading heading)) {
          return;
        }
        view.setFolded(heading, event.getCode() == KeyCode.LEFT);
      }
      case SPACE -> {
        PagePart one = current();
        if (one == null || one.kind() != Kind.BOX) {
          return;
        }
        one.act().run();
      }
      case ENTER -> enter();
      default -> {
        return;
      }
    }
    event.consume();
  }

  private void enter() {
    PagePart one = current();
    if (view.draftProperty().get() && (one == null || one.kind() != Kind.WHERE)) {
      view.request(new PageRequest.Write());
      return;
    }
    if (one != null
        && (one.kind() == Kind.LINK || one.kind() == Kind.HEADING || one.kind() == Kind.WHERE)) {
      one.act().run();
    } else if (view.editOfferedProperty().get()) {
      view.request(new PageRequest.Edit(rows.get(row).start()));
    }
  }

  // --- The pointer -----------------------------------------------------------------------

  private PageRowNode rowOf(Object target) {
    for (Node node = target instanceof Node one ? one : null;
        node != null;
        node = node.getParent()) {
      if (node instanceof PageRowNode found) {
        return found;
      }
    }
    return null;
  }

  private void pressed(MouseEvent event) {
    byKeyboard = false;
    view.requestFocus();
    PageRowNode node = rowOf(event.getPickResult().getIntersectedNode());
    if (node != null && event.getButton() == MouseButton.PRIMARY) {
      node.partOf(event.getPickResult().getIntersectedNode())
          .ifPresent(which -> setCurrent(indexOf(node), which));
    }
    viewport.requestLayout();
  }

  private int indexOf(PageRowNode node) {
    for (int i = 0; i < rows.size(); i++) {
      if (nodes.get(rows.get(i)) == node) {
        return i;
      }
    }
    return 0;
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    Node picked = event.getPickResult().getIntersectedNode();
    PageRowNode node = rowOf(picked);
    if (node == null) {
      if (view.draftProperty().get()) {
        view.request(new PageRequest.Write());
        event.consume();
      }
      return;
    }
    OptionalInt which = node.partOf(picked);
    if (view.draftProperty().get()
        && which.stream().noneMatch(one -> node.parts().get(one).kind() == Kind.WHERE)) {
      view.request(new PageRequest.Write());
      event.consume();
      return;
    }
    Point2D point = node.sceneToLocal(event.getSceneX(), event.getSceneY());
    Optional<Kind> kind = which.stream().mapToObj(one -> node.parts().get(one).kind()).findFirst();
    boolean inText =
        node.row() instanceof Title
            ? false
            : kind.isEmpty() || kind.get() == Kind.HEADING && !node.isBeforeText(point.getX());
    if (inText
        && view.editedOnClickProperty().get()
        && view.editOfferedProperty().get()
        && event.getClickCount() == 1
        && !(event.isShiftDown()
            || event.isControlDown()
            || event.isAltDown()
            || event.isMetaDown())) {
      node.edit(node.offsetAt(point.getX(), point.getY()));
    } else if (which.isPresent() && node.parts().get(which.getAsInt()).kind() != Kind.TITLE) {
      node.parts().get(which.getAsInt()).act().run();
    } else if (event.getClickCount() == 2) {
      node.edit(node.offsetAt(point.getX(), point.getY()));
    }
    event.consume();
  }

  /** The row that a place of the text is in: the last one that starts before it. */
  private int rowAt(int offset) {
    int found = 0;
    for (int i = 1; i < rows.size() && rows.get(i).start() <= offset; i++) {
      found = i;
    }
    return found;
  }

  OptionalDouble lineAt(int offset) {
    if (rows.isEmpty() || viewport.getHeight() <= 0) {
      return OptionalDouble.empty();
    }
    view.layout();
    PageRowNode node = nodes.get(rows.get(rowAt(offset)));
    if (node == null || node.row() instanceof Title) {
      return OptionalDouble.empty();
    }
    double y = node.getLayoutY() + node.lineAt(offset);
    return y >= 0 && y < viewport.getHeight() ? OptionalDouble.of(y) : OptionalDouble.empty();
  }

  void showLineAt(int offset, double y) {
    if (rows.isEmpty() || viewport.getWidth() <= 0) {
      return;
    }
    int at = rowAt(offset);
    if (at == 0) {
      return;
    }
    measure(rows.get(at), viewport.getWidth());
    PageRowNode node = nodes.get(rows.get(at));
    node.resize(viewport.getWidth(), heights.get(rows.get(at)));
    anchor = at;
    this.offset = node.lineAt(offset) - y;
    relayout();
    // The keyboard goes on from there, without a move of the page.
    int[] near = next(at, -1, 1);
    if (near == null || !isInSight(near[0], near[1])) {
      near = next(at, 0, -1);
    }
    if (near == null || !isInSight(near[0], near[1])) {
      near = firstInSight(1);
    }
    if (near != null) {
      row = near[0];
      part = near[1];
    }
  }

  private void scrolled(ScrollEvent event) {
    int before = anchor;
    double by = offset;
    scrollBy(-event.getDeltaY());
    // At its end the page leaves the wheel to what it is in.
    if (before != anchor || by != offset) {
      event.consume();
    }
  }

  // --- Places ----------------------------------------------------------------------------

  private void scrollBy(double delta) {
    if (delta != 0 && !rows.isEmpty()) {
      offset += delta;
      relayout();
    }
  }

  private void relayout() {
    viewport.requestLayout();
    view.layout();
  }

  private void scrollTo(double value) {
    double y = 0;
    for (int i = 0; i < rows.size(); i++) {
      double height = height(rows.get(i));
      if (y + height > value || i == rows.size() - 1) {
        anchor = i;
        offset = value - y;
        break;
      }
      y += height;
    }
    viewport.requestLayout();
  }

  /** The height of a row as it was measured, or else as its text lets expect it. */
  private double height(PageRow one) {
    Double known = heights.get(one);
    return known != null ? known : guess(one, measuredWidth);
  }

  /** The height that the text of a row lets expect in a width. */
  static double guess(PageRow one, double width) {
    double lines = 1;
    double length = 0;
    for (PageRun run : one.runs()) {
      length += run.text().length();
      if (run.text().endsWith("\n")) {
        lines++;
      }
    }
    return 12 + 20 * Math.max(lines, Math.ceil(length * 7 / Math.max(80, width)));
  }

  private double measure(PageRow one, double width) {
    PageRowNode node = nodes.get(one);
    if (node == null) {
      node = new PageRowNode(view, one);
      nodes.put(one, node);
      viewport.getChildren().add(node);
      node.applyCss();
    }
    double height = node.prefHeight(width);
    heights.put(one, height);
    return height;
  }

  /** The height of the whole page at a width. */
  private double contentHeight(double width) {
    if (width != measuredWidth) {
      heights.clear();
      measuredWidth = width;
    }
    double total = end();
    double measured = 0;
    for (PageRow one : rows) {
      Double known = heights.get(one);
      double height =
          known != null ? known : measured < MEASURED ? measure(one, width) : height(one);
      total += height;
      measured += height;
    }
    return total;
  }

  /** What the rows are in. */
  private final class Viewport extends Pane {
    private final Rectangle clip = new Rectangle();

    Viewport() {
      getStyleClass().add("page-viewport");
      setClip(clip);
      setPickOnBounds(true);
    }

    @Override
    protected double computePrefWidth(double height) {
      return 0;
    }

    @Override
    protected double computePrefHeight(double width) {
      return 0;
    }

    @Override
    protected void layoutChildren() {
      double all = getWidth();
      double width = column(all);
      double height = getHeight();
      clip.setWidth(all);
      clip.setHeight(height);
      if (rows.isEmpty() || width <= 0 || height <= 0) {
        bar.setVisible(false);
        ring.setVisible(false);
        return;
      }
      if (width != measuredWidth) {
        heights.clear();
        measuredWidth = width;
      }
      settle(width);
      double end = place(width, height, false);
      if (end < height && (anchor > 0 || offset > 0)) {
        offset -= height - end;
        settle(width);
      }
      place(width, height, true);
      placeBar(height);
      placeRing();
    }

    /** Makes the anchor the row that the top of the viewport is in. */
    private void settle(double width) {
      if (offset > 1e9) {
        offset = measure(rows.get(anchor), width);
      }
      while (offset < 0 && anchor > 0) {
        anchor--;
        offset += measure(rows.get(anchor), width);
      }
      offset = Math.max(0, offset);
      while (anchor < rows.size() - 1 && offset >= measure(rows.get(anchor), width)) {
        offset -= heights.get(rows.get(anchor));
        anchor++;
      }
      offset = Math.round(offset);
    }

    /** Lays out the rows from the anchor on; returns where the last one ends. */
    private double place(double width, double height, boolean last) {
      Set<PageRowNode> used = new HashSet<>();
      double y = -offset;
      int i = anchor;
      for (; i < rows.size() && y < height; i++) {
        PageRow one = rows.get(i);
        double high = measure(one, width);
        nodes.get(one).resizeRelocate(sideOf(getWidth()), y, width, high);
        used.add(nodes.get(one));
        y += high;
      }
      if (last && nodes.size() > used.size()) {
        nodes.values().removeIf(node -> !used.contains(node));
        getChildren().removeIf(node -> node instanceof PageRowNode one && !used.contains(one));
      }
      if (last) {
        placeCaret(i == rows.size() ? y : height);
      }
      return i == rows.size() ? y + end() : Double.MAX_VALUE;
    }

    /** Puts the caret of a draft under its last row, where the text goes. */
    private void placeCaret(double y) {
      boolean there = view.draftProperty().get();
      caret.setVisible(there);
      if (there) {
        double em = unit.getFont().getSize();
        caret.resizeRelocate(
            sideOf(getWidth()) + TEXT_LEFT, Math.round(y), 2, Math.round(PageMeasures.line(em)));
      }
    }

    private void placeBar(double height) {
      double total = end();
      double before = offset;
      for (int i = 0; i < rows.size(); i++) {
        double high = height(rows.get(i));
        total += high;
        before += i < anchor ? high : 0;
      }
      double most = Math.max(0, total - height);
      moving = true;
      bar.setVisible(most > 0.5);
      bar.setMax(most);
      bar.setVisibleAmount(total <= 0 ? 0 : most * height / total);
      bar.setBlockIncrement(height);
      bar.setUnitIncrement(SCROLL);
      bar.setValue(Math.min(most, before));
      moving = false;
    }

    private void placeRing() {
      PagePart one = current();
      boolean visible = view.isFocused() && byKeyboard && one != null;
      ring.setVisible(visible);
      if (!visible) {
        return;
      }
      if (view.draftProperty().get()
          && one.kind() == Kind.TITLE
          && caret.getLayoutY() + caret.getHeight() <= getHeight()) {
        // A caret is too little to be seen alone, and the text is written on its line.
        placeRing(
            new BoundingBox(
                caret.getLayoutX(),
                caret.getLayoutY(),
                column(getWidth()) - 2 * TEXT_LEFT,
                caret.getHeight()));
        return;
      }
      nodes.get(rows.get(row)).layout();
      placeRing(bounds(one.ringed()));
    }

    private void placeRing(Bounds bounds) {
      ring.resizeRelocate(
          Math.floor(Math.max(0, bounds.getMinX() - RING)),
          Math.floor(Math.max(0, bounds.getMinY() - RING)),
          Math.ceil(bounds.getWidth() + 2 * RING),
          Math.ceil(bounds.getHeight() + 2 * RING));
    }
  }

  @Override
  protected void layoutChildren(double x, double y, double width, double height) {
    viewport.resizeRelocate(x, y, width, height);
    double thick = bar.prefWidth(-1);
    bar.resizeRelocate(x + width - thick, y, thick, height);
  }

  @Override
  protected double computeMinWidth(double h, double top, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computeMinHeight(
      double width, double top, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computePrefWidth(
      double h, double top, double right, double bottom, double left) {
    return 480;
  }

  /** The height of the whole page, so that an owner can put something right under a short one. */
  @Override
  protected double computePrefHeight(
      double width, double top, double right, double bottom, double left) {
    double room =
        width > 0 ? column(width - left - right) : measuredWidth > 0 ? measuredWidth : 480;
    return top + Math.ceil(contentHeight(room)) + bottom;
  }

  // --- Screen readers ----------------------------------------------------------------------

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> rows.size();
      case ITEM_AT_INDEX ->
          parameters[0] instanceof Integer index && index >= 0 && index < rows.size()
              ? nodes.get(rows.get(index))
              : null;
      case FOCUS_ITEM -> current() == null ? null : current().node();
      case VERTICAL_SCROLLBAR -> bar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }
}
