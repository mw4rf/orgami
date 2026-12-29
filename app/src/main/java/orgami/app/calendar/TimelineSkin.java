package orgami.app.calendar;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SkinBase;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.EntryMatches;
import orgami.app.model.RowIntent;

/**
 * Draws a {@link TimelineView} with one node for each line in sight, as {@link
 * orgami.app.controls.AgendaListView} does and for the same reasons: a line that leaves the
 * viewport is hidden and serves the next one that comes in, and is never removed.
 */
final class TimelineSkin extends SkinBase<TimelineView> {
  private static final double MIN_THUMB = 32;

  /**
   * A line that stays where it is when the model changes.
   *
   * @param offset from the top of the viewport
   */
  private record Anchor(GridCursor line, double offset) {}

  private final Messages messages;
  private final Pane viewport = new Pane();
  private final Rectangle clip = new Rectangle();
  private final ScrollBar scrollBar = new ScrollBar();
  private final TimelineHeading sticky;
  private final Label empty = new Label();

  private final Map<Integer, TimelineLine> shown = new HashMap<>();
  private final Deque<TimelineHeading> freeHeadings = new ArrayDeque<>();
  private final Deque<TimelineEntry> freeEntries = new ArrayDeque<>();

  /** Lines of the former model, not hidden yet, that the new one may take back. */
  private final List<TimelineLine> aside = new ArrayList<>();

  private TimelineModel model = TimelineModel.EMPTY;
  private TimelineGeometry geometry = new TimelineGeometry(TimelineModel.EMPTY, 1, 1);
  private double height;
  private Optional<Anchor> anchor = Optional.empty();

  private int bindings;

  TimelineSkin(TimelineView view) {
    super(view);
    messages = view.messages();
    sticky = new TimelineHeading(messages);
    sticky.getStyleClass().add("sticky");
    // It repeats a heading that a screen reader finds in its place.
    sticky.setAccessibleRole(AccessibleRole.NODE);
    sticky.setVisible(false);
    sticky.setViewOrder(-1);
    viewport.setClip(clip);
    viewport.getChildren().add(sticky);
    empty.getStyleClass().add("timeline-empty");
    empty.setVisible(false);
    empty.setWrapText(true);
    empty.setMouseTransparent(true);
    scrollBar.setOrientation(Orientation.VERTICAL);
    scrollBar.setFocusTraversable(false);
    getChildren().setAll(viewport, empty, scrollBar);

    registerChangeListener(view.modelProperty(), _ -> modelChanged());
    registerChangeListener(view.selectionProperty(), _ -> cursorChanged());
    registerChangeListener(scrollBar.valueProperty(), _ -> view.requestLayout());
    registerChangeListener(scrollBar.pressedProperty(), _ -> view.requestLayout());
    view.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    view.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    view.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    view.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    view.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    modelChanged();
  }

  // --- Drawing ---------------------------------------------------------------

  private void modelChanged() {
    TimelineModel next = getSkinnable().modelProperty().get();
    // Two models may come before a layout: the second one keeps the line of the first anchor.
    anchor =
        anchor
            .flatMap(before -> anchorAt(before.line(), before.offset(), next))
            .or(() -> anchor(next));
    model = next;
    geometry = new TimelineGeometry(model, geometry.headingHeight(), geometry.rowHeight());
    setAside();
    boolean nothing = model != TimelineModel.EMPTY && model.days().isEmpty();
    empty.setVisible(nothing);
    if (nothing) {
      DateWords words = new DateWords(messages, model.today());
      empty.setText(
          messages.text(
              "timeline.empty",
              words.full(model.period().first()),
              words.full(model.period().last())));
    }
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
    getSkinnable().requestLayout();
  }

  /** Finds the first line in sight that is in the next model too, else the day at the top. */
  private Optional<Anchor> anchor(TimelineModel next) {
    int first = geometry.at(top());
    if (height == 0 || first < 0) {
      return Optional.empty();
    }
    int last = geometry.at(top() + height - 1);
    for (int i = first; i <= last; i++) {
      Optional<Anchor> found = anchorAt(lineAt(i), geometry.top(i) - top(), next);
      if (found.isPresent()) {
        return found;
      }
    }
    return next.nearest(geometry.day(first).date()).map(day -> new Anchor(GridCursor.on(day), 0));
  }

  private Optional<Anchor> anchorAt(GridCursor line, double offset, TimelineModel next) {
    LocalDate day = line.day().orElseThrow();
    EntryMatches matches = getSkinnable().matches();
    return line.item()
        .map(item ->
            next.sameOn(day, item, matches.now(item.row().entry()))
                .map(same -> GridCursor.on(day, same)))
        .orElseGet(
            () -> next.indexOf(day) >= 0 ? Optional.of(GridCursor.on(day)) : Optional.empty())
        .map(found -> new Anchor(found, offset));
  }

