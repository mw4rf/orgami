package orgami.app.shell;

import java.util.ArrayList;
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
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.SpokenField;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.theme.Icon;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.InterfacePreferences.HeaderView;

/**
 * The content of the title bar, or of the toolbar under it: navigation, title of the view, choice
 * of the view, search and capture. Every button is a command of the registry. A narrow window has
 * the search in a row of its own, {@link #searchRow}, which goes under this one.
 *
 * <p>Where there is not room for all of it, the search field is made shorter first; then the choice
 * of the view is left to the menu and to the shortcuts; the title is cut last. Where the search has
 * a row of its own, the previous and the next page are left to the menu, then today; no button is
 * cut.
 */
final class WindowHeader extends HBox {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  /** Another row of the header is under this one. */
  private static final PseudoClass FIRST_ROW = PseudoClass.getPseudoClass("first-row");

  /** What is beside the title elsewhere has a row of its own. */
  private static final PseudoClass OWN_ROW = PseudoClass.getPseudoClass("own-row");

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
  private final Button capture;
  private final Button calendars;

  /** Whether the page is one of the calendar, which the button of the calendars is for. */
  private boolean inCalendar;

  private final List<ToggleButton> viewButtons;
  private final TextField search = new SpokenField();
  private final HBox tools;
  private final HBox searchRow = new HBox();
  private Arrangement.Views views = Arrangement.Views.ALL;

  /** Whether the search field is in the row under this one. */
  private boolean ownRow;

  /** Whether the layout has a page with a field of its own for the search. */
  private boolean onPage;

  /** What the choice of the view was last fitted to. */
  private Fitted fitted;

  /** The least width of the header that has the choice of the view, as {@link #widthForViews}. */
  private double widthForViews;

  /** The width of the longest title of a day in the font of the title. */
  private double longestTitle;

  private record Fitted(
      double width,
      String title,
      Font font,
      List<Node> choice,
      boolean ownRow,
      boolean inCalendar,
      DatePreferences dates) {}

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
    showSearchRow();

