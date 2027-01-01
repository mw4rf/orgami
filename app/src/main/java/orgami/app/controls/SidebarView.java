package orgami.app.controls;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import orgami.app.i18n.Messages;
import orgami.app.model.CalendarLines;
import orgami.app.model.KeptPlaces;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarItem.BadFolder;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarItem.NoteFolder;
import orgami.app.model.SidebarItem.OrgFile;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarItem.Tag;
import orgami.app.model.SidebarModel;
import orgami.app.model.SidebarModel.Row;
import orgami.app.model.TagFilter.Step;
import orgami.app.theme.Icon;

/**
 * The left pane: the month, then the groups of the views, the files, the notes and so on. It shows
 * a {@link SidebarModel}, remembers which groups are closed, and hands what the user chooses to an
 * action; it does not decide what is marked as chosen.
 *
 * <p>Keys in the list: arrows, Home and End move; Left and Right close and open a group; Enter and
 * the space bar choose; the key of the menu opens that of the line.
 *
 * <p>With {@link #setLineDrag}, lines can be dragged onto others with the pointer; what is dragged
 * from elsewhere is told with {@link #bring}. Escape gives a line up.
 */
public final class SidebarView extends VBox {
  private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen");
  private static final PseudoClass LEFT_OUT = PseudoClass.getPseudoClass("left-out");
  private static final PseudoClass SECTION = PseudoClass.getPseudoClass("section");
  private static final PseudoClass PROBLEM = PseudoClass.getPseudoClass("problem");

  /** The box of a calendar that cannot be changed. */
  private static final PseudoClass FIXED = PseudoClass.getPseudoClass("fixed");

  private static final PseudoClass ACCOUNT = PseudoClass.getPseudoClass("account");

  /** A line that does something, and goes nowhere. */
  private static final PseudoClass ACTION = PseudoClass.getPseudoClass("action");

  private final Messages messages;

  /** Null in a view that has the notes only. */
  private final MiniMonth month;

  private final ListView<Row> list = new ListView<>();
  private final ReadOnlyObjectWrapper<Set<String>> toggled =
      new ReadOnlyObjectWrapper<>(this, "toggled", Set.of());
  private Consumer<Key> onChoose = key -> {};
  private BiConsumer<String, Step> onStep = (name, step) -> {};
  private Function<Key, Optional<ContextMenu>> menu = key -> Optional.empty();
  private Optional<ContextMenu> openMenu = Optional.empty();
  private SidebarModel model = SidebarModel.EMPTY;

  /**
   * The groups that are closed among what was found by a name, which are all open at first; null
   * while everything is shown.
   */
  private Set<String> closedAmongFound;

  private Set<Key> chosen = Set.of();
  private Set<String> leftOut = Set.of();

  /** The files with news. */
  private Set<Path> news = Set.of();

  /** What the boxes of the other calendars show. */
  private CalendarLines calendars = CalendarLines.NONE;

  private final ReadOnlyObjectWrapper<Optional<Key>> current =
      new ReadOnlyObjectWrapper<>(this, "current", Optional.empty());

  /** The line that the cursor was on when it went out of sight; null if there is none. */
  private Key lost;

  /** What the last move has made of the lines. */
  private UnaryOperator<Key> renamed = UnaryOperator.identity();

  private Map<KeyCombination, Consumer<Key>> shortcuts = Map.of();

  /** The name that is typed in a line; null if none is. */
  private Rename rename;

  /** Where the button of the mouse went down; null if it was on no line. */
  private Press pressed;

  /**
   * @param arrow whether it was on what opens and closes the line
   * @param step what the keys that were held then ask of a tag
   */
  private record Press(Key key, boolean arrow, Step step) {}

  private final Label problem = new Label();
  private final SidebarDragging dragging = new SidebarDragging(list, this::toggle);

  /**
   * @param toggled the groups that are not as they are at first
   */
  public SidebarView(Messages messages, MiniMonth month, Set<String> toggled) {
    this(messages, month, toggled, messages.text("sidebar.name"));
  }