  private GridCursor lineAt(int index) {
    LocalDate day = geometry.day(index).date();
    return geometry
        .item(index)
        .map(item -> GridCursor.on(day, item))
        .orElseGet(() -> GridCursor.on(day));
  }

  @Override
  protected void layoutChildren(double x, double y, double width, double viewHeight) {
    TimelineView view = getSkinnable();
    if (geometry.headingHeight() != view.headingHeight()
        || geometry.rowHeight() != view.rowHeight()) {
      anchor = anchor.or(() -> anchor(model));
      geometry = new TimelineGeometry(model, view.headingHeight(), view.rowHeight());
      setAside();
    }
    height = viewHeight;
    viewport.resizeRelocate(x, y, width, viewHeight);
    clip.setWidth(width);
    clip.setHeight(viewHeight);
    double overflow = Math.max(0, geometry.height() - viewHeight);
    scrollBar.setMax(overflow);
    // In a long list the thumb would be too small to be seen, or caught.
    scrollBar.setVisibleAmount(
        geometry.height() == 0 || viewHeight == 0
            ? 0
            : overflow * Math.max(viewHeight / geometry.height(), MIN_THUMB / viewHeight));
    scrollBar.setUnitIncrement(geometry.rowHeight());
    scrollBar.setBlockIncrement(page());
    scrollBar.setVisible(overflow > 0);
    settle();
    double barWidth = scrollBar.prefWidth(-1);
    scrollBar.resizeRelocate(x + width - barWidth, y, barWidth, viewHeight);
    double emptyWidth = Math.max(0, width - 2 * TimelineLine.PADDING);
    empty.resizeRelocate(x + TimelineLine.PADDING, y, emptyWidth, viewHeight / 2);
    render(width);
    askForMore();
  }

  /** Goes where the changes since the last layout want: the last one that applies decides. */
  private void settle() {
    Optional<Integer> top =
        getSkinnable().takeTop().map(geometry::indexOf).filter(line -> line >= 0);
    if (top.isPresent()) {
      scrollTo(geometry.top(top.get()));
    } else {
      anchor.ifPresent(
          kept -> scrollTo(geometry.top(geometry.indexOf(kept.line())) - kept.offset()));
    }
    anchor = Optional.empty();
    int line = line();
    if (getSkinnable().takeFollowing() && line >= 0) {
      bringIntoView(line);
    }
    if (scrollBar.getValue() > scrollBar.getMax()) {
      scrollBar.setValue(scrollBar.getMax());
    }
  }

  private double top() {
    return Math.round(scrollBar.getValue());
  }

  /** How far a page goes: a line and the heading that covers the top stay in sight. */
  private double page() {
    return Math.max(geometry.rowHeight(), height - geometry.headingHeight() - geometry.rowHeight());
  }

  private void render(double width) {
    double top = top();
    int first = height > 0 ? geometry.at(top) : -1;
    int last = first < 0 ? -1 : geometry.at(top + height - 1);
    shown
        .entrySet()
        .removeIf(line -> {
          if (first >= 0 && line.getKey() >= first && line.getKey() <= last) {
            return false;
          }
          recycle(line.getValue());
          return true;
        });
    if (first < 0) {
      recycleRest();
      sticky.setVisible(false);
      return;
    }
    List<Integer> missing = new ArrayList<>();
    for (int i = first; i <= last; i++) {
      if (!shown.containsKey(i)) {
        Optional<TimelineLine> line = reuse(i);
        if (line.isPresent()) {
          shown.put(i, line.get());
        } else {
          missing.add(i);
        }
      }
    }
    // Only now, so that no line takes the node of one that is drawn already.
    recycleRest();
    missing.forEach(i -> shown.put(i, bind(i)));
    double timeWidth = getSkinnable().timeWidth();
    shown.forEach((i, line) -> {
      if (line instanceof TimelineEntry entry) {
        entry.setTimeWidth(timeWidth);
      }
      line.resizeRelocate(0, geometry.top(i) - top, width, geometry.heightOf(i));
    });
    markCursor();
    placeSticky(first, top, width);
  }

  /** Returns the node of a line of the former model that looks like this one. */
  private Optional<TimelineLine> reuse(int index) {
    Optional<GridItem> item = geometry.item(index);
    for (Iterator<TimelineLine> lines = aside.iterator(); lines.hasNext(); ) {
      TimelineLine line = lines.next();
      if (line instanceof TimelineEntry entry
          && item.filter(value -> value.looksLike(entry.item())).isPresent()) {
        entry.replace(item.get());
        lines.remove();
        return Optional.of(line);
      }
    }
    return Optional.empty();
  }

