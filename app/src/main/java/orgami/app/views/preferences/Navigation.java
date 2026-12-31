package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.control.skin.TreeCellSkin;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * The column at the left of the window: the search field with the button that leaves only what the
 * file sets, and the tree of the categories and their pages. A category with one page is a leaf.
 */
final class Navigation {
  /** What the user asks for here. */
  interface Listener {
    /** A page is chosen, which may be the one that is shown. */
    void pageChosen(Page page);

    /** What is typed in the field has changed. */
    void searchChanged(String typed);

    /** The first result is to be opened. */
    void openFirst();

    /** The keyboard goes to the results. */
    void goToResults();

    /** The search is given up. */
    void leaveSearch();

    void changedOnlyChanged(boolean changedOnly);
  }

  /**
   * A line of the tree.
   *
   * @param page empty for a category above its pages
   */
  private record Line(Category category, Optional<Page> page, boolean isTop) {
    String titleKey() {
      return isTop ? category.titleKey() : page.orElseThrow().titleKey();
    }

    @Override
    public String toString() {
      return page.map(Page::id).orElseGet(category::id);
    }
  }

  /** The glass, the insets and a little air. */
  private static final double AROUND_PROMPT = 48;

  /** That of every {@link Icon}. */
  private static final double ICON_WIDTH = 16;

  /** The arrow of a category with the space around it, a little more than the skin takes. */
  private static final double ARROW_WIDTH = 24;

  private final Messages messages;
  private final Listener listener;
  private final TextField field = new SpokenField();
  private final Button clear = new Button(null, Icon.CLOSE.node());
  private final ToggleButton changedOnly = new ToggleButton(null, Icon.FILTER.node());
  private final TreeItem<Line> root = new TreeItem<>();
  private final TreeView<Line> tree = new TreeView<>(root);
  private final VBox node;

  /** The lines at the top, and those of the pages, in the order in which they are shown. */
  private final Map<Category, TreeItem<Line>> categories = new EnumMap<>(Category.class);

  private final Map<Page, TreeItem<Line>> pages = new HashMap<>();

  /** The page of each category that was seen last. */
  private final Map<Category, Page> last = new EnumMap<>(Category.class);

  /** The categories that were open before only what the file sets was left. */
  private Set<Category> open = EnumSet.noneOf(Category.class);

  private Optional<Set<Page>> left = Optional.empty();
  private Page current;
  private boolean updating;

