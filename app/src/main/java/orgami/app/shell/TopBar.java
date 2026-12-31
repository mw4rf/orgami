package orgami.app.shell;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.Region;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * The bar of the tabs, in the place of the {@link WindowHeader}: the name of the application, the
 * tabs in the middle of the window, and the search, the capture and the sidebar at the right. When
 * there is little room the name goes first, then the word of the capture.
 */
final class TopBar extends Region {
  private static final PseudoClass OPEN = PseudoClass.getPseudoClass("selected");

  /** The sidebar comes from the right, and its icon is turned. */
  private static final PseudoClass FROM_RIGHT = PseudoClass.getPseudoClass("from-right");

  private final Label name;
  private final Button capture;
  private final Button sidebar;
  private final Map<Tab, ToggleButton> buttons = new EnumMap<>(Tab.class);
  private final HBox start;
  private final HBox tabs = new HBox();
  private final HBox end;

  TopBar(Commands commands, Messages messages) {
    getStyleClass().add("top-bar");
    name = new Label(messages.text("app.name"));
    name.getStyleClass().add("top-bar-name");
    HBox mark = new HBox(Icon.BIRD.node());
    mark.getStyleClass().add("top-bar-mark");
    start = part(mark, name);

    tabs.getStyleClass().add("top-bar-tabs");
    tabs.setAccessibleRole(AccessibleRole.TOOL_BAR);
    tabs.setAccessibleText(messages.text("topbar.tabs"));
    for (Tab tab : Tab.values()) {
      buttons.put(tab, tabButton(commands.get(tab.command()), messages));
    }
    showTabs(List.of(Tab.values()));

    capture = new Button(messages.text("topbar.capture"), Icon.ADD.node());
    capture.getStyleClass().addAll("quiet-button", "top-bar-capture");
    // It may have only its icon too.
    capture.setMinHeight(USE_PREF_SIZE);
    bind(capture, commands.get(CommandId.CAPTURE));
    // What is seen is what is said; the tip has the name of the command.
    capture.setAccessibleText(messages.text("topbar.capture"));
    sidebar = iconButton(commands.get(CommandId.TOGGLE_SIDEBAR), Icon.SIDEBAR);
    sidebar.getStyleClass().add("top-bar-sidebar");
    end =
        part(
            iconButton(commands.get(CommandId.SEARCH), Icon.SEARCH),
            separator(),
            capture,
            separator(),
            sidebar);
    getChildren().addAll(start, tabs, end);
    setMinWidth(0);
    // The window is moved by what is not a control, in the title bar of an extended window.
    Stream.of(this, start, mark, name, tabs, end)
        .forEach(part -> HeaderBar.setDragType(part, HeaderDragType.DRAGGABLE));
  }

  private static HBox part(Node... nodes) {
    HBox part = new HBox(nodes);
    part.getStyleClass().add("top-bar-part");
    return part;
  }

  private static Region separator() {
    Region line = new Region();
    line.getStyleClass().add("top-bar-separator");
    line.setMouseTransparent(true);
    return line;
  }

  /** Has these tabs, in this order. The others are commands of the menu and the palette only. */
  void showTabs(List<Tab> wanted) {
    List<ToggleButton> shown = wanted.stream().map(buttons::get).toList();
    if (!tabs.getChildren().equals(shown)) {
      tabs.getChildren().setAll(shown);
    }
  }

  /** Marks the tab whose page is shown; none if the page is that of no tab. */
  void select(Optional<Tab> shown) {
    buttons.forEach((tab, button) -> button.setSelected(shown.equals(Optional.of(tab))));
  }

  /** Has the button of the sidebar look pressed while it is open; null if no drawer is. */
  void showDrawer(ThreePanes.Side open) {
    sidebar.pseudoClassStateChanged(OPEN, open == ThreePanes.Side.SIDEBAR);
  }

  /** Has the icon of the sidebar show the edge from which it comes. */
  void setSidebarOnRight(boolean right) {
    sidebar.pseudoClassStateChanged(FROM_RIGHT, right);
  }

  // --- Layout ----------------------------------------------------------------

  @Override
  protected double computePrefHeight(double width) {
    double highest =
        Stream.of(start, tabs, end).mapToDouble(part -> part.prefHeight(-1)).max().orElse(0);
    return snappedTopInset() + snapSizeY(highest) + snappedBottomInset();
  }

  @Override
  protected double computeMinHeight(double width) {
    return computePrefHeight(width);
  }

  @Override
  protected double computeMaxHeight(double width) {
    return computePrefHeight(width);
  }

  @Override
  protected double computePrefWidth(double height) {
    return snappedLeftInset()
        + Stream.of(start, tabs, end).mapToDouble(part -> part.prefWidth(-1)).sum()
        + snappedRightInset();
  }

  @Override
  protected void layoutChildren() {
    double left = snappedLeftInset();
    double room = getWidth() - left - snappedRightInset();
    present(true, ContentDisplay.LEFT);
    if (width() > room) {
      present(false, ContentDisplay.LEFT);
    }
    if (width() > room) {
      present(false, ContentDisplay.GRAPHIC_ONLY);
    }
    double first = width(start);
    double middle = Math.min(width(tabs), Math.max(0, room - first - width(end)));
    double last = width(end);
    // In the middle of the window, whose row may have a button after this bar, unless that is under
    // one of the ends.
    double row = getParent() instanceof Region parent ? parent.getWidth() : getWidth();
    double centred = snapPositionX((row - middle) / 2 - getLayoutX());
    double from =
        Math.clamp(centred, left + first, Math.max(left + first, left + room - last - middle));
    double top = snappedTopInset();
    double height = getHeight() - top - snappedBottomInset();
    start.resizeRelocate(left, top, first, height);
    tabs.resizeRelocate(from, top, middle, height);
    end.resizeRelocate(left + room - last, top, last, height);
  }

  private void present(boolean named, ContentDisplay display) {
    if (name.isManaged() != named) {
      name.setVisible(named);
      name.setManaged(named);
    }
    if (capture.getContentDisplay() != display) {
      capture.setContentDisplay(display);
    }
  }

  private double width() {
    return width(start) + width(tabs) + width(end);
  }

  private double width(Region part) {
    return snapSizeX(part.prefWidth(-1));
  }

  // --- Buttons ---------------------------------------------------------------

  private static Button iconButton(Command command, Icon icon) {
    Button button = new Button(command.title(), icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(USE_PREF_SIZE);
    button.getStyleClass().add("icon-button");
    bind(button, command);
    return button;
  }

  private static ToggleButton tabButton(Command command, Messages messages) {
    ToggleButton button = new ToggleButton(messages.text("topbar.tab." + command.id().action()));
    button.getStyleClass().add("top-bar-tab");
    bind(button, command);
    // The page decides which tab is selected, not the click.
    button.setOnAction(_ -> {
      button.setSelected(!button.isSelected());
      command.run();
    });
    return button;
  }

  private static void bind(ButtonBase button, Command command) {
    button.setMinWidth(USE_PREF_SIZE);
    button.disableProperty().bind(command.disabled());
    button.setAccessibleText(command.title());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(_ -> command.run());
  }

  /** For the tests: the button of each tab that is shown, in their order. */
  List<ToggleButton> tabButtons() {
    return tabs.getChildren().stream().map(ToggleButton.class::cast).toList();
  }
}