  private TimelineLine bind(int index) {
    TimelineLine line;
    Optional<GridItem> item = geometry.item(index);
    if (item.isPresent()) {
      TimelineEntry entry = take(freeEntries, () -> new TimelineEntry(messages));
      entry.show(item.get());
      bindings++;
      line = entry;
    } else {
      TimelineHeading heading = take(freeHeadings, () -> new TimelineHeading(messages));
      heading.show(geometry.day(index), model.today());
      line = heading;
    }
    line.setVisible(true);
    // The styles of this pulse are already computed: without this, the line would be drawn once
    // with those of the entry that it showed before.
    line.applyCss();
    return line;
  }

  private <T extends TimelineLine> T take(Deque<T> free, Supplier<T> maker) {
    if (!free.isEmpty()) {
      return free.pop();
    }
    T line = maker.get();
    viewport.getChildren().add(line);
    return line;
  }

  private void recycle(TimelineLine line) {
    line.setVisible(false);
    switch (line) {
      case TimelineHeading heading -> freeHeadings.push(heading);
      case TimelineEntry entry -> freeEntries.push(entry);
    }
  }

  /** Keeps the lines for {@link #reuse}: most of them look the same after a change. */
  private void setAside() {
    shown.keySet().stream().sorted().map(shown::get).forEach(aside::add);
    shown.clear();
  }

  private void recycleRest() {
    aside.forEach(this::recycle);
    aside.clear();
  }

  /** Returns how many times a line was given the texts of another entry so far. */
  int bindings() {
    return bindings;
  }

  /** Shows the heading of the first day in sight, pushed out by the next one. */
  private void placeSticky(int first, double top, double width) {
    int heading = geometry.headingOf(first);
    boolean needed = geometry.top(heading) < top;
    sticky.setVisible(needed);
    if (!needed) {
      return;
    }
    TimelineDay day = geometry.day(first);
    double bottom = geometry.bottom(heading + day.items().size());
    sticky.show(day, model.today());
    sticky.mark(heading == line(), heading);
    sticky.applyCss();
    sticky.resizeRelocate(
        0, Math.min(0, bottom - top - geometry.headingHeight()), width, geometry.headingHeight());
  }

  // --- More days ---------------------------------------------------------------

  private void askForMore() {
    // The thumb would jump under the pointer that holds it.
    if (height == 0 || scrollBar.isPressed()) {
      return;
    }
    double top = top();
    getSkinnable()
        .near(top < height, geometry.height() - top - height < height)
        // Not during a layout: the answer may come at once.
        .ifPresent(wanted -> Platform.runLater(() -> getSkinnable().tell(wanted)));
  }

  // --- The cursor ------------------------------------------------------------

  /** Returns the line of the cursor, or -1. */
  private int line() {
    return geometry.indexOf(getSkinnable().selectionProperty().get());
  }

