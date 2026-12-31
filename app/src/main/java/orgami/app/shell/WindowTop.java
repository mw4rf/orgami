package orgami.app.shell;

import java.util.ArrayList;
import java.util.List;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemMenu;
import orgami.app.theme.Icon;
import orgami.engine.preferences.MenuPreferences;

/**
 * The rows above the page: the menus, the bar of the layout and its search field. The menus are the
 * same ones wherever they are: in the menu bar of the system, in a row of the window, or behind a
 * button at the end of the bar, beside that of the panel at the right.
 *
 * <p>In an extended window the first row is the title bar, beside the buttons of the system: the
 * row of the menus if there is one, except in a strip, which has no room for them there.
 */
final class WindowTop extends VBox {
  /** Where the menus are. */
  enum MenuPlace {
    /** In the menu bar of the system; in a row of the window where there turns out to be none. */
    SYSTEM,
    /** In a row of the window. */
    ROW,
    /** Behind a button of the window. */
    BUTTON;

    static MenuPlace of(SystemMenu system, MenuPreferences preferences) {
      if (system.hasMenuBar() && !preferences.inWindow()) {
        return SYSTEM;
      }
      return switch (preferences.form()) {
        case BAR -> ROW;
        case BUTTON -> BUTTON;
      };
    }
  }

  /** The bar has the button of the menus after it. */
  private static final PseudoClass WITH_MENUS = PseudoClass.getPseudoClass("with-menus");

  private final SystemMenu system;
  private final MenuBar menus;
  private final MenuButton button;

  /** The menus with what is left of the row, by which the window can be moved. */
  private final HBox menuRow = new HBox();

  /** The bar of the layout, then the button of the menus if there is one. */
  private final HBox barRow = new HBox();

  /** Null in a window with the title bar of the system. */
  private final HeaderBar titleBar;

  private final Node searchRow;
  private Node bar;

  /**
   * @param extended whether the window has no title bar but the one that is made here
   * @param host the system whose key opens the menus
   */
  WindowTop(
      MenuBar menus,
      WindowHeader header,
      Messages messages,
      SystemMenu system,
      Scene scene,
      boolean extended,
      OperatingSystem host) {
    this.system = system;
    this.menus = menus;
    bar = header;
    searchRow = header.searchRow();
    titleBar = extended ? header.inTitleBar() : null;

    button = new MenuButton(messages.text("menu.all"), Icon.MENU.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().addAll("icon-button", "main-menu-button");
    button.setAccessibleText(messages.text("menu.all"));
    button.setTooltip(new Tooltip(messages.text("menu.all")));
    button.setMinSize(USE_PREF_SIZE, USE_PREF_SIZE);
    // As the menus of a row: the keyboard stays where it is, and Paste is for what has it.
    button.setFocusTraversable(false);
    scene.addEventHandler(KeyEvent.KEY_PRESSED, event -> openByKey(event, host));

    menuRow.getStyleClass().add("menu-row");
    barRow.getStyleClass().add("bar-row");
    barRow.setAlignment(Pos.CENTER_LEFT);
    barRow.setFillHeight(true);
    for (Region row : List.of(menuRow, barRow)) {
      row.setMinWidth(0);
      HeaderBar.setDragType(row, HeaderDragType.DRAGGABLE);
    }
    menuRow.widthProperty().addListener((_, _, _) -> fitMenus());
  }

  /** The key that goes to a row of menus, which JavaFX sees to, opens the button too. */
  private void openByKey(KeyEvent event, OperatingSystem host) {
    KeyCombination key =
        host == OperatingSystem.MACOS
            ? new KeyCodeCombination(KeyCode.F10, KeyCombination.CONTROL_DOWN)
            : new KeyCodeCombination(KeyCode.F10);
    if (key.match(event) && button.getScene() != null) {
      button.show();
      event.consume();
    }
  }

  /**
   * Puts the rows in their order.
   *
   * @param wanted the bar of the layout
   */
  void arrange(Node wanted, Arrangement.Frame frame, MenuPreferences preferences) {
    MenuPlace place = MenuPlace.of(system, preferences);
    boolean menusInTitle =
        titleBar != null && place == MenuPlace.ROW && frame == Arrangement.Frame.WIDE;
    Node focused = getScene() == null ? null : getScene().getFocusOwner();

    giveMenus(place);
    bar = wanted;
    HBox.setHgrow(bar, Priority.ALWAYS);
    set(barRow, place == MenuPlace.BUTTON ? List.of(bar, button) : List.of(bar));
    barRow.pseudoClassStateChanged(WITH_MENUS, place == MenuPlace.BUTTON);
    set(menuRow, place == MenuPlace.ROW ? List.of(menus) : List.of());

    List<Node> rows = new ArrayList<>();
    if (place == MenuPlace.SYSTEM) {
      // It takes no room, but has to be in the window.
      rows.add(menus);
    }
    if (titleBar == null) {
      if (place == MenuPlace.ROW) {
        rows.add(menuRow);
      }
      rows.add(barRow);
    } else {
      Node title = menusInTitle ? menuRow : barRow;
      if (titleBar.getCenter() != title) {
        // Neither can be in two places at once.
        titleBar.setCenter(null);
        getChildren().removeAll(menuRow, barRow);
        titleBar.setCenter(title);
      }
      rows.add(titleBar);
      if (place == MenuPlace.ROW) {
        rows.add(menusInTitle ? barRow : menuRow);
      }
    }
    rows.add(searchRow);
    // What the window has put under them stays there.
    getChildren().stream().filter(node -> !isRow(node)).forEach(rows::add);
    if (!getChildren().equals(rows)) {
      getChildren().setAll(rows);
    }
    if (place == MenuPlace.SYSTEM) {
      // Only now that it is in the window with its menus: a bar outside one would make their
      // buttons, and have them in the window beside the menu bar of the system.
      menus.setUseSystemMenuBar(true);
    }
    if (focused != null && focused.getScene() == getScene()) {
      focused.requestFocus();
    }
    fitMenus();
  }

  private boolean isRow(Node node) {
    return node == menus
        || node == menuRow
        || node == barRow
        || node == titleBar
        || node == searchRow;
  }

  private static void set(HBox row, List<Node> parts) {
    if (!row.getChildren().equals(parts)) {
      row.getChildren().setAll(parts);
    }
  }

  /** Menus have one owner at a time. */
  private void giveMenus(MenuPlace place) {
    if (place != MenuPlace.SYSTEM) {
      menus.setUseSystemMenuBar(false);
    }
    if (place == MenuPlace.BUTTON && !menus.getMenus().isEmpty()) {
      List<Menu> all = List.copyOf(menus.getMenus());
      menus.getMenus().clear();
      button.getItems().setAll(all);
    } else if (place != MenuPlace.BUTTON && !button.getItems().isEmpty()) {
      List<Menu> all = button.getItems().stream().map(Menu.class::cast).toList();
      button.hide();
      button.getItems().clear();
      menus.getMenus().setAll(all);
    }
  }

  /** The names of the menus come nearer to one another before one is cut. */
  private void fitMenus() {
    if (menus.getParent() == menuRow && menuRow.getWidth() > 0) {
      MenuBars.fit(
          menus, menuRow.getWidth() - menuRow.snappedLeftInset() - menuRow.snappedRightInset());
    }
  }

  /** For the tests: the button that has all the menus. */
  MenuButton menuButton() {
    return button;
  }
}
