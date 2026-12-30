package orgami.app.controls;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Side;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.SidebarItem.BadFolder;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarItem.NoteFolder;
import orgami.app.model.SidebarItem.OrgFile;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel;
import orgami.app.model.SidebarModel.Row;
import orgami.app.theme.Icon;

/**
 * The left pane: the month, then the groups of the views, the files, the notes and so on. It shows
 * a {@link SidebarModel}, remembers which groups are closed, and hands what the user chooses to an
 * action; it does not decide what is marked as chosen.
 *
 * <p>Keys in the list: arrows, Home and End move; Left and Right close and open a group; Enter and
 * the space bar choose; the key of the menu opens that of the line.
 */
public final class SidebarView extends VBox {
  private static final PseudoClass CHOSEN = PseudoClass.getPseudoClass("chosen");
  private static final PseudoClass SECTION = PseudoClass.getPseudoClass("section");
  private static final PseudoClass PROBLEM = PseudoClass.getPseudoClass("problem");

  private final Messages messages;
  private final MiniMonth month;
  private final ListView<Row> list = new ListView<>();
  private final ReadOnlyObjectWrapper<Set<String>> toggled =
      new ReadOnlyObjectWrapper<>(this, "toggled", Set.of());
  private Consumer<Key> onChoose = key -> {};
  private Function<Key, Optional<ContextMenu>> menu = key -> Optional.empty();
  private Optional<ContextMenu> openMenu = Optional.empty();
  private SidebarModel model = SidebarModel.EMPTY;
  private Set<Key> chosen = Set.of();

  /**
   * @param toggled the groups that are not as they are at first
   */
  public SidebarView(Messages messages, MiniMonth month, Set<String> toggled) {
    this.messages = messages;
    this.month = month;
    this.toggled.set(Set.copyOf(toggled));
    getStyleClass().add("sidebar");
    list.getStyleClass().add("sidebar-list");
    list.setAccessibleText(messages.text("sidebar.name"));
    list.setCellFactory(_ -> new Cell());
    list.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    list.addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    list.setMinHeight(0);
    VBox.setVgrow(list, Priority.ALWAYS);
    getChildren().addAll(month, list);
  }

  public MiniMonth month() {
    return month;
  }

  public void setOnChoose(Consumer<Key> action) {
    onChoose = action;
  }

  /** Sets what makes the menu of a line, if it has one. */
  public void setMenu(Function<Key, Optional<ContextMenu>> value) {
    menu = value;
  }

  /** The identifiers of the groups that the user has closed or opened, to remember. */
  public ReadOnlyObjectProperty<Set<String>> toggledProperty() {
    return toggled.getReadOnlyProperty();
  }

  public void show(SidebarModel value) {
    model = value;
    showRows();
  }

  /** Marks what the content shows: its view, day or file, and the filters. */
  public void mark(Set<Key> keys) {
    chosen = Set.copyOf(keys);
    list.refresh();
  }

  /** Returns the lines in the list, those that are scrolled away included. */
  public List<Row> rows() {
    return List.copyOf(list.getItems());
  }

  private void showRows() {
    List<Row> rows = model.rows(toggled.get());
    if (rows.equals(list.getItems())) {
      return;
    }
    Row cursor = list.getSelectionModel().getSelectedItem();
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
    if (cursor != null) {
      for (int i = 0; i < rows.size(); i++) {
        if (rows.get(i).key().equals(cursor.key())) {
          list.getSelectionModel().select(i);
        }
      }
    }
  }

  private void toggle(Row row) {
    Set<String> changed = new HashSet<>(toggled.get());
    if (!changed.remove(row.key().id())) {
      changed.add(row.key().id());
    }
    toggled.set(Set.copyOf(changed));
    showRows();
  }

  private void choose(Row row) {
    if (row.expandable()) {
      toggle(row);
    } else {
      onChoose.accept(row.key());
    }
  }

  private void keyPressed(KeyEvent event) {
    Row row = list.getSelectionModel().getSelectedItem();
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
      case ENTER, SPACE -> choose(row);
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
    list.scrollTo(row);
    list.layout();
    list.lookupAll(".sidebar-row").stream()
        .filter(node -> node instanceof Cell cell && cell.getItem() == row)
        .findFirst()
        .ifPresent(cell -> showMenu(row, cell));
    event.consume();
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

    private final Tooltip tooltip = new Tooltip();
    private final Region margin = new Region();
    private final Node disclosure = Icon.FORWARD.node();
    private final Label name = new Label();
    private final Label count = new Label();

    /** Never has the focus: the line has it, and its menu is the same. */
    private final StackPane order = new StackPane(Icon.SORT.node());

    private final HBox line = new HBox(margin, disclosure, name, count, order);

    Cell() {
      getStyleClass().add("sidebar-row");
      line.getStyleClass().add("sidebar-line");
      name.getStyleClass().add("sidebar-name");
      name.setMinWidth(0);
      name.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(name, Priority.ALWAYS);
      count.getStyleClass().add("sidebar-count");
      count.setMinWidth(Region.USE_PREF_SIZE);
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      setOnMouseClicked(this::clicked);
      setOnContextMenuRequested(this::menuRequested);
      order.getStyleClass().add("sidebar-order");
      order.setAccessibleRole(AccessibleRole.BUTTON);
      order.setAccessibleText(messages.text("sort.menu"));
      Tooltip.install(order, new Tooltip(messages.text("sort.menu")));
      order.setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY) {
          showMenu(getItem(), order);
          event.consume();
        }
      });
    }

    private void clicked(MouseEvent event) {
      if (event.getButton() == MouseButton.PRIMARY && getItem() != null) {
        choose(getItem());
      }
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

    @Override
    protected void updateItem(Row row, boolean empty) {
      super.updateItem(row, empty);
      boolean shown = !empty && row != null;
      line.setVisible(shown);
      boolean ordered = shown && (row.key() == Section.NOTES || row.key() == Section.FILES);
      order.setVisible(ordered);
      order.setManaged(ordered);
      pseudoClassStateChanged(CHOSEN, shown && chosen.contains(row.key()));
      pseudoClassStateChanged(SECTION, shown && row.key() instanceof Section);
      pseudoClassStateChanged(PROBLEM, shown && row.key() instanceof BadFolder);
      if (!shown) {
        setAccessibleText(null);
        setTooltip(null);
        return;
      }
      margin.setMinWidth(row.depth() * INDENT);
      disclosure.setVisible(row.expandable());
      disclosure.setRotate(row.open() ? 90 : 0);
      name.setText(row.label());
      boolean readOnly = row.key() instanceof OrgFile file && !file.writable();
      count.setText(readOnly ? messages.text("sidebar.read-only") : row.count());
      Optional<String> key =
          row.selectionKey().map(typed -> messages.text("sidebar.view-key", typed));
      tooltip.setText(key.orElse(""));
      setTooltip(key.isPresent() ? tooltip : null);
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
                  chosen.contains(row.key()) ? messages.text("sidebar.chosen") : "")
              .stream()
              .filter(text -> !text.isEmpty())
              .collect(Collectors.joining(", ")));
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
