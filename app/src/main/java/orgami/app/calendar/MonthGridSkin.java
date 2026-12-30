package orgami.app.calendar;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.collections.FXCollections;
import javafx.event.Event;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.SkinBase;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import orgami.app.calendar.DayArrangement.Place;
import orgami.app.i18n.Messages;
import orgami.app.write.TimeBlock;

/**
 * Draws a {@link MonthGridView}: 42 cells that stay, each with as many chips as it has lines. The
 * number of nodes depends on the size and never on the number of entries.
 *
 * <p>Texts change as soon as a model comes, so that the CSS pass of the same pulse styles them.
 * Only another size changes the number of lines during the layout.
 */
final class MonthGridSkin extends SkinBase<MonthGridView> {
  /** How far the pointer goes with an entry before it is a drag, in pixels. */
  private static final double DRAG_START = 4;

  /** An entry under the pressed pointer, which is not dragged yet. */
  private record Press(GridItem item, LocalDate day, double x, double y) {}

  private final Messages messages;
  private final DateGestures gestures;
  private final List<Label> dayNames = new ArrayList<>();
  private final List<Label> weekNumbers = new ArrayList<>();
  private final List<MonthCell> cells = new ArrayList<>();
  private final ContextMenu menu = new ContextMenu();

  /** What is moved, where it goes. */
  private final List<EntryChip> ghosts = new ArrayList<>();

  /** Says why an entry stays, or where a key has taken it. */
  private final Label notice = label("grid-notice");

  private Press press;

  /** The chip that has the help of the notice. */
  private EntryChip explained;

  private MonthGridModel model = MonthGridModel.EMPTY;
  private MonthGeometry geometry = new MonthGeometry(0, 0, 1, 1);

  /** Lines for entries in each cell, the one of "+N" included. */
  private int lines = 1;

  /** The number of days and of chips and marks, for a screen reader. */
  private int count;

  MonthGridSkin(MonthGridView view) {
    super(view);
    messages = view.messages();
    gestures = view.gestures();
    notice.setWrapText(true);
    notice.setVisible(false);
    for (int i = 0; i < 7; i++) {
      dayNames.add(label("month-day-name"));
    }
    for (int i = 0; i < MonthGridModel.WEEKS; i++) {
      weekNumbers.add(label("week-number"));
    }
    for (int i = 0; i < 7 * MonthGridModel.WEEKS; i++) {
      cells.add(new MonthCell(messages));
    }
    getChildren().setAll(cells);
    getChildren().addAll(dayNames);
    getChildren().addAll(weekNumbers);
    getChildren().add(notice);

    registerChangeListener(view.modelProperty(), _ -> modelChanged());
    registerChangeListener(view.selectionProperty(), _ -> cursorChanged());
    registerChangeListener(view.focusedProperty(), _ -> focusChanged());
    registerChangeListener(gestures.noticeProperty(), _ -> gestureChanged());
    gestures.setOnChanged(this::gestureChanged);
    view.addEventHandler(MouseEvent.MOUSE_PRESSED, this::pressed);
    view.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    view.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    view.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
    view.addEventHandler(MouseEvent.MOUSE_RELEASED, this::released);
    view.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    view.addEventHandler(KeyEvent.KEY_RELEASED, this::keyReleased);
    modelChanged();
  }

  @Override
  public void dispose() {
    press = null;
    gestures.cancel();
    gestures.sendAway();
    gestures.setOnChanged(() -> {});
    super.dispose();
  }

  private static Label label(String styleClass) {
    Label label = new Label();
    label.getStyleClass().add(styleClass);
    label.setManaged(false);
    label.setMouseTransparent(true);
    return label;
  }

  // --- Drawing ---------------------------------------------------------------

  private void modelChanged() {
    model = getSkinnable().modelProperty().get();
    menu.hide();
    boolean shown = !model.days().isEmpty();
    cells.forEach(cell -> cell.setVisible(shown));
    dayNames.forEach(name -> name.setVisible(shown));
    weekNumbers.forEach(number -> number.setVisible(shown));
    if (shown) {
      for (int i = 0; i < cells.size(); i++) {
        cells.get(i).show(model.days().get(i), model);
      }
      for (int week = 0; week < weekNumbers.size(); week++) {
        int number = MonthGridModel.weekNumber(model.days().get(7 * week).date());
        weekNumbers.get(week).setText(Integer.toString(number));
        weekNumbers.get(week).setAccessibleText(messages.text("months.week", number));
      }
      fill(false);
    } else {
      count = 0;
    }
    getSkinnable().requestLayout();
  }