  private void cursorChanged() {
    getSkinnable().requestLayout();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  private void markCursor() {
    int cursor = line();
    shown.forEach((index, line) -> line.mark(index == cursor, index));
  }

  private void bringIntoView(int line) {
    double covered = geometry.isHeading(line) ? 0 : geometry.headingHeight();
    if (geometry.top(line) - covered < top()) {
      scrollTo(geometry.top(line) - covered);
    } else if (geometry.bottom(line) > top() + height) {
      scrollTo(geometry.bottom(line) - height);
    }
  }

  private void scrollTo(double value) {
    // Fractions are kept, as a trackpad sends less than a pixel at a time; top() rounds them.
    scrollBar.setValue(Math.clamp(value, 0, scrollBar.getMax()));
  }

  // --- Keyboard --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (model == TimelineModel.EMPTY || event.isAltDown()) {
      return;
    }
    boolean ends = event.isShortcutDown();
    switch (event.getCode()) {
      case UP -> step(-1);
      case DOWN -> step(1);
      case PAGE_UP -> page(-1);
      case PAGE_DOWN -> page(1);
      case HOME -> goToEnd(-1, ends);
      case END -> goToEnd(1, ends);
      case ENTER -> {
        Optional<GridItem> item = getSkinnable().selectionProperty().get().item();
        if (ends || item.isEmpty()) {
          return;
        }
        getSkinnable().emit(new RowIntent.Open(item.get().row()));
      }
      default -> {
        return;
      }
    }
    event.consume();
  }

  /** Returns the first line, from one on, at which the arrows stop, or -1. */
  private int stop(int from, int direction) {
    for (int i = from; i >= 0 && i < geometry.size(); i += direction) {
      // A heading is passed over, unless it is all that the day has.
      if (!geometry.isHeading(i) || geometry.day(i).items().isEmpty()) {
        return i;
      }
    }
    return -1;
  }

  private void step(int direction) {
    int line = line();
    if (line < 0) {
      start(direction);
    } else {
      goToOrPush(stop(line + direction, direction), direction);
    }
  }

  /** The keyboard starts at today, or in what is in sight if today is not there. */
  private void start(int direction) {
    int today = geometry.indexOf(model.today());
    int from = today >= 0 ? today : geometry.at(top());
    if (from < 0) {
      getSkinnable().push(direction > 0);
    } else {
      goToOrPush(stop(from, 1), direction);
    }
  }

  private void page(int direction) {
    int line = line();
    if (line < 0) {
      start(direction);
      return;
    }
    int target = geometry.at(Math.max(0, geometry.top(line) + direction * page()));
    // From a heading to the first entry of its day, in both directions, so that a page back undoes
    // a page forward.
    int stop = stop(target, 1);
    if (stop < 0 || (stop - line) * direction <= 0) {
      stop = stop(target, direction);
    }
    if (stop < 0) {
      stop = stop(direction > 0 ? geometry.size() - 1 : 0, -direction);
    }
    goToOrPush(stop == line ? -1 : stop, direction);
  }

  /** Goes to an end of the days, but to today first if it is on the way. */
  private void goToEnd(int direction, boolean atOnce) {
    int line = line();
    int today = geometry.indexOf(model.today());
    boolean onTheWay = today >= 0 && (line < 0 || (today - line) * direction > 0);
    if (onTheWay && !atOnce) {
      getSkinnable().goTo(model.today());
      return;
    }
    int end = stop(direction > 0 ? geometry.size() - 1 : 0, -direction);
    goToOrPush(end == line ? -1 : end, direction);
  }

  private void goToOrPush(int line, int direction) {
    if (line >= 0) {
      getSkinnable().moveTo(lineAt(line));
    } else {
      getSkinnable().push(direction > 0);
    }
  }

  // --- Pointer ---------------------------------------------------------------

  private void pressed(MouseEvent event) {
    getSkinnable().requestFocus();
    if (event.getButton() == MouseButton.PRIMARY) {
      target(event)
          .ifPresent(line ->
              getSkinnable()
                  .moveTo(
                      switch (line) {
                        case TimelineHeading heading -> GridCursor.on(heading.date());
                        case TimelineEntry entry ->
                            GridCursor.on(entry.item().reason().day().orElseThrow(), entry.item());
                      }));
    }
  }

  /**
   * What to do with an entry is chosen on its line, which is selected first, or on the selected.
   */
  private void menuRequested(ContextMenuEvent event) {
    if (!event.isKeyboardTrigger()) {
      if (!(target(event).orElse(null) instanceof TimelineEntry entry)) {
        return;
      }
      getSkinnable().moveTo(GridCursor.on(entry.item().reason().day().orElseThrow(), entry.item()));
    }
    Optional<GridItem> item = getSkinnable().selectionProperty().get().item();
    if (item.isPresent()) {
      getSkinnable().emit(new RowIntent.ShowMenu(item.get().row()));
      event.consume();
    }
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() == MouseButton.PRIMARY
        && event.isStillSincePress()
        && event.getClickCount() == 2
        && target(event).orElse(null) instanceof TimelineEntry entry) {
      getSkinnable().emit(new RowIntent.Open(entry.item().row()));
    }
  }

  /** JavaFX has already found the node under the pointer: it is a line, or in it. */
  private static Optional<TimelineLine> target(Event event) {
    Node node = event.getTarget() instanceof Node found ? found : null;
    while (node != null && !(node instanceof TimelineLine)) {
      node = node.getParent();
    }
    return Optional.ofNullable((TimelineLine) node);
  }

  private void scrolled(ScrollEvent event) {
    double delta = event.getDeltaY();
    if (delta == 0 || model == TimelineModel.EMPTY) {
      return;
    }
    if (delta > 0 && scrollBar.getValue() <= 0) {
      getSkinnable().push(false);
    } else if (delta < 0 && scrollBar.getValue() >= scrollBar.getMax()) {
      getSkinnable().push(true);
    } else {
      scrollTo(scrollBar.getValue() - delta);
    }
    event.consume();
  }

  // --- Screen readers --------------------------------------------------------

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> geometry.size();
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? shown.get(index) : null;
      case FOCUS_ITEM -> shown.get(line());
      case SELECTED_ITEMS ->
          FXCollections.observableArrayList(
              Optional.ofNullable(shown.get(line())).stream().toList());
      case MULTIPLE_SELECTION -> false;
      case VERTICAL_SCROLLBAR -> scrollBar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  // --- Sizes -----------------------------------------------------------------

  /** The lines adapt to any width; those of the children say nothing about the list. */
  @Override
  protected double computeMinWidth(double h, double t, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computeMinHeight(double w, double t, double right, double bottom, double left) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double h, double t, double right, double bottom, double left) {
    return 500;
  }

  @Override
  protected double computePrefHeight(double w, double t, double right, double bottom, double left) {
    return 500;
  }
}
