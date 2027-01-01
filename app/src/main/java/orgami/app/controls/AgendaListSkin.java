package orgami.app.controls;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import javafx.collections.FXCollections;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SkinBase;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.DateMark;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.Branch;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.RowIntent;
import orgami.app.model.Selection;
import orgami.app.model.TypeAhead;
import orgami.engine.preferences.ListPreferences;

/**
 * Draws an {@link AgendaListView} with one node for each line in sight.
 *
 * <p>The prototype of the time grid showed what costs in JavaFX (plan/ARCHITECTURE.md §8): nodes
 * are as fast as a canvas as long as their number is that of what is visible, and adding a node to
 * the scene or taking it out makes JavaFX compute its styles again. So a line that leaves the
 * viewport is hidden and serves the next one that comes in, and is never removed. The heights of
 * the lines depend on their kind only, so the place of each is known without making its node; a
 * {@code ListView} would have to be told one height for all, or guess, and has no title that stays.
 */
final class AgendaListSkin extends SkinBase<AgendaListView> {
  private static final double MIN_THUMB = 32;

  /** The pointer moves by so much before a press is a drag. */
  private static final double DRAG_START = 4;

  /**
   * A press on a row, which may become a drag.
   *
   * @param alone whether the row was one of several selected ones: without a drag, it is the only
   *     one once the button is released
   */
  private record Press(int index, EntryRow row, double x, double y, boolean alone) {}

  private final Pane viewport = new Pane();
  private final Rectangle clip = new Rectangle();
  private final ScrollBar scrollBar = new ScrollBar();
  private final TitleLine sticky = new TitleLine();

  /** Transparent, not hidden, so that JavaFX styles them: they give the size of the text. */
  private final Label ruler = new Label();

  /** Likewise, for the width of the badges. */
  private final KeywordBadge badgeRuler = new KeywordBadge();

  /** For the width of the dates. It has an icon, and so is in sight while it is asked only. */
  private final DateLabel dateRuler = new DateLabel(DateMark.Kind.SCHEDULED);

  private final Map<Integer, ListLine> shown = new HashMap<>();
  private final Deque<EntryRowNode> freeRows = new ArrayDeque<>();
  private final Deque<TitleLine> freeTitles = new ArrayDeque<>();
  private final Deque<BodyLineNode> freeBodies = new ArrayDeque<>();
  private final Deque<EventLine> freeEvents = new ArrayDeque<>();
  private final Deque<ReminderLine> freeReminders = new ArrayDeque<>();
  private final TypeAhead typeAhead = new TypeAhead();
  private final ContextMenu menu = new ContextMenu();
  private final Messages messages;

  private AgendaList list = AgendaList.EMPTY;
  private ListGeometry geometry =
      new ListGeometry(AgendaList.EMPTY, new ListGeometry.Heights(1, 1, 1, 1));
  private ListGeometry.Heights heights;
  private Font font;
  private double keywordWidth;
  private double dateWidth;
  private RowLayout layout;
  private Node message;
  private double height;

  /** Lines of the former layout, not hidden yet, that the new one may take back. */
  private final List<ListLine> aside = new ArrayList<>();

  private Anchor anchor;
  private int bindings;

  /** Null if no row is pressed that can be dragged. */
  private Press press;

  /** The rows that the pointer drags; empty if it drags none. */
  private List<EntryRow> held = List.of();

  AgendaListSkin(AgendaListView view) {
    super(view);
    messages = view.messages();
    viewport.getStyleClass().add("list-viewport");
    viewport.setClip(clip);
    ruler.setOpacity(0);
    badgeRuler.setOpacity(0);
    dateRuler.setVisible(false);
    ruler.setMouseTransparent(true);
    badgeRuler.setMouseTransparent(true);
    dateRuler.setMouseTransparent(true);
    sticky.setVisible(false);
    sticky.setViewOrder(-1);
    viewport.getChildren().addAll(ruler, badgeRuler, dateRuler, sticky);
    ruler.setManaged(false);
    badgeRuler.setManaged(false);
    dateRuler.setManaged(false);
    scrollBar.setOrientation(Orientation.VERTICAL);
    scrollBar.setFocusTraversable(false);
    getChildren().setAll(viewport, scrollBar);

    registerChangeListener(view.listProperty(), _ -> listChanged());
    registerChangeListener(view.preferencesProperty(), _ -> preferencesChanged());
    registerChangeListener(view.statusProperty(), _ -> statusChanged());
    registerChangeListener(view.selectionProperty(), _ -> selectionChanged());
    registerChangeListener(scrollBar.valueProperty(), _ -> view.requestLayout());

    view.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    view.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
    view.addEventHandler(MouseEvent.MOUSE_RELEASED, this::released);
    view.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    view.addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    view.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    view.addEventHandler(KeyEvent.KEY_TYPED, this::keyTyped);
    view.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    listChanged();
    statusChanged();
  }