  private void fill(boolean styled) {
    count = 0;
    for (int i = 0; i < cells.size(); i++) {
      cells.get(i).fill(lines, i, count, styled);
      count += 1 + cells.get(i).stops();
    }
    markCursor();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  @Override
  protected void layoutChildren(double x, double y, double width, double height) {
    if (model.days().isEmpty()) {
      return;
    }
    double gutter = 0;
    for (Label number : weekNumbers) {
      gutter = Math.max(gutter, Math.ceil(number.prefWidth(-1)));
    }
    gutter += 12;
    double heading = Math.round(dayNames.getFirst().getFont().getSize() * 2.2);
    geometry =
        new MonthGeometry(
            x + gutter,
            y + heading,
            x + Math.max(gutter + 7, width),
            y + Math.max(heading, height));
    double lineHeight = getSkinnable().laneHeight();
    // Some rows are a pixel lower than others: the lines fit in the lowest one.
    double cellHeight = Math.floor((geometry.bottom() - geometry.top()) / MonthGridModel.WEEKS);
    int room =
        (int) Math.max(1, Math.floor((cellHeight - cells.getFirst().numberHeight()) / lineHeight));
    if (room != lines) {
      lines = room;
      fill(true);
      followMark();
    }
    placeDayNames(y, heading);
    for (int week = 0; week < weekNumbers.size(); week++) {
      Label number = weekNumbers.get(week);
      double numberWidth = Math.ceil(number.prefWidth(-1));
      number.resizeRelocate(
          geometry.left() - 6 - numberWidth,
          geometry.y(week) + 2,
          numberWidth,
          cells.getFirst().numberHeight() - 4);
    }
    for (int i = 0; i < cells.size(); i++) {
      double left = geometry.x(i % 7);
      double top = geometry.y(i / 7);
      cells.get(i).setLineHeight(lineHeight);
      cells
          .get(i)
          .resizeRelocate(left, top, geometry.x(i % 7 + 1) - left, geometry.y(i / 7 + 1) - top);
    }
    placeGhosts();
    placeNotice(x, y, width, height);
  }

  // --- What is moved ---------------------------------------------------------

  private void gestureChanged() {
    explain();
    getSkinnable().requestLayout();
  }

  /** Has entries of a list follow the pointer. */
  void bring(ComingEntries entries, double x, double y) {
    dayAt(x, y)
        .ifPresentOrElse(
            day -> gestures.bring(entries, new TimeBlock(day, Optional.empty())),
            gestures::sendAway);
  }

  /** What is moved stays on its line, over what is there on the other day. */
  private void placeGhosts() {
    cells.forEach(cell -> cell.markAway(gestures::isAway));
    int used = 0;
    for (DateGestures.Ghost ghost : gestures.ghosts()) {
      int index = model.indexOf(ghost.slot().start().toLocalDate());
      if (index < 0) {
        continue;
      }
      if (used == ghosts.size()) {
        EntryChip chip = new EntryChip(messages, true);
        chip.getStyleClass().add("chip-ghost");
        chip.setMouseTransparent(true);
        ghosts.add(chip);
        // The notice is over it.
        getChildren().add(getChildren().size() - 1, chip);
      }
      EntryChip chip = ghosts.get(used++);
      chip.show(ghost.shown(), ghost.place(), false, false);
      chip.markWriting(ghost.writing());
      chip.mark(cursor().item().filter(item -> item == ghost.origin()).isPresent(), -1);
      int line =
          cells.stream()
              .mapToInt(
                  cell -> cell.chipOf(ghost.origin()).isEmpty() ? 0 : cell.lineOf(ghost.origin()))
              .max()
              .orElse(0);
      cells.get(index).placeOver(chip, line);
      chip.setVisible(true);
      chip.applyCss();
    }
    ghosts.subList(used, ghosts.size()).forEach(chip -> chip.setVisible(false));
  }

  /** At the bottom, over the days: it takes no room from them, and nothing moves. */
  private void placeNotice(double x, double y, double width, double height) {
    String told = gestures.noticeProperty().get().text();
    notice.setText(told);
    notice.setVisible(!told.isEmpty());
    if (notice.isVisible()) {
      notice.applyCss();
      double most = Math.max(1, Math.min(width - 4, 40 * notice.getFont().getSize()));
      double noticeWidth = Math.min(most, Math.ceil(notice.prefWidth(-1)));
      double noticeHeight = Math.ceil(notice.prefHeight(noticeWidth));
      notice.resizeRelocate(
          x + Math.round((width - noticeWidth) / 2),
          y + Math.max(0, height - noticeHeight - 12),
          noticeWidth,
          noticeHeight);
    }
  }

  /** Has the chip of the cursor say what the notice says, or why it cannot be moved. */
  private void explain() {
    EntryChip chip = node().orElse(null) instanceof EntryChip shown ? shown : null;
    if (explained != null && explained != chip) {
      explained.setAccessibleHelp(null);
    }
    explained = chip;
    if (chip != null) {
      String told = gestures.noticeProperty().get().text();
      chip.setAccessibleHelp(told.isEmpty() ? gestures.obstacle(chip.item()).orElse(null) : told);
    }
  }

  /** The same form for all the days: the longest that fits everywhere. */
  private void placeDayNames(double y, double heading) {
    double room = Math.floor((geometry.right() - geometry.left()) / 7) - 6;
    for (String form : List.of("day.", "calendar.day.", "day.initial.")) {
      double widest = 0;
      for (int i = 0; i < 7; i++) {
        Label name = dayNames.get(i);
        name.setText(messages.text(form + model.days().get(i).date().getDayOfWeek().getValue()));
        widest = Math.max(widest, Math.ceil(name.prefWidth(-1)));
      }
      if (widest <= room) {
        break;
      }
    }
    for (int i = 0; i < 7; i++) {
      dayNames.get(i).resizeRelocate(geometry.x(i) + 6, y, Math.max(0, room), heading);
    }
  }

  /** Returns how many times a chip was given another text so far. */
  int bindings() {
    return cells.stream().mapToInt(MonthCell::bindings).sum();
  }

  // --- The cursor ------------------------------------------------------------

  private GridCursor cursor() {
    return getSkinnable().selectionProperty().get();
  }

  private void cursorChanged() {
    markCursor();
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
    getSkinnable().notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED_ITEMS);
  }

