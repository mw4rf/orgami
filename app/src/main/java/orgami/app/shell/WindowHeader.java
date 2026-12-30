package orgami.app.shell;

import java.util.List;
import javafx.beans.property.StringProperty;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.IndexRange;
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
 * of the view, search and capture. Every button is a command of the registry. A narrow window has
 * the search in a row of its own, {@link #searchRow}, which goes under this one.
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

  /** Another row of the header is under this one. */
  private static final PseudoClass FIRST_ROW = PseudoClass.getPseudoClass("first-row");

  /** What is beside the title elsewhere has a row of its own. */
  private static final PseudoClass OWN_ROW = PseudoClass.getPseudoClass("own-row");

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
  private final Messages messages;
  private final Label title = new Label();
  private final HBox switcher = new HBox();
  private final Button today;
  private final List<Button> steps;
  private final Button sidebar;
  private final Button inspector;
  private final List<ToggleButton> viewButtons;
  private final TextField search = new SpokenField();
  private final HBox tools;
  private final HBox searchRow = new HBox();
  private Arrangement.Views views = Arrangement.Views.ALL;

  WindowHeader(Commands commands, Messages messages) {
    this.commands = commands;
    this.messages = messages;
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

    today = new Button(messages.text("header.today"));
    today.getStyleClass().add("quiet-button");
    bind(today, commands.get(CommandId.GO_TODAY));

    sidebar = iconButton(CommandId.TOGGLE_SIDEBAR, Icon.SIDEBAR);
    inspector = iconButton(CommandId.TOGGLE_INSPECTOR, Icon.INSPECTOR);
    tools = new HBox(switcher, search);
    tools.getStyleClass().add("header-tools");
    searchRow.getStyleClass().add("header-tools");
    searchRow.pseudoClassStateChanged(OWN_ROW, true);
    showSearchRow(false);

    steps =
        List.of(
            iconButton(CommandId.GO_BACK, Icon.BACK),
            iconButton(CommandId.GO_FORWARD, Icon.FORWARD));
    getChildren()
        .addAll(
            sidebar,
            steps.getFirst(),
            today,
            steps.getLast(),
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
    widthProperty().subscribe(this::fit);
    title.fontProperty().subscribe(this::fit);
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

  /**
   * The row under this one, for the search field alone. It is no part of the title bar, where a
   * drag moves the window.
   */
  Node searchRow() {
    return searchRow;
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

  /** Offers the views that a layout asks for, and has the search field where it wants it. */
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
    boolean ownRow = arrangement.search() == Arrangement.SearchPlace.OWN_ROW;
    if (ownRow != searchRow.isVisible()) {
      moveSearch(ownRow);
    }
    today.setText(messages.text(ownRow ? "header.today.short" : "header.today"));
    fit();
  }

  /** The same field in another place: it keeps its text, and the keyboard with what is selected. */
  private void moveSearch(boolean ownRow) {
    boolean focused = search.isFocused();
    IndexRange selection = search.getSelection();
    boolean backwards = search.getCaretPosition() < search.getAnchor();
    (ownRow ? tools : searchRow).getChildren().remove(search);
    HBox.setHgrow(search, ownRow ? Priority.ALWAYS : null);
    (ownRow ? searchRow : tools).getChildren().add(search);
    showSearchRow(ownRow);
    if (focused) {
      search.requestFocus();
      search.selectRange(
          backwards ? selection.getEnd() : selection.getStart(),
          backwards ? selection.getStart() : selection.getEnd());
    }
  }

  private void showSearchRow(boolean shown) {
    searchRow.setVisible(shown);
    searchRow.setManaged(shown);
    // Nothing is left in them, not even their margin.
    tools.setVisible(!shown);
    tools.setManaged(!shown);
    pseudoClassStateChanged(FIRST_ROW, shown);
  }

  /** Has the button of a drawer look pressed while it is open; null if none is. */
  void showDrawer(ThreePanes.Side open) {
    sidebar.pseudoClassStateChanged(SELECTED, open == ThreePanes.Side.SIDEBAR);
    inspector.pseudoClassStateChanged(SELECTED, open == ThreePanes.Side.INSPECTOR);
  }

  private void fit() {
    showSwitcher();
    showSteps();
  }

  /**
   * In the narrowest windows, whose own buttons are in the same row, no button is cut: the previous
   * and the next page are left to the menu and to the shortcuts.
   */
  private void showSteps() {
    boolean shown = true;
    if (searchRow.isVisible() && getWidth() > 0) {
      applyCss();
      double buttons = snappedLeftInset() + snappedRightInset();
      for (Node child : getChildren()) {
        if (child instanceof Button) {
          buttons += Math.ceil(child.prefWidth(-1)) + getSpacing();
        }
      }
      shown = buttons <= getWidth();
    }
    for (Button step : steps) {
      step.setVisible(shown);
      step.setManaged(shown);
    }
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