  @Override
  public void dispose() {
    cancelDrag();
    super.dispose();
  }

  // --- Drawing ---------------------------------------------------------------

  @Override
  protected void layoutChildren(double x, double y, double width, double viewHeight) {
    height = viewHeight;
    ListGeometry.Heights current = getSkinnable().heights();
    boolean measured =
        heights != null
            && heights.equals(current)
            && ruler.getFont().equals(font)
            && layout != null;
    double barWidth = scrollBar.prefWidth(-1);
    if (!measured) {
      heights = current;
      font = ruler.getFont();
      geometry = new ListGeometry(list, heights);
      keywordWidth = keywordWidth();
      dateWidth = dateWidth();
    }
    if (!measured || layout.width() != width) {
      layout = RowLayout.of(width, font.getSize(), keywordWidth, dateWidth, list);
      setAside();
    }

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
    scrollBar.setUnitIncrement(heights.row());
    scrollBar.setBlockIncrement(Math.max(heights.row(), viewHeight - heights.row()));
    scrollBar.setVisible(overflow > 0);
    if (anchor != null) {
      scrollTo(geometry.top(anchor.index()) - anchor.offset());
      anchor = null;
    }
    if (scrollBar.getValue() > overflow) {
      scrollBar.setValue(overflow);
    }
    scrollBar.resizeRelocate(x + width - barWidth, y, barWidth, viewHeight);
    if (message != null) {
      message.resizeRelocate(x, y, width, viewHeight);
    }
    render();
  }

  private double top() {
    return Math.round(scrollBar.getValue());
  }