  private void markCursor() {
    GridCursor cursor = cursor();
    cells.forEach(cell -> cell.mark(cursor));
    explain();
  }

  /** There may be room now for what the "+N" of the cursor stood for. */
  private void followMark() {
    GridCursor cursor = cursor();
    if (cursor.more() && cell().filter(cell -> cell.isMore(line())).isEmpty()) {
      getSkinnable().follow(GridCursor.on(cursor.day().get(), cursor.item().get()));
    }
  }

  /** Returns the cell of the cursor. */
  private Optional<MonthCell> cell() {
    return cursor().day().map(model::indexOf).filter(index -> index >= 0).map(cells::get);
  }

  /** Returns the line of the cursor in its cell, -1 for the day itself. */
  private int line() {
    return cell().flatMap(cell -> cursor().item().map(cell::lineOf)).orElse(-1);
  }

  private void goToLine(int line) {
    MonthCell cell = cell().orElseThrow();
    getSkinnable()
        .moveTo(
            line < 0
                ? GridCursor.on(cell.day().date())
                : cell.cursorAt(Math.min(line, cell.stops() - 1)));
  }

  // --- Keyboard --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      boolean held = press != null || gestures.isHolding();
      press = null;
      gestures.cancel();
      if (gestures.clearNotice() || held) {
        event.consume();
        return;
      }
    }
    if (model.days().isEmpty()) {
      return;
    }
    if (event.isAltDown()) {
      moveByKey(event);
      return;
    }
    if (gestures.isHolding()) {
      // The pointer holds an entry, which stays selected.
      event.consume();
      return;
    }
    if (!event.getCode().isModifierKey()) {
      gestures.clearNotice();
    }
    if (goes(event)) {
      event.consume();
    }
  }

  /** Several steps are one change, which is made when Alt is released. */
  private void moveByKey(KeyEvent event) {
    int step =
        switch (event.getCode()) {
          case LEFT -> -1;
          case RIGHT -> 1;
          case UP -> -7;
          case DOWN -> 7;
          default -> 0;
        };
    GridCursor cursor = cursor();
    if (step == 0
        || event.isShiftDown()
        || event.isShortcutDown()
        || event.isControlDown()
        || event.isMetaDown()
        || !gestures.isEnabled()
        || cursor.more()
        || cursor.item().isEmpty()) {
      return;
    }
    event.consume();
    if (!gestures.isHoldingWithKeys()
        && (gestures.isHolding() || !take(cursor.item().get(), cursor.day().orElseThrow(), true))) {
      return;
    }
    gestures.stepDays(step);
  }

  private boolean take(GridItem item, LocalDate day, boolean keys) {
    Place place = item.isDeadline() ? Place.DEADLINES : Place.ALL_DAY;
    return gestures.take(item, place, day, DateGestures.Part.WHOLE, keys);
  }

  private void keyReleased(KeyEvent event) {
    if (event.getCode() == KeyCode.ALT && gestures.isHoldingWithKeys()) {
      gestures.drop();
    }
  }

  /** The release of Alt goes elsewhere now: what the keyboard holds would stay held. */
  private void focusChanged() {
    if (!getSkinnable().isFocused() && gestures.isHoldingWithKeys()) {
      gestures.cancel();
      gestures.clearNotice();
    }
  }

  /** Returns whether the key has an effect. */
  private boolean goes(KeyEvent event) {
    MonthGridView view = getSkinnable();
    if (event.isShortcutDown()) {
      switch (event.getCode()) {
        case HOME -> view.moveTo(model.month().atDay(1));
        case END -> view.moveTo(model.month().atEndOfMonth());
        default -> {
          return false;
        }
      }
      return true;
    }
    Optional<LocalDate> from = view.from();
    int line = line();
    switch (event.getCode()) {
      case LEFT, RIGHT, UP, DOWN, HOME, END, PAGE_UP, PAGE_DOWN -> {
        if (from.isEmpty()) {
          view.moveTo(firstDay());
          return true;
        }
      }
      default -> {}
    }
    switch (event.getCode()) {
      case LEFT -> view.moveTo(from.get().minusDays(1));
      case RIGHT -> view.moveTo(from.get().plusDays(1));
      case UP -> {
        if (line >= 0) {
          goToLine(line - 1);
        } else {
          view.moveTo(from.get().minusWeeks(1));
        }
      }
      case DOWN -> {
        if (line >= 0) {
          goToLine(line + 1);
        } else {
          view.moveTo(from.get().plusWeeks(1));
        }
      }
      case HOME -> view.moveTo(from.get().minusDays(column(from.get())));
      case END -> view.moveTo(from.get().plusDays(6 - column(from.get())));
      case PAGE_UP -> view.askFor(from.get().minusMonths(1));
      case PAGE_DOWN -> view.askFor(from.get().plusMonths(1));
      case ENTER -> {
        if (line >= 0) {
          open(cell().orElseThrow(), line);
        } else if (cell().filter(cell -> cell.stops() > 0).isPresent()) {
          goToLine(0);
        } else {
          return false;
        }
      }
      case ESCAPE -> {
        if (line < 0) {
          return false;
        }
        goToLine(-1);
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  /** The day at which the keyboard starts: today if it is in the month. */
  private LocalDate firstDay() {
    return model.isInMonth(model.today()) ? model.today() : model.month().atDay(1);
  }

  /** Returns the place of a day in its week, also for one that is not shown. */
  private int column(LocalDate day) {
    return Math.floorMod(day.toEpochDay() - model.days().getFirst().date().toEpochDay(), 7);
  }

  // --- Pointer ---------------------------------------------------------------

  private void pressed(MouseEvent event) {
    getSkinnable().requestFocus();
    menu.hide();
    if (gestures.isHolding() && !gestures.isHoldingWithKeys()) {
      // Another button, while an entry is dragged.
      return;
    }
    gestures.cancel();
    gestures.clearNotice();
    press = null;
    MonthCell cell = ancestor(event, MonthCell.class);
    // The names of the days and the numbers of the weeks belong to no day.
    if (event.getButton() != MouseButton.PRIMARY || cell == null) {
      return;
    }
    EntryChip chip = ancestor(event, EntryChip.class);
    MoreMark mark = ancestor(event, MoreMark.class);
    getSkinnable()
        .moveTo(
            chip != null
                ? GridCursor.on(cell.day().date(), chip.item())
                : mark != null
                    ? cell.cursorAt(cell.stops() - 1)
                    : GridCursor.on(cell.day().date()));
    if (chip != null) {
      press = new Press(chip.item(), cell.day().date(), event.getX(), event.getY());
    }
  }

  private void dragged(MouseEvent event) {
    if (press != null
        && Math.hypot(event.getX() - press.x(), event.getY() - press.y()) >= DRAG_START) {
      Press from = press;
      press = null;
      take(from.item(), from.day(), false);
    }
    if (gestures.isHolding() && !gestures.isHoldingWithKeys()) {
      dayAt(event.getX(), event.getY())
          .ifPresentOrElse(day -> gestures.drag(day, 0, false), gestures::dragHome);
    }
  }

  private void released(MouseEvent event) {
    if (event.getButton() == MouseButton.PRIMARY) {
      press = null;
      if (!gestures.isHoldingWithKeys()) {
        gestures.drop();
      }
    }
  }

  /**
   * What to do with an entry is chosen on its chip, which is selected first, or on the selected.
   */
  private void menuRequested(ContextMenuEvent event) {
    if (gestures.isHolding()) {
      return;
    }
    if (!event.isKeyboardTrigger()) {
      EntryChip chip = ancestor(event, EntryChip.class);
      if (chip == null) {
        return;
      }
      getSkinnable()
          .moveTo(GridCursor.on(ancestor(event, MonthCell.class).day().date(), chip.item()));
    }
    GridCursor cursor = getSkinnable().selectionProperty().get();
    if (!cursor.more() && cursor.item().isPresent()) {
      getSkinnable().emit(cursor.item().get().menu());
      event.consume();
    }
  }

  private void clicked(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) {
      return;
    }
    EntryChip chip = ancestor(event, EntryChip.class);
    if (chip != null && event.getClickCount() == chip.item().clicks()) {
      getSkinnable().emit(chip.item().open());
    } else if (ancestor(event, MoreMark.class) != null) {
      showAll(ancestor(event, MonthCell.class));
    } else if (chip == null
        && event.getClickCount() == 2
        && ancestor(event, MonthCell.class) instanceof MonthCell cell) {
      getSkinnable().create(cell.day().date());
    }
  }

  /** JavaFX has already found the node under the pointer: it is what is looked for, or in it. */
  private static <T extends Node> T ancestor(Event event, Class<T> type) {
    Node node = event.getTarget() instanceof Node target ? target : null;
    while (node != null && !type.isInstance(node)) {
      node = node.getParent();
    }
    return type.cast(node);
  }

  Optional<LocalDate> dayAt(double x, double y) {
    boolean inside =
        x >= geometry.left()
            && x < geometry.right()
            && y >= geometry.top()
            && y < geometry.bottom();
    return inside && !model.days().isEmpty()
        ? Optional.of(model.days().get(geometry.dayAt(x, y)).date())
        : Optional.empty();
  }

  // --- What the user asks for ------------------------------------------------

  private void open(MonthCell cell, int line) {
    if (cell.isMore(line)) {
      showAll(cell);
    } else {
      getSkinnable().emit(cursor().item().orElseThrow().open());
    }
  }

  /** Lists every entry of a day, those that have a chip too; the one chosen is opened. */
  private void showAll(MonthCell cell) {
    LocalDate day = cell.day().date();
    menu.getItems()
        .setAll(
            EntryMenu.lines(
                cell.day().items(),
                messages,
                item -> {
                  getSkinnable().moveTo(GridCursor.on(day, item));
                  getSkinnable().emit(item.open());
                }));
    menu.show(cell.nodeAt(cell.stops() - 1), Side.BOTTOM, 0, 0);
  }

  // --- Screen readers --------------------------------------------------------

  private Optional<Node> node() {
    return cell().map(cell -> cell.nodeAt(line()));
  }

  private Node nodeAt(int position) {
    int first = 0;
    for (MonthCell cell : model.days().isEmpty() ? List.<MonthCell>of() : cells) {
      if (position <= first + cell.stops()) {
        return position < first ? null : cell.nodeAt(position - first - 1);
      }
      first += 1 + cell.stops();
    }
    return null;
  }

  @Override
  protected Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case ITEM_COUNT -> count;
      case ITEM_AT_INDEX -> parameters[0] instanceof Integer index ? nodeAt(index) : null;
      case FOCUS_ITEM -> node().orElse(null);
      case SELECTED_ITEMS -> FXCollections.observableArrayList(node().stream().toList());
      case MULTIPLE_SELECTION -> false;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  // --- Sizes -----------------------------------------------------------------

  /** The weeks adapt to any size; those of the children say nothing about the grid. */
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
    return 700;
  }

  @Override
  protected double computePrefHeight(double w, double t, double right, double bottom, double left) {
    return 500;
  }
}