    steps =
        List.of(
            iconButton(CommandId.GO_BACK, Icon.BACK),
            iconButton(CommandId.GO_FORWARD, Icon.FORWARD));
    capture = iconButton(CommandId.CAPTURE, Icon.ADD);
    calendars = iconButton(CommandId.CALENDARS, Icon.CALENDARS);
    calendars.setAccessibleText(messages.text("calendars.title"));
    show(List.of(calendars), false);
    getChildren()
        .addAll(
            sidebar,
            steps.getFirst(),
            today,
            steps.getLast(),
            title,
            calendars,
            tools,
            capture,
            inspector);
    getChildren().stream()
        .filter(ButtonBase.class::isInstance)
        .forEach(button -> ((Region) button).setMinWidth(Region.USE_PREF_SIZE));
    switcher.setMinWidth(Region.USE_PREF_SIZE);
    // The switcher goes while the window is laid out, too late for the minimum to be computed
    // again:
    // a narrow window would keep room for it.
    setMinWidth(0);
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
    inCalendar = isOfCalendar(kind);
    requestLayout();
  }

  /** Whether the view that a command shows is one of the calendar; null is of none. */
  static boolean isOfCalendar(CommandId kind) {
    return kind != null && kind != CommandId.SHOW_DAY_NOTE;
  }

  /** The button of the other calendars, in sight on a page of the calendar only. */
  Button calendars() {
    return calendars;
  }

  /** Returns the command that shows a view. */
  static CommandId command(HeaderView view) {
    return switch (view) {
      case DAY -> CommandId.SHOW_DAY;
      case WEEK -> CommandId.SHOW_WEEK;
      case MONTH -> CommandId.SHOW_MONTH;
      case YEAR -> CommandId.SHOW_YEAR;
      case LIST -> CommandId.SHOW_LIST;
      case DAY_NOTE -> CommandId.SHOW_DAY_NOTE;
    };
  }

  /**
   * Offers the views that a layout asks for, and has the search field where it wants it, and the
   * buttons of the side panes at the side where these are.
   *
   * @param offered the views that the user wants among them
   */
  void arrange(Arrangement arrangement, List<HeaderView> offered) {
    views = arrangement.views();
    switcher
        .getChildren()
        .setAll(
            viewButtons.stream()
                .filter(button ->
                    views != Arrangement.Views.PERIODS || PERIODS.contains(button.getUserData()))
                .filter(button ->
                    offered.stream().anyMatch(view -> command(view) == button.getUserData()))
                .toList());
    arrangeSides(arrangement);
    onPage = arrangement.search() == Arrangement.SearchPlace.ON_PAGE;
    boolean wanted = arrangement.search() != Arrangement.SearchPlace.IN_ROW;
    if (wanted != ownRow) {
      moveSearch(wanted);
    }
    showSearchRow();
    today.setText(messages.text(ownRow ? "header.today.short" : "header.today"));
    requestLayout();
  }

  private void arrangeSides(Arrangement arrangement) {
    boolean right = arrangement.sidebarEdge() == Arrangement.Edge.RIGHT;
    // Side by side with the content, the inspector is on the other side; as a drawer it never is.
    boolean swapped = right && arrangement.sides() == Arrangement.Sides.DOCKED;
    sidebar.getGraphic().setScaleX(right ? -1 : 1);
    inspector.getGraphic().setScaleX(swapped ? -1 : 1);
    List<Node> parts = new ArrayList<>();
    if (!right || swapped) {
      parts.add(swapped ? inspector : sidebar);
    }
    parts.addAll(
        List.of(steps.getFirst(), today, steps.getLast(), title, calendars, tools, capture));
    if (!swapped) {
      parts.add(inspector);
    }
    if (right) {
      parts.add(sidebar);
    }
    if (!getChildren().equals(parts)) {
      // None of them leaves the window, so that the keyboard stays where it is.
      parts.forEach(Node::toFront);
    }
  }

  /** The same field in another place: it keeps its text, and the keyboard with what is selected. */
  private void moveSearch(boolean wanted) {
    ownRow = wanted;
    boolean focused = search.isFocused();
    IndexRange selection = search.getSelection();
    boolean backwards = search.getCaretPosition() < search.getAnchor();
    (ownRow ? tools : searchRow).getChildren().remove(search);
    HBox.setHgrow(search, ownRow ? Priority.ALWAYS : null);
    (ownRow ? searchRow : tools).getChildren().add(search);
    showSearchRow();
    if (focused) {
      search.requestFocus();
      search.selectRange(
          backwards ? selection.getEnd() : selection.getStart(),
          backwards ? selection.getStart() : selection.getEnd());
    }
  }

  private void showSearchRow() {
    boolean shown = ownRow && !onPage;
    searchRow.setVisible(shown);
    searchRow.setManaged(shown);
    // Nothing is left in them, not even their margin.
    tools.setVisible(!ownRow);
    tools.setManaged(!ownRow);
    pseudoClassStateChanged(FIRST_ROW, ownRow);
  }

  /** Gives the keyboard to the search field; a layout whose search is a page does not use it. */
  void startSearch() {
    search.requestFocus();
    search.selectAll();
  }

  /** Has the button of a drawer look pressed while it is open; null if none is. */
  void showDrawer(ThreePanes.Side open) {
    sidebar.pseudoClassStateChanged(SELECTED, open == ThreePanes.Side.SIDEBAR);
    inspector.pseudoClassStateChanged(SELECTED, open == ThreePanes.Side.INSPECTOR);
  }

  @Override
  protected void layoutChildren() {
    Fitted now =
        new Fitted(
            getWidth(),
            title.getText(),
            title.getFont(),
            switcher.getChildren().stream().filter(Node::isManaged).toList(),
            ownRow,
            inCalendar,
            messages.dates());
    if (!now.equals(fitted)) {
      if (fitted == null
          || !now.font().equals(fitted.font())
          || !now.dates().equals(fitted.dates())) {
        longestTitle =
            widthOf(DateWords.widestTitle(messages, text -> widthOf(text, now.font())), now.font());
      }
      fitted = now;
      fit();
    }
    super.layoutChildren();
  }

  private static double widthOf(String text, Font font) {
    Text measured = new Text(text);
    measured.setFont(font);
    return measured.getLayoutBounds().getWidth();
  }

  /**
   * The width from which the choice of the view is there, beside the title as it is and the search
   * field at its shortest. Only for a layout that has the choice, once it is laid out.
   */
  double widthForViews() {
    return widthForViews;
  }

  private void fit() {
    double always = snappedLeftInset() + snappedRightInset();
    for (Node child : getChildren()) {
      if (child instanceof Button button
          && button != today
          && button != calendars
          && !steps.contains(button)) {
        always += widthOf(button);
      }
    }
    double withToday = always + widthOf(today);
    double others = withToday + steps.stream().mapToDouble(this::widthOf).sum();
    // In the narrowest windows, whose own buttons are in the same row, no button is cut: what the
    // menu and the shortcuts have too gives way.
    show(steps, !ownRow || others <= getWidth());
    show(List.of(today), !ownRow || withToday <= getWidth());
    // Its room is kept on every page: the choice of the view does not come and go with it.
    double withCalendars = others + widthOf(calendars);
    show(List.of(calendars), inCalendar && (!ownRow || withCalendars <= getWidth()));
    if (ownRow) {
      show(List.of(switcher), false);
      title.setMinWidth(0);
      return;
    }
    double besideTitle =
        withCalendars
            + getSpacing()
            + tools.snappedLeftInset()
            + tools.snappedRightInset()
            + search.minWidth(-1);
    double choice = styledWidth(switcher) + tools.getSpacing();
    double whole = Math.ceil(title.prefWidth(-1));
    // The same for each day: the choice does not come and go with the title.
    double wanted =
        Math.max(
            whole, Math.ceil(longestTitle) + title.snappedLeftInset() + title.snappedRightInset());
    widthForViews = besideTitle + choice + wanted;
    boolean any = switcher.getChildren().stream().anyMatch(Node::isManaged);
    boolean shown = any && views != Arrangement.Views.NONE && widthForViews <= getWidth();
    show(List.of(switcher), shown);
    // With the choice, the room of the longest title, or the choice would move with the title.
    title.setMinWidth(shown ? wanted : Math.clamp(getWidth() - besideTitle, 0, whole));
  }

  /** The room that a button takes in the row. */
  private double widthOf(Button button) {
    double width = button.isVisible() ? Math.ceil(button.prefWidth(-1)) : styledWidth(button);
    return width + getSpacing();
  }

  /** What is not in sight has no style yet, and another width. */
  private static double styledWidth(Region node) {
    boolean visible = node.isVisible();
    node.setVisible(true);
    node.applyCss();
    node.autosize();
    node.layout();
    node.setVisible(visible);
    return Math.ceil(node.prefWidth(-1));
  }

  private static void show(List<? extends Node> nodes, boolean shown) {
    for (Node node : nodes) {
      node.setVisible(shown);
      node.setManaged(shown);
    }
  }

  private Button iconButton(CommandId id, Icon icon) {
    Command command = commands.get(id);
    Button button = new Button(command.title(), icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().add("icon-button");
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(Region.USE_PREF_SIZE);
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