  private void render() {
    double top = top();
    int first = geometry.at(top);
    int last = first < 0 ? -1 : geometry.at(top + height - 1);
    shown
        .entrySet()
        .removeIf(line -> {
          if (line.getKey() >= first && line.getKey() <= last && first >= 0) {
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
      ListLine line = shown.get(i);
      if (line == null) {
        line = reuse(i);
        if (line == null) {
          missing.add(i);
          continue;
        }
        shown.put(i, line);
      }
      line.resizeRelocate(0, geometry.top(i) - top, layout.width(), heightOf(i));
    }
    // Only now, so that no line takes the node of one that is drawn already.
    recycleRest();
    for (int i : missing) {
      ListLine line = bind(i);
      shown.put(i, line);
      line.resizeRelocate(0, geometry.top(i) - top, layout.width(), heightOf(i));
    }
    markSelection();
    placeSticky(first, last, top);
  }

  /** Returns the node of a line of the former layout that looks like this one, or null. */
  private ListLine reuse(int index) {
    ListItem item = list.items().get(index);
    for (Iterator<ListLine> lines = aside.iterator(); lines.hasNext(); ) {
      ListLine line = lines.next();
      boolean same =
          switch (line) {
            case EntryRowNode node -> item instanceof EntryRow row && row.looksLike(node.row());
            case TitleLine node -> item.equals(node.item());
            case BodyLineNode node -> item.equals(node.item());
            case EventLine node -> item.equals(node.item());
            case ReminderLine node -> item.equals(node.item());
          };
      if (same) {
        lines.remove();
        switch (line) {
          case EntryRowNode node -> {
            node.look(preferences().doneStyle());
            node.place(index, (EntryRow) item, layout);
            node.explain(obstacle(node.row()));
          }
          case TitleLine node -> node.place(layout);
          case BodyLineNode node -> node.place(layout);
          case EventLine node -> node.place(layout);
          case ReminderLine node -> node.place(layout);
        }
        return line;
      }
    }
    return null;
  }

  private ListLine bind(int index) {
    ListItem item = list.items().get(index);
    bindings++;
    ListLine line;
    if (item instanceof EntryRow row) {
      EntryRowNode node = take(freeRows, () -> new EntryRowNode(messages));
      node.look(preferences().doneStyle());
      node.show(index, row, layout);
      node.explain(obstacle(row));
      line = node;
    } else if (item instanceof ListItem.BodyLine text) {
      BodyLineNode node = take(freeBodies, BodyLineNode::new);
      node.show(text, layout);
      line = node;
    } else if (item instanceof ListItem.EventRow event) {
      EventLine node = take(freeEvents, () -> new EventLine(messages));
      node.show(event, layout);
      line = node;
    } else if (item instanceof ListItem.ReminderRow reminder) {
      ReminderLine node = take(freeReminders, () -> new ReminderLine(messages));
      node.show(reminder, layout);
      line = node;
    } else {
      TitleLine node = take(freeTitles, TitleLine::new);
      node.show(
          item,
          layout,
          item instanceof ListItem.BlockTitle block ? block.columns() : List.of(),
          false);
      line = node;
    }
    line.setVisible(true);
    // The styles of this pulse are already computed: without this, the line would be drawn once
    // with those of the entry that it showed before.
    line.applyCss();
    return line;
  }

  private Optional<String> obstacle(EntryRow row) {
    return getSkinnable().rowDrag().flatMap(drag -> drag.obstacle(row));
  }

  private <T extends ListLine> T take(Deque<T> free, Supplier<T> maker) {
    if (!free.isEmpty()) {
      return free.pop();
    }
    T line = maker.get();
    viewport.getChildren().add(line);
    return line;
  }

  private void recycle(ListLine line) {
    line.setVisible(false);
    switch (line) {
      case EntryRowNode row -> freeRows.push(row);
      case TitleLine title -> freeTitles.push(title);
      case BodyLineNode body -> freeBodies.push(body);
      case EventLine event -> freeEvents.push(event);
      case ReminderLine reminder -> freeReminders.push(reminder);
    }
  }

  /** Keeps the lines for {@link #reuse}: most of them look the same after a change. */
  private void setAside() {
    // From the top, where the lines will be looked for from the top too.
    shown.keySet().stream().sorted().map(shown::get).forEach(aside::add);
    shown.clear();
  }

  private void recycleRest() {
    aside.forEach(this::recycle);
    aside.clear();
  }

  /** Returns how many lines were given another text so far. */
  int bindings() {
    return bindings;
  }

  /** Shows the title of the first group in sight, pushed out by the line that ends the group. */
  private void placeSticky(int first, int last, double top) {
    int title = list.titleOf(first);
    boolean needed = preferences().stickyTitles() && title >= 0 && geometry.top(title) < top;
    sticky.setVisible(needed);
    if (!needed) {
      return;
    }
    double titleHeight = heightOf(title);
    double y = 0;
    for (int i = first + 1; i <= last; i++) {
      if (list.titleOf(i) != title) {
        y = Math.min(0, geometry.top(i) - top - titleHeight);
        break;
      }
    }
    sticky.show(list.items().get(title), layout, list.columnsAt(title), true);
    sticky.applyCss();
    sticky.resizeRelocate(0, y, layout.width(), titleHeight);
  }

  private void markSelection() {
    Selection selection = getSkinnable().getSelection();
    shown.forEach((index, line) -> {
      if (line instanceof EntryRowNode row) {
        row.mark(selection.contains(index), selection.lead() == index);
      }
    });
  }

  private double heightOf(int index) {
    return geometry.bottom(index) - geometry.top(index);
  }

  private double keywordWidth() {
    double widest = 0;
    for (KeywordMark keyword : list.keywords()) {
      badgeRuler.show(keyword);
      badgeRuler.applyCss();
      widest = Math.max(widest, Math.ceil(badgeRuler.prefWidth(-1)));
    }
    return widest;
  }

  /** Of the widest date, in the bold letters of one that is past. */
  private double dateWidth() {
    double widest = 0;
    dateRuler.setVisible(true);
    for (String text : list.dateShapes()) {
      dateRuler.show(new DateMark(DateMark.Kind.SCHEDULED, DateMark.Tone.OVERDUE, text, text));
      dateRuler.applyCss();
      widest = Math.max(widest, Math.ceil(dateRuler.prefWidth(-1)));
    }
    dateRuler.setVisible(false);
    return widest;
  }

  // --- Changes ---------------------------------------------------------------

  /**
   * A line that stays where it is when the list changes.
   *
   * @param offset from the top of the viewport
   */
  private record Anchor(int index, double offset) {}

  /** Finds the first line in sight that is in the new list too; none if the list is at its top. */
  private Anchor anchor(AgendaList next, EntryMatches matches) {
    if (layout == null || top() <= 0 || next.size() == 0) {
      return null;
    }
    int last = geometry.at(top() + height - 1);
    for (int i = Math.max(0, geometry.at(top())); i <= last; i++) {
      if (list.items().get(i) instanceof EntryRow row) {
        int occurrence = list.occurrence(i);
        int found =
            matches.now(row.entry()).map(entry -> next.indexOf(entry, occurrence)).orElse(-1);
        if (found >= 0) {
          return new Anchor(found, geometry.top(i) - top());
        }
      }
    }
    return reminderAnchor(next, last);
  }

  /** The same for a reminder, in a list without an entry in sight. */
  private Anchor reminderAnchor(AgendaList next, int last) {
    for (int i = Math.max(0, geometry.at(top())); i <= last; i++) {
      if (list.items().get(i) instanceof ListItem.ReminderRow row) {
        for (int k = 0; k < next.size(); k++) {
          if (next.items().get(k) instanceof ListItem.ReminderRow other
              && other.reminder().equals(row.reminder())) {
            return new Anchor(k, geometry.top(i) - top());
          }
        }
      }
    }
    return null;
  }

  private void listChanged() {
    AgendaList next = getSkinnable().listProperty().get();
    anchor = anchor(next, getSkinnable().matches());
    list = next;
    // Everything is computed again in the next layout.
    layout = null;
    typeAhead.reset();
    statusChanged();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
    getSkinnable().requestLayout();
  }

  private ListPreferences preferences() {
    return getSkinnable().preferencesProperty().get();
  }

  private void preferencesChanged() {
    shown.values().stream()
        .filter(EntryRowNode.class::isInstance)
        .map(EntryRowNode.class::cast)
        .forEach(node -> node.look(preferences().doneStyle()));
    getSkinnable().requestLayout();
  }

  private void statusChanged() {
    getChildren().remove(message);
    AgendaListView.Status status = getSkinnable().statusProperty().get();
    message =
        switch (status) {
          case FAILED -> message("list.failed.title", "list.failed.text");
          case LOADING ->
              list.size() == 0 ? new MessagePane(messages.text("list.loading"), "") : null;
          case READY ->
              list.size() == 0
                  ? new MessagePane(messages.text("list.empty.title"), getSkinnable().emptyText())
                  : null;
        };
    if (message != null) {
      getChildren().add(message);
    }
    viewport.setVisible(status != AgendaListView.Status.FAILED);
    getSkinnable().requestLayout();
  }

  private MessagePane message(String title, String text) {
    return new MessagePane(messages.text(title), messages.text(text));
  }

  private void selectionChanged() {
    int lead = getSkinnable().getSelection().lead();
    if (lead >= 0 && !getSkinnable().isSelectionMoving()) {
      bringIntoView(lead);
    }
    getSkinnable().requestLayout();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  private void bringIntoView(int index) {
    if (layout == null || index >= list.size()) {
      return;
    }
    int title = list.titleOf(index);
    double covered = title >= 0 ? heightOf(title) : 0;
    if (geometry.top(index) - covered < top()) {
      scrollTo(geometry.top(index) - covered);
    } else if (geometry.bottom(index) > top() + height) {
      scrollTo(geometry.bottom(index) - height);
    }
  }

  private void scrollTo(double top) {
    // Fractions are kept, as a trackpad sends less than a pixel at a time; top() rounds them.
    scrollBar.setValue(Math.clamp(top, 0, scrollBar.getMax()));
  }

  // --- Pointer ---------------------------------------------------------------

  private void pressed(MouseEvent event) {
    getSkinnable().requestFocus();
    menu.hide();
    if (!held.isEmpty()) {
      // Another button, while rows are dragged.
      return;
    }
    cancelDrag();
    if (event.getButton() != MouseButton.PRIMARY) {
      return;
    }
    EntryRowNode node = ancestor(event, EntryRowNode.class);
    if (node == null
        || ancestor(event, StateMark.class) != null
        || ancestor(event, Disclosure.class) != null) {
      return;
    }
    int index = indexOf(node);
    Selection selection = getSkinnable().getSelection();
    if (event.isShiftDown()) {
      getSkinnable().select(selection.extendTo(index, list));
    } else if (event.isShortcutDown()) {
      getSkinnable().select(selection.toggle(index));
    } else {
      // Several selected rows are dragged by any of them.
      boolean several =
          getSkinnable().rowDrag().isPresent() && selection.size() > 1 && selection.contains(index);
      if (!several) {
        getSkinnable().select(Selection.only(index));
      }
      if (getSkinnable().rowDrag().isPresent()) {
        press = new Press(index, node.row(), event.getSceneX(), event.getSceneY(), several);
      }
    }
  }

  private void dragged(MouseEvent event) {
    if (getSkinnable().rowDrag().isEmpty()) {
      return;
    }
    RowDrag drag = getSkinnable().rowDrag().get();
    if (press != null
        && Math.hypot(event.getSceneX() - press.x(), event.getSceneY() - press.y()) >= DRAG_START) {
      EntryRow row = press.row();
      press = null;
      if (drag.grab(row)) {
        List<EntryRow> selected = getSkinnable().selectedRows();
        // The list may have changed since the press.
        held = selected.contains(row) ? selected : List.of(row);
      }
    }
    if (!held.isEmpty()) {
      drag.move(held, event.getSceneX(), event.getSceneY(), event.isAltDown());
    }
  }

  private void released(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY) {
      return;
    }
    Press from = press;
    press = null;
    if (from != null
        && from.alone()
        && from.index() < list.size()
        && list.items().get(from.index()) == from.row()) {
      getSkinnable().select(Selection.only(from.index()));
    }
    if (!held.isEmpty()) {
      List<EntryRow> rows = held;
      held = List.of();
      RowDrag drag = getSkinnable().rowDrag().orElseThrow();
      drag.move(rows, event.getSceneX(), event.getSceneY(), event.isAltDown());
      drag.drop(rows);
    }
  }

  /** Forgets what is pressed, dragged or told of it. */
  private void cancelDrag() {
    press = null;
    held = List.of();
    getSkinnable().rowDrag().ifPresent(RowDrag::cancel);
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    TitleLine.ColumnLabel column = ancestor(event, TitleLine.ColumnLabel.class);
    if (column != null) {
      getSkinnable().emit(new RowIntent.Sort(column.block(), column.key()));
      return;
    }
    TitleLine.PeriodLabel period = ancestor(event, TitleLine.PeriodLabel.class);
    if (period != null) {
      menu.getItems()
          .setAll(
              PeriodMenu.items(
                  messages, Optional.of(period.title()), intent -> getSkinnable().emit(intent)));
      menu.show(period, Side.BOTTOM, 0, 0);
      return;
    }
    if (ancestor(event, TitleLine.class) instanceof TitleLine title
        && title.item() instanceof ListItem.ReminderTitle group) {
      if (group.fold() != ListItem.ReminderTitle.Fold.NONE) {
        fold(group.fold() == ListItem.ReminderTitle.Fold.CLOSED);
      }
      return;
    }
    EventLine shownEvent = ancestor(event, EventLine.class);
    if (shownEvent != null) {
      if (event.getClickCount() == 1) {
        getSkinnable().emit(new RowIntent.ShowEvent(shownEvent.item().event()), shownEvent);
      }
      return;
    }
    ReminderLine shownReminder = ancestor(event, ReminderLine.class);
    if (shownReminder != null) {
      if (event.getClickCount() == 1) {
        getSkinnable()
            .emit(new RowIntent.ShowReminder(shownReminder.item().reminder()), shownReminder);
      }
      return;
    }
    EntryRowNode node = ancestor(event, EntryRowNode.class);
    if (node == null || event.isShiftDown() || event.isShortcutDown()) {
      return;
    }
    DateLabel date = ancestor(event, DateLabel.class);
    if (ancestor(event, Disclosure.class) != null) {
      unfold(node.row(), isClosed(node.row()), event.isAltDown());
    } else if (ancestor(event, StateMark.class) != null) {
      getSkinnable().emit(new RowIntent.ToggleDone(List.of(node.row())));
    } else if (ancestor(event, KeywordBadge.class) instanceof KeywordBadge badge) {
      getSkinnable().emit(new RowIntent.ChooseState(node.row()), badge);
    } else if (date != null) {
      getSkinnable().emit(new RowIntent.ChangeDate(node.row(), date.kind()), date);
    } else if (event.getClickCount() == clicksToOpen()) {
      getSkinnable().emit(new RowIntent.Open(node.row()));
    }
  }

  /** In a hierarchy a click only selects: its rows are there to be moved and folded. */
  private int clicksToOpen() {
    return preferences().openWith() == ListPreferences.OpenWith.CLICK
            && getSkinnable().branches().isEmpty()
        ? 1
        : 2;
  }

  private void scrolled(ScrollEvent event) {
    if (event.getDeltaY() != 0 && scrollBar.isVisible()) {
      scrollTo(scrollBar.getValue() - event.getDeltaY());
      event.consume();
    }
  }

  private int indexOf(EntryRowNode node) {
    return shown.entrySet().stream()
        .filter(line -> line.getValue() == node)
        .mapToInt(Map.Entry::getKey)
        .findFirst()
        .orElseThrow();
  }

  /** JavaFX has already found the node under the pointer: it is what is looked for, or in it. */
  private static <T extends Node> T ancestor(MouseEvent event, Class<T> type) {
    Node node = event.getTarget() instanceof Node target ? target : null;
    while (node != null && !type.isInstance(node)) {
      node = node.getParent();
    }
    return type.cast(node);
  }

  /**
   * What to do with an entry is chosen on its row, which is selected first, as commands are for the
   * selection; with the keyboard, on the row where it is. The order of a list is chosen on a title,
   * or with the keyboard while no entry is selected.
   */
  private void menuRequested(ContextMenuEvent event) {
    if (!event.isKeyboardTrigger() && rowAt(event) instanceof EntryRowNode node) {
      double y = getSkinnable().sceneToLocal(event.getSceneX(), event.getSceneY()).getY();
      int row = geometry.at(top() + Math.max(0, y));
      if (!getSkinnable().getSelection().contains(row)) {
        getSkinnable().select(Selection.only(row));
      }
      getSkinnable().emit(new RowIntent.ShowMenu(node.row()), node);
      event.consume();
      return;
    }
    int lead = getSkinnable().getSelection().lead();
    if (event.isKeyboardTrigger() && list.isRow(lead)) {
      bringIntoView(lead);
      getSkinnable().layout();
      if (shown.get(lead) instanceof EntryRowNode node) {
        getSkinnable().emit(new RowIntent.ShowMenu(node.row()), node);
      }
      event.consume();
      return;
    }
    if (getSkinnable().branches().isPresent() || !getSkinnable().isSortable()) {
      return;
    }
    if (!event.isKeyboardTrigger() && !(titleAt(event) instanceof TitleLine)) {
      return;
    }
    int index = Math.max(0, lead);
    if (!event.isKeyboardTrigger()) {
      double y = getSkinnable().sceneToLocal(event.getSceneX(), event.getSceneY()).getY();
      index = geometry.at(top() + Math.max(0, y));
    }
    if (showOwnMenu(index, event.getScreenX(), event.getScreenY())) {
      event.consume();
    }
  }

  /** Opens the menu of the list itself, for the block of a line. Returns whether there is one. */
  private boolean showOwnMenu(int index, double screenX, double screenY) {
    if (list.size() > 0) {
      List<MenuItem> items =
          new ArrayList<>(
              PeriodMenu.items(
                  messages, list.blockAt(index), intent -> getSkinnable().emit(intent)));
      if (!items.isEmpty()) {
        items.add(new SeparatorMenuItem());
      }
      items.addAll(SortMenu.items(messages, list, index, intent -> getSkinnable().emit(intent)));
      menu.getItems().setAll(items);
      menu.show(getSkinnable(), screenX, screenY);
    }
    return list.size() > 0;
  }

  private static Node titleAt(ContextMenuEvent event) {
    return ancestorOf(event, TitleLine.class);
  }

  private static Node rowAt(ContextMenuEvent event) {
    return ancestorOf(event, EntryRowNode.class);
  }

  private static Node ancestorOf(ContextMenuEvent event, Class<? extends Node> type) {
    Node node = event.getTarget() instanceof Node target ? target : null;
    while (node != null && !type.isInstance(node)) {
      node = node.getParent();
    }
    return node;
  }

  // --- Keyboard --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    boolean holds = !held.isEmpty();
    if (event.getCode() == KeyCode.ESCAPE) {
      cancelDrag();
    }
    if (holds) {
      // The pointer holds rows, which stay selected.
      event.consume();
      return;
    }
    boolean ends = event.isShortcutDown();
    boolean extend = event.isShiftDown();
    int lead = getSkinnable().getSelection().lead();
    if (!ends && !extend && list.isRow(lead) && getSkinnable().branches().isPresent()) {
      EntryRow row = (EntryRow) list.items().get(lead);
      if (event.getCode() == KeyCode.LEFT) {
        fold(row, lead, event.isAltDown());
        event.consume();
        return;
      }
      if (event.getCode() == KeyCode.RIGHT) {
        if (isClosed(row) || event.isAltDown()) {
          unfold(row, true, event.isAltDown());
        } else if (isOpen(row)) {
          move(list.nextRow(lead + 1, 1), false);
        }
        event.consume();
        return;
      }
    }
    if (!extend && !event.isAltDown() && list.rows() == 0 && scrollOrFold(event.getCode(), ends)) {
      event.consume();
      return;
    }
    switch (event.getCode()) {
      case UP -> move(ends ? first() : lead < 0 ? last() : list.nextRow(lead - 1, -1), extend);
      case DOWN -> move(ends ? last() : list.nextRow(lead + 1, 1), extend);
      case HOME -> move(first(), extend);
      case END -> move(last(), extend);
      case PAGE_UP -> move(page(lead, -1), extend);
      case PAGE_DOWN -> move(page(lead, 1), extend);
      case ENTER -> {
        if (ends || !list.isRow(lead)) {
          return;
        }
        getSkinnable().emit(new RowIntent.Open((EntryRow) list.items().get(lead)));
      }
      case A -> {
        if (!ends) {
          return;
        }
        getSkinnable().select(getSkinnable().getSelection().all(list));
      }
      case F10, CONTEXT_MENU -> {
        // Without Alt, it is the menu of the selected entry.
        if (!event.isAltDown()
            || event.getCode() == KeyCode.F10 && !extend
            || getSkinnable().branches().isPresent()
            || !getSkinnable().isSortable()) {
          return;
        }
        Point2D corner = getSkinnable().localToScreen(0, 0);
        showOwnMenu(Math.max(0, lead), corner.getX(), corner.getY());
      }
      case ESCAPE -> {
        if (!typeAhead.isActive(System.nanoTime())) {
          return;
        }
        typeAhead.reset();
      }
      default -> {
        return;
      }
    }
    event.consume();
  }

  /** What the keys do where there is no row to go to. Returns whether the key is one of them. */
  private boolean scrollOrFold(KeyCode key, boolean ends) {
    double page = Math.max(heights == null ? 0 : heights.row(), height - heightOfTitles());
    switch (key) {
      case UP -> scrollTo(ends ? 0 : scrollBar.getValue() - scrollBar.getUnitIncrement());
      case DOWN ->
          scrollTo(ends ? scrollBar.getMax() : scrollBar.getValue() + scrollBar.getUnitIncrement());
      case HOME -> scrollTo(0);
      case END -> scrollTo(scrollBar.getMax());
      case PAGE_UP -> scrollTo(scrollBar.getValue() - page);
      case PAGE_DOWN -> scrollTo(scrollBar.getValue() + page);
      case LEFT, RIGHT -> {
        int title = list.foldingTitle();
        if (ends || title < 0) {
          return false;
        }
        bringIntoView(title);
        fold(key == KeyCode.RIGHT);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  private double heightOfTitles() {
    return heights == null ? 0 : heights.group();
  }

  private void fold(boolean open) {
    getSkinnable().emit(new RowIntent.FoldReminders(open));
  }

  private static boolean isClosed(EntryRow row) {
    return row.branch().filter(branch -> branch.state() == Branch.State.CLOSED).isPresent();
  }

  private static boolean isOpen(EntryRow row) {
    return row.branch().filter(branch -> branch.state() == Branch.State.OPEN).isPresent();
  }

  private void unfold(EntryRow row, boolean open, boolean subtree) {
    getSkinnable().branches().ifPresent(branches -> branches.unfold(row, open, subtree));
  }

  /** Folds an entry, or goes to the one around it if there is nothing to fold. */
  private void fold(EntryRow row, int index, boolean subtree) {
    if (isOpen(row)) {
      unfold(row, false, subtree);
      return;
    }
    row.entry()
        .parent()
        .ifPresent(parent -> {
          for (int i = index - 1; i >= 0; i--) {
            if (list.items().get(i) instanceof EntryRow above && above.entry() == parent) {
              move(i, false);
              return;
            }
          }
        });
  }

  /** Returns whether the character is one of those that fold. A word being typed may hold them. */
  private boolean foldTyped(String character) {
    int lead = getSkinnable().getSelection().lead();
    if (getSkinnable().branches().isEmpty()
        || !list.isRow(lead)
        || typeAhead.isActive(System.nanoTime())) {
      return false;
    }
    EntryRow row = (EntryRow) list.items().get(lead);
    switch (character) {
      case "+" -> unfold(row, true, false);
      case "-" -> unfold(row, false, false);
      case "*" -> unfold(row, true, true);
      default -> {
        return false;
      }
    }
    return true;
  }

  private void keyTyped(KeyEvent event) {
    String character = event.getCharacter();
    long now = System.nanoTime();
    if (event.isShortcutDown()
        || event.isControlDown()
        || event.isMetaDown()
        || character.isEmpty()
        || Character.isISOControl(character.charAt(0))
        || character.isBlank() && !typeAhead.isActive(now)) {
      return;
    }
    if (foldTyped(character)) {
      event.consume();
      return;
    }
    typeAhead
        .type(character, list, getSkinnable().getSelection().lead(), now)
        .ifPresent(index -> move(index, false));
    event.consume();
  }

  private int first() {
    return list.nextRow(0, 1);
  }

  private int last() {
    return list.nextRow(list.size() - 1, -1);
  }

  /** The row one viewport further, or the last one in that direction. */
  private int page(int lead, int direction) {
    if (lead < 0 || layout == null) {
      return direction > 0 ? first() : last();
    }
    double y = geometry.top(lead) + direction * Math.max(heights.row(), height - heights.group());
    int at = geometry.at(Math.clamp(y, 0, Math.max(0, geometry.height() - 1)));
    int found = list.nextRow(at, direction);
    return found >= 0 ? found : direction > 0 ? last() : first();
  }

  private void move(int index, boolean extend) {
    if (index >= 0) {
      Selection selection = getSkinnable().getSelection();
      getSkinnable().select(extend ? selection.extendTo(index, list) : Selection.only(index));
    }
  }

  // --- Screen readers --------------------------------------------------------

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> list.size();
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? shown.get(index) : null;
      case FOCUS_ITEM -> shown.get(getSkinnable().getSelection().lead());
      case SELECTED_ITEMS ->
          FXCollections.observableArrayList(
              shown.values().stream()
                  .filter(EntryRowNode.class::isInstance)
                  .filter(line ->
                      Boolean.TRUE.equals(
                          line.queryAccessibleAttribute(AccessibleAttribute.SELECTED)))
                  .toList());
      case MULTIPLE_SELECTION -> true;
      case VERTICAL_SCROLLBAR -> scrollBar;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  /** The rows adapt to any width; the sizes of the children say nothing about the list. */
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
    return 400;
  }

  @Override
  protected double computePrefHeight(
      double width, double top, double right, double bottom, double left) {
    return 300;
  }
}