  /**
   * Makes the lines without a month, for a page that has a part of the sidebar.
   *
   * @param name what a screen reader calls them
   */
  public static SidebarView withoutMonth(Messages messages, String name) {
    return new SidebarView(messages, null, Set.of(), name);
  }

  private SidebarView(Messages messages, MiniMonth month, Set<String> toggled, String title) {
    this.messages = messages;
    this.month = month;
    this.toggled.set(Set.copyOf(toggled));
    getStyleClass().add("sidebar");
    list.getStyleClass().add("sidebar-list");
    list.setAccessibleText(title);
    list.setCellFactory(_ -> new Cell());
    list.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    list.addEventFilter(MouseEvent.MOUSE_PRESSED, this::mousePressed);
    list.addEventHandler(MouseEvent.MOUSE_CLICKED, this::clicked);
    list.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    list.setMinHeight(0);
    ListFocusRing.on(list);
    problem.getStyleClass().add("sidebar-problem");
    problem.setWrapText(true);
    problem.setManaged(false);
    problem.setVisible(false);
    StackPane lines = new StackPane(list, problem);
    lines.setMinHeight(0);
    VBox.setVgrow(lines, Priority.ALWAYS);
    if (month != null) {
      getChildren().add(month);
    }
    getChildren().add(lines);
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, row) -> {
          if (row != null) {
            lost = null;
          }
          current.set(Optional.ofNullable(row).map(Row::key));
        });
  }

  public MiniMonth month() {
    return month;
  }

  public void setOnChoose(Consumer<Key> action) {
    onChoose = action;
  }

  /** Sets what a click on a tag does, which depends on the keys that are held. */
  public void setOnTag(BiConsumer<String, Step> action) {
    onStep = action;
  }

  /** Sets what makes the menu of a line, if it has one. */
  public void setMenu(Function<Key, Optional<ContextMenu>> value) {
    menu = value;
  }

  /** The line that the cursor is on. */
  public ReadOnlyObjectProperty<Optional<Key>> currentProperty() {
    return current.getReadOnlyProperty();
  }

  /** Whether the lines have the keyboard, or the name that is typed in one of them. */
  public ReadOnlyBooleanProperty focusWithinLinesProperty() {
    return list.focusWithinProperty();
  }

  /** Sets what keys do to the line that the cursor is on, besides those of the list. */
  public void setShortcuts(Map<KeyCombination, Consumer<Key>> value) {
    shortcuts = Map.copyOf(value);
  }

  /** The identifiers of the groups that the user has closed or opened, to remember. */
  public ReadOnlyObjectProperty<Set<String>> toggledProperty() {
    return toggled.getReadOnlyProperty();
  }

  /** Has the same groups open and closed as another view of them. */
  public void setToggled(Set<String> value) {
    if (!value.equals(toggled.get())) {
      toggled.set(Set.copyOf(value));
      showRows();
    }
  }

  public void show(SidebarModel value) {
    model = value;
    closedAmongFound = null;
    showRows();
  }

  /** Shows what was found by a name. What the user closes there is not remembered. */
  public void showFound(SidebarModel value) {
    model = value;
    closedAmongFound = closedAmongFound == null ? Set.of() : closedAmongFound;
    showRows();
  }

  private Set<String> toggledNow() {
    return closedAmongFound == null ? toggled.get() : closedAmongFound;
  }

  private void setToggledNow(Set<String> value) {
    if (closedAmongFound == null) {
      toggled.set(Set.copyOf(value));
    } else {
      closedAmongFound = Set.copyOf(value);
    }
  }

  /** Gives the keyboard to the lines, with the cursor on the first one if it is on none. */
  public void focusLines() {
    if (list.getSelectionModel().isEmpty() && !list.getItems().isEmpty()) {
      list.getSelectionModel().select(0);
    }
    list.requestFocus();
  }

  /** Puts the cursor on a line and brings it in sight; false if no open group has it. */
  public boolean goTo(Key key) {
    if (!select(key)) {
      return false;
    }
    int index = list.getSelectionModel().getSelectedIndex();
    if (!(list.lookup(".virtual-flow") instanceof VirtualFlow<?> flow)
        || flow.getFirstVisibleCell() == null
        || index <= flow.getFirstVisibleCell().getIndex()
        || index >= flow.getLastVisibleCell().getIndex()) {
      list.scrollTo(Math.max(0, index - 1));
    }
    return true;
  }

  /**
   * Marks what the content shows: its view, day or file, and the filters.
   *
   * @param without the tags that the filter leaves out
   */
  public void mark(Set<Key> keys, Set<String> without) {
    chosen = Set.copyOf(keys);
    leftOut = Set.copyOf(without);
    list.refresh();
    if (rename != null) {
      rename.goOn();
    }
  }

  /**
   * Marks the files that another machine changed, and the closed folders that such a file is in.
   */
  public void setNews(Set<Path> files) {
    if (!files.equals(news)) {
      news = Set.copyOf(files);
      list.refresh();
    }
  }

  /**
   * Sets what the boxes of the other calendars show; their lines are in the model, which is to be
   * {@link #show shown} after it if they are others.
   */
  public void setCalendars(CalendarLines value) {
    if (!value.equals(calendars)) {
      calendars = value;
      list.refresh();
    }
  }

  private boolean hasNews(Row row) {
    return switch (row.key()) {
      case SidebarItem.Note(Path path) -> news.contains(path);
      case OrgFile(Path path, _) -> news.contains(path);
      case SidebarItem.Pinned(KeptPlaces.Place place) -> news.contains(place.file());
      case SidebarItem.Recent(KeptPlaces.Place place) -> news.contains(place.file());
      case NoteFolder(Path path) -> isOver(row, path);
      case SidebarItem.Directory(Path path) -> isOver(row, path);
      default -> false;
    };
  }

  private boolean isOver(Row row, Path folder) {
    return !row.open() && news.stream().anyMatch(file -> file.startsWith(folder));
  }

  /** A tag is chosen wherever it is. */
  private boolean isChosen(Row row) {
    return chosen.contains(row.key() instanceof Tag(String name, _) ? new Tag(name) : row.key());
  }

  private boolean isLeftOut(Row row) {
    return row.key() instanceof Tag(String name, _) && leftOut.contains(name);
  }

  /** Returns the lines in the list, those that are scrolled away included. */
  public List<Row> rows() {
    return List.copyOf(list.getItems());
  }

  // --- What is dragged over the lines ----------------------------------------

  /** Sets what the lines that can be dragged do over the others; nothing for one that stays. */
  public void setLineDrag(Function<Key, Optional<LineDrag>> source) {
    dragging.setSource(source);
  }

  /** Changes how long the pointer rests on a closed line, with something, before it opens. */
  public void setOpeningDelay(Duration delay) {
    dragging.setOpeningDelay(delay);
  }

  /** Something from elsewhere is at a place of the scene now, over the lines or not. */
  public void bring(LineDrag what, double sceneX, double sceneY) {
    dragging.bring(what, sceneX, sceneY);
  }

  /** The user lets go of it where it is, after the last {@link #bring}. */
  public void letGo() {
    dragging.letGo();
  }

  /** It is given up. */
  public void sendAway() {
    dragging.sendAway();
  }

  /** Follows a file or a folder that has another path: its line stays that of the cursor. */
  public void moved(UnaryOperator<Path> move) {
    renamed = key -> moved(key, move);
    toggled.set(
        toggled.get().stream()
            .map(id -> moved(id, "directory:", move))
            .map(id -> moved(id, "notes:", move))
            .collect(Collectors.toUnmodifiableSet()));
  }

  private static String moved(String id, String kind, UnaryOperator<Path> move) {
    return id.startsWith(kind) ? kind + move.apply(Path.of(id.substring(kind.length()))) : id;
  }

  private static Key moved(Key key, UnaryOperator<Path> move) {
    return switch (key) {
      case OrgFile(Path path, boolean writable) -> new OrgFile(move.apply(path), writable);
      case SidebarItem.Note(Path path) -> new SidebarItem.Note(move.apply(path));
      case NoteFolder(Path path) -> new NoteFolder(move.apply(path));
      case SidebarItem.Directory(Path path) -> new SidebarItem.Directory(move.apply(path));
      case SidebarItem.Pinned(KeptPlaces.Place place) ->
          new SidebarItem.Pinned(new KeptPlaces.Place(move.apply(place.file()), place.opening()));
      case SidebarItem.Recent(KeptPlaces.Place place) ->
          new SidebarItem.Recent(new KeptPlaces.Place(move.apply(place.file()), place.opening()));
      default -> key;
    };
  }

  /** Opens the groups that a line is in; returns whether the sidebar has it. */
  private boolean open(List<SidebarItem> items, Key key) {
    for (SidebarItem item : items) {
      if (item.key().equals(key)) {
        return true;
      }
      if (open(item.children(), key)) {
        String id = item.key().id();
        if (item.openAtFirst() == toggledNow().contains(id)) {
          Set<String> changed = new HashSet<>(toggledNow());
          if (!changed.remove(id)) {
            changed.add(id);
          }
          setToggledNow(changed);
        }
        return true;
      }
    }
    return false;
  }

  /** Puts the cursor on a line, if it is there. */
  private boolean select(Key key) {
    for (int i = 0; i < list.getItems().size(); i++) {
      if (list.getItems().get(i).key().equals(key)) {
        list.getSelectionModel().select(i);
        return true;
      }
    }
    return false;
  }

  private void showRows() {
    List<Row> rows = model.rows(toggledNow());
    if (rows.equals(list.getItems())) {
      return;
    }
    Row selected = list.getSelectionModel().getSelectedItem();
    Key cursor = selected == null ? lost : selected.key();
    // One by one, so that the lines that stay are not made again and the list does not scroll.
    int same = 0;
    int shorter = Math.min(rows.size(), list.getItems().size());
    while (same < shorter && rows.get(same).equals(list.getItems().get(same))) {
      same++;
    }
    int end = 0;
    while (end < shorter - same
        && rows.get(rows.size() - 1 - end)
            .equals(list.getItems().get(list.getItems().size() - 1 - end))) {
      end++;
    }
    list.getItems().remove(same, list.getItems().size() - end);
    list.getItems().addAll(same, rows.subList(same, rows.size() - end));
    list.getSelectionModel().clearSelection();
    if (cursor != null && !select(cursor)) {
      Key now = renamed.apply(cursor);
      if (!select(now)) {
        // The line may come back in a moment, under its other name.
        lost = cursor;
        if (!now.equals(cursor) && open(model.sections(), now)) {
          showRows();
          return;
        }
      }
    }
    if (rename != null) {
      if (rows.stream().noneMatch(row -> row.key().equals(rename.key))) {
        rename.leave();
      } else {
        rename.goOn();
      }
    }
    dragging.linesChanged();
  }

  // --- A name that is typed in its line --------------------------------------

  /**
   * Has the name of a file or a folder typed in its line. Enter wants the name, Escape leaves, and
   * so does going elsewhere.
   *
   * @param stem how much of the name is selected at first
   * @param onName receives each name that the user wants
   * @return whether the line is there
   */
  public boolean rename(Key key, String name, int stem, BiConsumer<String, Naming> onName) {
    if (list.getItems().stream().noneMatch(row -> row.key().equals(key))) {
      return false;
    }
    if (rename != null) {
      rename.leave();
    }
    select(key);
    rename = new Rename(key, name, onName);
    bringInSight(list.getSelectionModel().getSelectedItem());
    list.refresh();
    list.layout();
    rename.start(stem);
    return true;
  }

  /** The field of the name that is typed in a line; empty if none is. */
  public Optional<TextField> renaming() {
    return Optional.ofNullable(rename).map(typed -> typed.field);
  }

  /** What is said under it. */
  public String renamingProblem() {
    return problem.isVisible() ? problem.getText() : "";
  }

  private final class Rename implements Naming {
    private final Key key;
    private final TextField field = new SpokenField();

    Rename(Key key, String name, BiConsumer<String, Naming> onName) {
      this.key = key;
      field.setText(name);
      field.getStyleClass().add("sidebar-field");
      field.setAccessibleText(messages.text("files.name"));
      field.setMinWidth(0);
      HBox.setHgrow(field, Priority.ALWAYS);
      field.textProperty().addListener((_, _, _) -> say(""));
      field.addEventFilter(
          KeyEvent.KEY_PRESSED,
          event -> {
            if (event.getCode() == KeyCode.ENTER) {
              event.consume();
              onName.accept(field.getText(), this);
            } else if (event.getCode() == KeyCode.ESCAPE) {
              event.consume();
              done();
            }
          });
      field
          .focusedProperty()
          .addListener((_, _, focused) -> {
            if (!focused) {
              // A line that is made again takes the focus away for a moment.
              Platform.runLater(() -> {
                if (rename == this && !field.isFocused() && isWindowFocused()) {
                  leave();
                }
              });
            }
          });
    }

    private boolean isWindowFocused() {
      return getScene() == null || getScene().getWindow().isFocused();
    }

    void start(int stem) {
      field.requestFocus();
      field.selectRange(0, stem);
    }

    /** The line may have another node now. */
    void goOn() {
      list.layout();
      if (!field.isFocused()) {
        int caret = field.getCaretPosition();
        field.requestFocus();
        field.positionCaret(caret);
      }
    }

    @Override
    public void refuse(String reason) {
      if (rename == this) {
        say(reason);
        field.requestFocus();
      }
    }

    @Override
    public void done() {
      if (rename == this) {
        boolean focused = field.isFocused();
        leave();
        if (focused) {
          list.requestFocus();
        }
      }
    }

    private void leave() {
      if (rename == this) {
        say("");
        rename = null;
        list.refresh();
      }
    }

    /** The lines have one height: what is wrong is said over the line below. */
    private void say(String text) {
      field.setAccessibleHelp(text);
      problem.setText(text);
      problem.setVisible(!text.isEmpty() && field.getScene() != null);
      if (problem.isVisible()) {
        problem.applyCss();
        double width = list.getWidth();
        double height = problem.prefHeight(width);
        Bounds line = list.sceneToLocal(field.localToScene(field.getLayoutBounds()));
        double below = line.getMaxY() + 2;
        double top =
            below + height > list.getHeight() ? Math.max(0, line.getMinY() - height - 2) : below;
        problem.resizeRelocate(0, top, width, height);
      }
    }
  }

  private void mousePressed(MouseEvent event) {
    pressed = event.getButton() == MouseButton.PRIMARY ? pressAt(event).orElse(null) : null;
    dragging.pressed(
        rename == null ? Optional.ofNullable(pressed).map(Press::key) : Optional.empty(), event);
  }

  /**
   * Chooses the line on which the button went down. The files may have been read again since then:
   * the list has then given its cells to other lines, and lines may have come above this one.
   */
  private void clicked(MouseEvent event) {
    Press press = pressed;
    if (event.getButton() != MouseButton.PRIMARY || press == null) {
      return;
    }
    pressed = null;
    if (dragging.wasDrag()) {
      return;
    }
    if (!event.isStillSincePress()
        && !pressAt(event).map(Press::key).equals(Optional.of(press.key()))) {
      return;
    }
    line(press.key())
        .or(() -> line(renamed.apply(press.key())))
        .ifPresent(row -> {
          // The rest of the line of a group of tags chooses the group.
          if (press.arrow() && row.expandable()) {
            toggle(row);
          } else {
            choose(row, press.step());
          }
          if (row.key() instanceof Tag) {
            // The list takes the cursor away from a line that is clicked again with a key.
            select(row.key());
          }
        });
  }

  private static Step step(MouseEvent event) {
    return event.isShortcutDown() ? Step.ADD : event.isAltDown() ? Step.LEAVE_OUT : Step.ALONE;
  }

  private Optional<Row> line(Key key) {
    return list.getItems().stream()
        .filter(row -> row.key().equals(key))
        .findFirst()
        // A tag may be in other groups now; it is the same one wherever it is.
        .or(() ->
            list.getItems().stream()
                .filter(row ->
                    key instanceof Tag(String name, _)
                        && row.key() instanceof Tag(String other, _)
                        && name.equals(other))
                .findFirst());
  }

  /** The line under the pointer; none on what does something else in a line. */
  private Optional<Press> pressAt(MouseEvent event) {
    for (Node node = event.getPickResult().getIntersectedNode();
        node != null && node != list;
        node = node.getParent()) {
      if (node instanceof TextField || node.getStyleClass().contains("sidebar-order")) {
        return Optional.empty();
      }
      if (node instanceof Cell cell) {
        return Optional.ofNullable(cell.getItem())
            .map(row -> new Press(row.key(), cell.isArrowAt(event.getSceneX()), step(event)));
      }
    }
    return Optional.empty();
  }

  private void toggle(Row row) {
    Set<String> changed = new HashSet<>(toggledNow());
    if (!changed.remove(row.key().id())) {
      changed.add(row.key().id());
    }
    setToggledNow(changed);
    showRows();
  }

  private void choose(Row row, Step step) {
    if (row.key() instanceof Tag(String name, _)) {
      onStep.accept(name, step);
    } else if (row.expandable()) {
      toggle(row);
    } else {
      onChoose.accept(row.key());
    }
  }

  private void keyPressed(KeyEvent event) {
    Row row = list.getSelectionModel().getSelectedItem();
    if (rename != null) {
      return;
    }
    if (dragging.holds()) {
      // The pointer holds a line.
      if (event.getCode() == KeyCode.ESCAPE) {
        dragging.cancel();
      }
      event.consume();
      return;
    }
    if (row != null) {
      for (Map.Entry<KeyCombination, Consumer<Key>> shortcut : shortcuts.entrySet()) {
        if (shortcut.getKey().match(event)) {
          event.consume();
          shortcut.getValue().accept(row.key());
          return;
        }
      }
    }
    if (row == null || event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    switch (event.getCode()) {
      case LEFT -> {
        if (row.open()) {
          toggle(row);
        } else {
          selectParent(row);
        }
      }
      case RIGHT -> {
        if (row.expandable() && !row.open()) {
          toggle(row);
        }
      }
      case ENTER, SPACE -> choose(row, Step.ALONE);
      default -> {
        return;
      }
    }
    event.consume();
  }

  /** Asked with the keys: the menu is that of the line that the cursor is on. */
  private void menuRequested(ContextMenuEvent event) {
    Row row = list.getSelectionModel().getSelectedItem();
    if (!event.isKeyboardTrigger() || row == null) {
      return;
    }
    bringInSight(row).ifPresent(cell -> showMenu(row, cell));
    event.consume();
  }

  /**
   * Scrolls to a line and returns its node. At some heights of the list, {@code scrollTo} stops one
   * line before the last one, however often it is asked: the list then goes on by pixels.
   */
  private Optional<Node> bringInSight(Row row) {
    list.scrollTo(row);
    list.layout();
    return node(row)
        .or(() -> {
          if (list.lookup(".virtual-flow") instanceof VirtualFlow<?> flow) {
            flow.scrollPixels(list.getHeight() / 2);
            list.layout();
          }
          return node(row);
        });
  }

  /** The node that shows a line; empty if the line is not in the part that is laid out. */
  private Optional<Node> node(Row row) {
    return list.lookupAll(".sidebar-row").stream()
        .filter(node -> node.isVisible() && node instanceof Cell cell && cell.getItem() == row)
        .findFirst();
  }

  private void showMenu(Row row, Node below) {
    openMenu.ifPresent(ContextMenu::hide);
    openMenu = menu.apply(row.key());
    openMenu.ifPresent(shown -> shown.show(below, Side.BOTTOM, 0, 0));
  }

  private void selectParent(Row row) {
    for (int i = list.getItems().indexOf(row) - 1; i >= 0; i--) {
      Row above = list.getItems().get(i);
      if (above.open() && (above.depth() < row.depth() || above.key() instanceof Section)) {
        list.getSelectionModel().select(i);
        list.scrollTo(i);
        return;
      }
    }
  }

  /** The node of a line, which serves another one when the list scrolls. */
  private final class Cell extends ListCell<Row> {
    private static final double INDENT = 14;

    /** Where the name is among the nodes of the line. */
    private static final int NAME = 3;

    /** In the place of the arrow, for one of the other calendars. */
    private final CalendarMark box = new CalendarMark();

    private final Tooltip tooltip = new Tooltip();
    private final Region margin = new Region();
    private final Node disclosure = Icon.FORWARD.node();
    private final Label name = new Label();
    private final Label count = new Label();

    /** Never has the focus: the line has it, and its menu is the same. */
    private final StackPane order = new StackPane(Icon.SORT.node());

    private final Tooltip orderTip = new Tooltip();

    /** Says with more than a colour what the filter does with a tag. */
    private final Node taken = Icon.CHECK.node();

    private final Node excluded = Icon.REMOVE.node();

    /** A diamond; what it says is in the text of the line. */
    private final Region fresh = new Region();

    private final HBox line =
        new HBox(margin, disclosure, box, name, fresh, taken, excluded, count, order);

    Cell() {
      getStyleClass().add("sidebar-row");
      // As wide as the arrow with it: the names are under each other.
      HBox.setMargin(box, new Insets(0, 1, 0, 1));
      line.getStyleClass().add("sidebar-line");
      name.getStyleClass().add("sidebar-name");
      name.setMinWidth(0);
      name.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(name, Priority.ALWAYS);
      count.getStyleClass().add("sidebar-count");
      count.setMinWidth(Region.USE_PREF_SIZE);
      fresh.getStyleClass().add("news-mark");
      taken.getStyleClass().add("mark-chosen");
      excluded.getStyleClass().add("mark-left-out");
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      // Not on the list: this node may be out of it once the list has scrolled.
      addEventHandler(MouseEvent.MOUSE_DRAGGED, dragging::dragged);
      addEventHandler(MouseEvent.MOUSE_RELEASED, dragging::released);
      // What a field does with a key or a click is not meant for the list too.
      line.addEventHandler(
          KeyEvent.ANY,
          event -> {
            if (rename != null && !event.isShortcutDown()) {
              event.consume();
            }
          });
      line.addEventHandler(
          MouseEvent.ANY,
          event -> {
            if (rename != null && line.getChildren().get(NAME) == rename.field) {
              event.consume();
            }
          });
      setOnContextMenuRequested(this::menuRequested);
      order.getStyleClass().add("sidebar-order");
      order.setAccessibleRole(AccessibleRole.BUTTON);
      Tooltip.install(order, orderTip);
      order.setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY) {
          showMenu(getItem(), order);
          event.consume();
        }
      });
    }

    private boolean isArrowAt(double sceneX) {
      return getItem().expandable()
          && disclosure.localToScene(disclosure.getBoundsInLocal()).getMaxX() + 2 >= sceneX;
    }

    /** What the pointer does by dragging the line, the commands do too. */
    private String help(Key key) {
      return switch (key) {
        case SidebarItem.Pinned _ -> messages.text("sidebar.help.pinned");
        case SidebarItem.Note _, OrgFile _, SidebarItem.Recent _ ->
            messages.text("sidebar.help.file");
        case NoteFolder _, SidebarItem.Directory _ -> messages.text("sidebar.help.folder");
        default -> null;
      };
    }

    /** What a line of the other calendars has no room for. */
    private Optional<String> about(Row row) {
      return switch (row.key()) {
        case SidebarItem.Calendar(CalendarLines.Id id) ->
            calendars
                .line(id)
                .filter(line -> !line.named())
                .map(_ -> messages.text("calendars.cannot-name"));
        case SidebarItem.CalendarSource(CalendarLines.Group group) -> why(group);
        case SidebarItem.CalendarHelp(CalendarLines.Group group) -> why(group);
        default -> Optional.empty();
      };
    }

    private Optional<String> why(CalendarLines.Group group) {
      return calendars.source(group).flatMap(CalendarLines.Source::why);
    }

    private void menuRequested(ContextMenuEvent event) {
      if (getItem() == null || event.isKeyboardTrigger()) {
        return;
      }
      openMenu.ifPresent(ContextMenu::hide);
      openMenu = menu.apply(getItem().key());
      openMenu.ifPresent(shown -> shown.show(this, event.getScreenX(), event.getScreenY()));
      event.consume();
    }

    private static void show(Node node, boolean value) {
      node.setVisible(value);
      node.setManaged(value);
    }

    @Override
    protected void updateItem(Row row, boolean empty) {
      super.updateItem(row, empty);
      boolean shown = !empty && row != null;
      line.setVisible(shown);
      boolean ordered = shown && (row.key() == Section.NOTES || row.key() == Section.FILES);
      boolean matched = shown && row.key() == Section.TAGS;
      boolean others = shown && row.key() == Section.CALENDARS;
      show(order, ordered || matched || others);
      if (ordered || matched || others) {
        orderTip.setText(
            messages.text(others ? "calendars.menu" : matched ? "sidebar.tags.menu" : "sort.menu"));
        order.setAccessibleText(orderTip.getText());
      }
      show(fresh, shown && hasNews(row));
      show(taken, shown && row.key() instanceof Tag && isChosen(row));
      show(excluded, shown && isLeftOut(row));
      pseudoClassStateChanged(LEFT_OUT, shown && isLeftOut(row));
      pseudoClassStateChanged(CHOSEN, shown && isChosen(row));
      pseudoClassStateChanged(SECTION, shown && row.key() instanceof Section);
      pseudoClassStateChanged(PROBLEM, shown && row.key() instanceof BadFolder);
      Optional<CalendarLines.Line> calendar =
          shown && row.key() instanceof SidebarItem.Calendar(CalendarLines.Id id)
              ? calendars.line(id)
              : Optional.empty();
      show(box, calendar.isPresent());
      disclosure.setManaged(calendar.isEmpty());
      calendar.ifPresent(one -> box.show(one.calendar().color(), one.shown()));
      pseudoClassStateChanged(FIXED, calendar.filter(one -> !one.named()).isPresent());
      pseudoClassStateChanged(ACCOUNT, shown && row.key() instanceof SidebarItem.CalendarAccount);
      pseudoClassStateChanged(
          ACTION,
          shown
              && (row.key() instanceof SidebarItem.CalendarAsk
                  || row.key() instanceof SidebarItem.CalendarHelp));
      dragging.mark(this);
      setAccessibleHelp(shown ? help(row.key()) : null);
      if (!shown) {
        setAccessibleText(null);
        setTooltip(null);
        return;
      }
      margin.setMinWidth(row.depth() * INDENT);
      disclosure.setVisible(row.expandable() && calendar.isEmpty());
      disclosure.setRotate(row.open() ? 90 : 0);
      name.setText(row.label());
      Node shownName = rename != null && row.key().equals(rename.key) ? rename.field : name;
      if (line.getChildren().get(NAME) != shownName) {
        line.getChildren().set(NAME, shownName);
      }
      boolean readOnly = row.key() instanceof OrgFile file && !file.writable();
      count.setText(readOnly ? messages.text("sidebar.read-only") : row.count());
      Optional<String> key =
          row.selectionKey().map(typed -> messages.text("sidebar.view-key", typed));
      String more = key.or(() -> about(row)).orElse("");
      tooltip.setText(more);
      setTooltip(more.isEmpty() ? null : tooltip);
      if (calendar.isPresent()) {
        setAccessibleText(calendar.get().spoken(messages));
        setAccessibleHelp(calendar.get().named() ? null : more);
        notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        return;
      }
      setAccessibleText(
          List.of(
                  row.label(),
                  count.getText(),
                  key.orElse(""),
                  // One without lines could be taken for a note.
                  row.key() instanceof NoteFolder ? messages.text("sidebar.folder") : "",
                  row.expandable()
                      ? messages.text(row.open() ? "sidebar.open" : "sidebar.closed")
                      : "",
                  ordered ? messages.text("sidebar.ordered") : "",
                  matched ? messages.text("sidebar.tags.ordered") : "",
                  about(row).orElse(""),
                  hasNews(row)
                      ? messages.text(row.expandable() ? "changes.mark.folder" : "changes.mark")
                      : "",
                  isLeftOut(row) ? messages.text("sidebar.left-out") : "",
                  isChosen(row) ? messages.text("sidebar.chosen") : "")
              .stream()
              .filter(text -> !text.isEmpty())
              .collect(Collectors.joining(", ")));
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
