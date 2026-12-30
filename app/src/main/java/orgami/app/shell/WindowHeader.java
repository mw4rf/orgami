package orgami.app.shell;

import java.util.List;
import javafx.beans.property.StringProperty;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.SpokenField;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * The content of the title bar, or of the toolbar under it: navigation, title of the view, choice
 * of the view, search and capture. Every button is a command of the registry.
 */
final class WindowHeader extends HBox {
  /**
   * Under this width the choice of the view is left to the menu and to the shortcuts. It is for a
   * text of the usual size; a larger one needs more, or the title is cut.
   */
  private static final double SWITCHER_MIN_WIDTH = 900;

  /**
   * The same when only the periods are offered: room for the longest title of a day in each
   * language. With all the views there would be none for it in most windows.
   */
  private static final double PERIODS_MIN_WIDTH = 940;

  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  /** The size of the title when the text has the usual size. */
  private static final double TITLE_SIZE = 16;

  private static final List<CommandId> VIEWS =
      List.of(
          CommandId.SHOW_DAY,
          CommandId.SHOW_WEEK,
          CommandId.SHOW_MONTH,
          CommandId.SHOW_YEAR,
          CommandId.SHOW_LIST,
          CommandId.SHOW_DAY_NOTE);

  private static final List<CommandId> PERIODS =
      List.of(CommandId.SHOW_DAY, CommandId.SHOW_WEEK, CommandId.SHOW_MONTH);

  private final Commands commands;
  private final Label title = new Label();
  private final HBox switcher = new HBox();
  private final Button sidebar;
  private final Button inspector;
  private final List<ToggleButton> viewButtons;
  private final TextField search = new SpokenField();
  private Arrangement.Views views = Arrangement.Views.ALL;

  WindowHeader(Commands commands, Messages messages) {
    this.commands = commands;
    getStyleClass().add("window-header");
    title.getStyleClass().add("view-title");
    title.setMinWidth(0);
    title.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(title, Priority.ALWAYS);

    search.getStyleClass().add("search-field");
    search.setPromptText(messages.text("header.search.prompt"));
    search.setAccessibleText(messages.text("header.search.prompt"));

    switcher.getStyleClass().add("view-switcher");
    switcher.setAccessibleRole(AccessibleRole.TOOL_BAR);
    switcher.setAccessibleText(messages.text("header.views"));
    viewButtons = VIEWS.stream().map(id -> viewButton(commands.get(id), messages)).toList();
    switcher.getChildren().setAll(viewButtons);

    Button today = new Button(messages.text("header.today"));
    today.getStyleClass().add("quiet-button");
    bind(today, commands.get(CommandId.GO_TODAY));

    sidebar = iconButton(CommandId.TOGGLE_SIDEBAR, Icon.SIDEBAR);
    inspector = iconButton(CommandId.TOGGLE_INSPECTOR, Icon.INSPECTOR);
    HBox tools = new HBox(switcher, search);
    tools.getStyleClass().add("header-tools");

    getChildren()
        .addAll(
            sidebar,
            iconButton(CommandId.GO_BACK, Icon.BACK),
            today,
            iconButton(CommandId.GO_FORWARD, Icon.FORWARD),
            title,
            tools,
            iconButton(CommandId.CAPTURE, Icon.ADD),
            inspector);
    getChildren().stream()
        .filter(ButtonBase.class::isInstance)
        .forEach(button -> ((Region) button).setMinWidth(Region.USE_PREF_SIZE));
    switcher.setMinWidth(Region.USE_PREF_SIZE);
    // The switcher goes while the window is laid out, too late for the minimum to be computed
    // again:
    // a narrow window would keep room for it.
    setMinWidth(0);
    widthProperty().subscribe(this::showSwitcher);
    title.fontProperty().subscribe(this::showSwitcher);
  }

  /** Puts the header in the title bar of an extended window. */
  HeaderBar inTitleBar() {
    // The window is moved by what is not a control.
    HeaderBar.setDragType(this, HeaderDragType.DRAGGABLE);
    HeaderBar.setDragType(title, HeaderDragType.DRAGGABLE);
    HeaderBar bar = new HeaderBar(null, this, null);
    bar.getStyleClass().add("title-bar");
    return bar;
  }

  StringProperty titleProperty() {
    return title.textProperty();
  }

  TextField search() {
    return search;
  }

  /** Marks the button of the kind of view that the content shows; three days are a kind of day. */
  void select(CommandId kind) {
    CommandId view = kind == CommandId.SHOW_THREE_DAYS ? CommandId.SHOW_DAY : kind;
    for (ToggleButton button : viewButtons) {
      button.setSelected(button.getUserData() == view);
    }
  }

  /** Offers the views that a layout asks for. */
  void arrange(Arrangement arrangement) {
    views = arrangement.views();
    switcher
        .getChildren()
        .setAll(
            views == Arrangement.Views.PERIODS
                ? viewButtons.stream()
                    .filter(button -> PERIODS.contains(button.getUserData()))
                    .toList()
                : viewButtons);
    showSwitcher();
  }

  /** Has the button of a drawer look pressed while it is open; null if none is. */
  void showDrawer(ThreePanes.Side open) {
    sidebar.pseudoClassStateChanged(SELECTED, open == ThreePanes.Side.SIDEBAR);
    inspector.pseudoClassStateChanged(SELECTED, open == ThreePanes.Side.INSPECTOR);
  }

  private void showSwitcher() {
    double larger = Math.max(1, title.getFont().getSize() / TITLE_SIZE);
    // Rounded: the title is a little more than 16 points at the usual size.
    double least = views == Arrangement.Views.PERIODS ? PERIODS_MIN_WIDTH : SWITCHER_MIN_WIDTH;
    boolean shown =
        views != Arrangement.Views.NONE && getWidth() >= Math.floor(larger * 10) / 10 * least;
    switcher.setVisible(shown);
    switcher.setManaged(shown);
  }

  private Button iconButton(CommandId id, Icon icon) {
    Command command = commands.get(id);
    Button button = new Button(command.title(), icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().add("icon-button");
    bind(button, command);
    return button;
  }

  private static ToggleButton viewButton(Command command, Messages messages) {
    ToggleButton button = new ToggleButton(messages.text("header.view." + command.id().action()));
    button.setUserData(command.id());
    bind(button, command);
    button.visibleProperty().bind(command.present());
    button.managedProperty().bind(command.present());
    // The content decides which button is selected, not the click.
    button.setOnAction(event -> {
      button.setSelected(!button.isSelected());
      command.run();
    });
    return button;
  }

  private static void bind(ButtonBase button, Command command) {
    button.disableProperty().bind(command.disabled());
    button.setAccessibleText(command.title());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(event -> command.run());
  }
}