  Navigation(Messages messages, Listener listener) {
    this.messages = messages;
    this.listener = listener;

    field.getStyleClass().add("preference-search-field");
    field.setPromptText(messages.text("preferences.search.prompt"));
    field.setAccessibleText(messages.text("preferences.search.name"));
    field.textProperty().addListener((_, _, typed) -> listener.searchChanged(typed));
    field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    field.setMinWidth(0);
    HBox.setHgrow(field, Priority.ALWAYS);
    clear.getStyleClass().addAll("icon-button", "preference-search-clear");
    // Else it is that of a text, which it has not, and is not the same each time.
    clear.setMinHeight(Button.USE_PREF_SIZE);
    clear.setTooltip(new Tooltip(messages.text("preferences.search.clear")));
    clear.setAccessibleText(messages.text("preferences.search.clear"));
    clear.visibleProperty().bind(field.textProperty().isNotEmpty());
    clear.managedProperty().bind(clear.visibleProperty());
    clear.setOnAction(_ -> {
      field.requestFocus();
      field.clear();
    });
    HBox search = new HBox(Icon.SEARCH.node(), field, clear);
    search.getStyleClass().add("preference-search");
    PseudoClass focused = PseudoClass.getPseudoClass("writing");
    field
        .focusedProperty()
        .addListener((_, _, now) -> search.pseudoClassStateChanged(focused, now));
    HBox.setHgrow(search, Priority.ALWAYS);
    // The prompt is never cut, whatever the size of the text.
    Runnable widen =
        () -> {
          Text prompt = new Text(field.getPromptText());
          prompt.setFont(field.getFont());
          search.setMinWidth(Math.ceil(prompt.getLayoutBounds().getWidth()) + AROUND_PROMPT);
        };
    field.fontProperty().addListener(_ -> widen.run());
    widen.run();

    changedOnly.getStyleClass().add("icon-button");
    changedOnly.setMinHeight(ToggleButton.USE_PREF_SIZE);
    changedOnly.setTooltip(new Tooltip(messages.text("preferences.changed-only")));
    changedOnly.setAccessibleText(messages.text("preferences.changed-only"));
    changedOnly.selectedProperty().addListener((_, _, on) -> listener.changedOnlyChanged(on));
    HBox tools = new HBox(search, changedOnly);
    tools.getStyleClass().add("preference-navigation-tools");

    for (Category category : Category.values()) {
      List<Page> own = Catalog.pages(category);
      if (own.isEmpty()) {
        continue;
      }
      boolean leaf = own.size() == 1;
      TreeItem<Line> item =
          new TreeItem<>(
              new Line(category, leaf ? Optional.of(own.getFirst()) : Optional.empty(), true));
      categories.put(category, item);
      for (Page page : own) {
        pages.put(page, leaf ? item : new TreeItem<>(new Line(category, Optional.of(page), false)));
      }
    }
    current = Catalog.pages().getFirst();
    tree.setShowRoot(false);
    tree.getStyleClass().add("preference-navigation");
    tree.setAccessibleText(messages.text("preferences.panes"));
    tree.setCellFactory(_ -> new Cell());
    root.setExpanded(true);
    arrange();
    categories.get(current.category()).setExpanded(true);
    selectCurrent();
    tree.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, item) -> {
          if (!updating && item != null) {
            choose(item.getValue());
          }
        });
    VBox.setVgrow(tree, Priority.ALWAYS);
    node = new VBox(tools, tree);
    node.getStyleClass().add("preference-navigation-pane");
  }

  Region node() {
    return node;
  }

  // --- The search ------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    boolean typed = !field.getText().isBlank();
    switch (event.getCode()) {
      case ENTER -> {
        if (typed) {
          listener.openFirst();
        }
      }
      case DOWN -> {
        if (typed) {
          listener.goToResults();
        } else {
          tree.requestFocus();
        }
      }
      case ESCAPE -> listener.leaveSearch();
      default -> {
        return;
      }
    }
    event.consume();
  }

  /** Puts the caret in the search field. */
  void search() {
    field.requestFocus();
    field.selectAll();
  }

  /** Puts the caret back at the end of what is typed. */
  void resumeSearch() {
    field.requestFocus();
    field.end();
  }

  void clearSearch() {
    field.clear();
  }

  TextField field() {
    return field;
  }

  // --- The tree --------------------------------------------------------------

  /** Puts the keyboard in the tree. */
  void focus() {
    tree.requestFocus();
  }

  boolean isIn(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (one == this.node) {
        return true;
      }
    }
    return false;
  }

  Page current() {
    return current;
  }

  private void choose(Line line) {
    // A category stands for the page of it that was seen last.
    Page page =
        line.page()
            .or(() -> Optional.ofNullable(last.get(line.category())).filter(this::isLeft))
            .orElseGet(() ->
                Catalog.pages(line.category()).stream()
                    .filter(this::isLeft)
                    .findFirst()
                    .orElseThrow());
    current = page;
    last.put(line.category(), page);
    listener.pageChosen(page);
  }

  private boolean isLeft(Page page) {
    return left.isEmpty() || left.get().contains(page);
  }

  /** Goes to a page, whose category is opened. */
  void show(Page page) {
    TreeItem<Line> item = pages.get(page);
    categories.get(page.category()).setExpanded(true);
    if (tree.getSelectionModel().getSelectedItem() == item) {
      choose(item.getValue());
    } else {
      tree.getSelectionModel().select(item);
    }
    reveal();
  }

  /** Scrolls the tree to the page only if it is out of sight. */
  private void reveal() {
    int row = tree.getRow(pages.get(current));
    double top = tree.localToScene(0, 0).getY();
    boolean seen =
        tree.lookupAll(".tree-cell").stream()
            .map(cell -> (TreeCell<?>) cell)
            .filter(cell -> cell.isVisible() && cell.getIndex() == row)
            .anyMatch(cell ->
                cell.localToScene(0, 0).getY() >= top
                    && cell.localToScene(0, cell.getHeight()).getY() <= top + tree.getHeight());
    if (row >= 0 && !seen) {
      tree.scrollTo(Math.max(0, row - 2));
    }
  }

  boolean isChangedOnly() {
    return changedOnly.isSelected();
  }

  void setChangedOnly(boolean on) {
    changedOnly.setSelected(on);
  }

  ToggleButton changedOnlyButton() {
    return changedOnly;
  }

  /**
   * Leaves only some pages in the tree. The page that is shown stays so, even if it is not one of
   * them.
   *
   * @param wanted empty for all of them
   */
  void leave(Optional<Set<Page>> wanted) {
    if (left.equals(wanted)) {
      return;
    }
    if (left.isEmpty()) {
      open = EnumSet.noneOf(Category.class);
      categories.forEach((category, item) -> {
        if (item.isExpanded()) {
          open.add(category);
        }
      });
    }
    left = wanted;
    updating = true;
    arrange();
    categories.forEach(
        (category, item) -> item.setExpanded(left.isPresent() || open.contains(category)));
    if (left.isEmpty()) {
      categories.get(current.category()).setExpanded(true);
    }
    updating = false;
    selectCurrent();
  }

  private void arrange() {
    List<TreeItem<Line>> top = new ArrayList<>();
    categories.forEach((category, item) -> {
      List<Page> own = Catalog.pages(category);
      if (own.size() > 1) {
        item.getChildren().setAll(own.stream().filter(this::isLeft).map(pages::get).toList());
      }
      if (own.stream().anyMatch(this::isLeft)) {
        top.add(item);
      }
    });
    root.getChildren().setAll(top);
  }

  private void selectCurrent() {
    updating = true;
    tree.getSelectionModel().clearSelection();
    if (isLeft(current)) {
      tree.getSelectionModel().select(pages.get(current));
    }
    updating = false;
  }

  /** The titles of the lines that are in the tree, those of the pages after two spaces. */
  List<String> titles() {
    return root.getChildren().stream()
        .flatMap(top ->
            Stream.concat(
                Stream.of(messages.text(top.getValue().titleKey())),
                top.isExpanded()
                    ? top.getChildren().stream()
                        .map(item -> "  " + messages.text(item.getValue().titleKey()))
                    : Stream.of()))
        .toList();
  }

  TreeView<?> tree() {
    return tree;
  }

  /** A line whose title wraps in a narrow column instead of being cut. */
  private final class Cell extends TreeCell<Line> {
    private final Label title = new Label();
    private final HBox content = new HBox(title);

    Cell() {
      title.setWrapText(true);
      title.setMinWidth(0);
      HBox.setHgrow(title, Priority.ALWAYS);
      content.getStyleClass().add("preference-navigation-line");
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      addEventFilter(MouseEvent.MOUSE_PRESSED, this::pressed);
    }

    /** A click on a category opens it and goes to its page; its arrow only opens or closes it. */
    private void pressed(MouseEvent event) {
      TreeItem<Line> item = getTreeItem();
      if (item == null || event.getButton() != MouseButton.PRIMARY) {
        return;
      }
      double x = content.sceneToLocal(event.getSceneX(), event.getSceneY()).getX();
      if (item.isLeaf() || x >= 0) {
        tree.requestFocus();
        choose(item.getValue());
        show(current);
      } else {
        item.setExpanded(!item.isExpanded());
      }
      event.consume();
    }

    @Override
    protected void updateItem(Line line, boolean empty) {
      super.updateItem(line, empty);
      boolean shown = !empty && line != null;
      setGraphic(shown ? content : null);
      setAccessibleText(shown ? messages.text(line.titleKey()) : null);
      if (shown) {
        title.setText(messages.text(line.titleKey()));
        content
            .getChildren()
            .setAll(line.isTop() ? List.of(mark(line.category()), title) : List.of(title));
      }
    }

    /** The icon, in the middle of the first line of the title. */
    private Label mark(Category category) {
      Label mark = new Label(" ", category.icon().node());
      mark.setContentDisplay(ContentDisplay.CENTER);
      mark.setMinWidth(ICON_WIDTH);
      mark.setMaxWidth(ICON_WIDTH);
      mark.setPrefWidth(ICON_WIDTH);
      return mark;
    }

    @Override
    protected double computePrefHeight(double width) {
      if (getGraphic() == null || width < 0 || getSkin() == null) {
        return super.computePrefHeight(width);
      }
      return snappedTopInset() + content.prefHeight(width - before()) + snappedBottomInset();
    }

    /** What stands around the content in the width: the skin puts the indent and the arrow. */
    private double before() {
      double indent =
          getSkin() instanceof TreeCellSkin<?> skin && getTreeItem() != null
              ? skin.getIndent() * (tree.getTreeItemLevel(getTreeItem()) - 1)
              : 0;
      return snappedLeftInset() + indent + ARROW_WIDTH + snappedRightInset();
    }
  }
}
