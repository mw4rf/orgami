package orgami.app.shell;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableValue;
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
import javafx.scene.layout.Priority;
import javafx.scene.text.Text;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;
import orgami.engine.preferences.InterfacePreferences.HeaderView;

/**
 * The title of the page under the {@link TopBar}, with what the page can be moved by: the period
 * before and after, today, and the views of the calendar. Hidden while the page has no title.
 */
final class PageHead extends HBox {
  private static final List<CommandId> VIEWS =
      List.of(CommandId.SHOW_DAY, CommandId.SHOW_WEEK, CommandId.SHOW_MONTH);
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");

  private final List<ToggleButton> viewButtons;
  private final HBox views = new HBox();
  private final HBox steps;
  private final Button today;
  private final Button calendars;
  private final ObservableValue<String> title;
  private final Label name = new Label();

  /** Has the font of the title, to measure what is not shown. */
  private final Text ruler = new Text();

  /** What can stand for the title where it has no room, the longest first. */
  private List<String> shorter = List.of();

  /** Whether the page is one of the calendar. */
  private boolean inCalendar;

  PageHead(Commands commands, Messages messages, ObservableValue<String> title) {
    getStyleClass().add("page-head");
    this.title = title;
    name.getStyleClass().add("page-title");
    title.subscribe(text -> {
      name.setText(text);
      // Whatever form of it is shown.
      name.setAccessibleText(text);
    });
    ruler.fontProperty().bind(name.fontProperty());
    name.setMinWidth(0);
    name.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(name, Priority.ALWAYS);

    viewButtons = VIEWS.stream().map(id -> viewButton(commands.get(id), messages)).toList();
    views.getStyleClass().add("page-views");
    views.setAccessibleRole(AccessibleRole.TOOL_BAR);
    views.setAccessibleText(messages.text("header.views"));
    views.getChildren().setAll(viewButtons);
    views.setMinWidth(USE_PREF_SIZE);

    Command back = commands.get(CommandId.GO_BACK);
    today = new Button(messages.text("header.today"));
    today.getStyleClass().add("quiet-button");
    bind(today, commands.get(CommandId.GO_TODAY));
    steps =
        new HBox(
            iconButton(back, Icon.BACK),
            iconButton(commands.get(CommandId.GO_FORWARD), Icon.FORWARD));
    steps.getStyleClass().add("page-steps");
    steps.setMinWidth(USE_PREF_SIZE);
    steps.visibleProperty().bind(Bindings.not(back.disabled()));
    steps.managedProperty().bind(steps.visibleProperty());
    today.setMinWidth(USE_PREF_SIZE);
    today.visibleProperty().bind(steps.visibleProperty());
    today.managedProperty().bind(steps.visibleProperty());

    calendars = iconButton(commands.get(CommandId.CALENDARS), Icon.CALENDARS);
    calendars.setAccessibleText(messages.text("calendars.title"));
    calendars.setMinWidth(USE_PREF_SIZE);

    getChildren().addAll(steps, name, today, views, calendars);
    setMinWidth(0);
    select(null);
  }

  /** Has the buttons of these views only, among those that it has. */
  void offer(List<HeaderView> wanted) {
    views
        .getChildren()
        .setAll(
            viewButtons.stream()
                .filter(button ->
                    wanted.stream()
                        .anyMatch(view -> WindowHeader.command(view) == button.getUserData()))
                .toList());
    requestLayout();
  }

  /** Marks the view that the page is; null if it is none of the calendar. */
  void select(CommandId kind) {
    CommandId view = kind == CommandId.SHOW_THREE_DAYS ? CommandId.SHOW_DAY : kind;
    for (ToggleButton button : viewButtons) {
      button.setSelected(button.getUserData() == view);
    }
    inCalendar = WindowHeader.isOfCalendar(kind);
    calendars.setVisible(inCalendar);
    calendars.setManaged(inCalendar);
    requestLayout();
  }

  /** The button of the other calendars, in sight on a page of the calendar only. */
  Button calendars() {
    return calendars;
  }

  /**
   * Gives shorter forms of the title, the longest first.
   *
   * @param isToday whether the title is that of today alone
   */
  void setShorter(List<String> forms, boolean isToday) {
    shorter = List.copyOf(forms);
    name.pseudoClassStateChanged(TODAY, isToday);
    requestLayout();
  }

  /**
   * The title is in the longest form that has room. The views are in the menu too: they give way to
   * the steps, and to a title that has no form short enough beside them.
   */
  @Override
  protected void layoutChildren() {
    double others =
        snappedLeftInset()
            + snappedRightInset()
            + (steps.isManaged() ? steps.prefWidth(-1) + today.prefWidth(-1) : 0);
    boolean there =
        inCalendar
            && !views.getChildren().isEmpty()
            && others * 2 + views.prefWidth(-1) <= getWidth();
    double room =
        getWidth()
            - others
            - (steps.isManaged() ? 2 : 0) * getSpacing()
            - (calendars.isManaged() ? calendars.prefWidth(-1) + getSpacing() : 0);
    double beside = room - views.prefWidth(-1) - getSpacing();
    there &= shorter.isEmpty() || form(beside).isPresent();
    String shown =
        form(there ? beside : room)
            .orElseGet(() -> shorter.isEmpty() ? title.getValue() : shorter.getLast());
    if (!name.getText().equals(shown)) {
      name.setText(shown);
    }
    if (views.isManaged() != there) {
      views.setVisible(there);
      views.setManaged(there);
    }
    super.layoutChildren();
  }

  /** Returns the longest form of the title that has room in a width. */
  private Optional<String> form(double width) {
    return Stream.concat(Stream.of(title.getValue()), shorter.stream())
        .filter(text -> {
          ruler.setText(text);
          double insets = name.snappedLeftInset() + name.snappedRightInset();
          return Math.ceil(ruler.getLayoutBounds().getWidth()) + insets + 1 <= width;
        })
        .findFirst();
  }

  private static Button iconButton(Command command, Icon icon) {
    Node drawing = icon.node();
    Button button = new Button(command.title(), drawing);
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(USE_PREF_SIZE);
    button.getStyleClass().add("icon-button");
    bind(button, command);
    return button;
  }

  private static ToggleButton viewButton(Command command, Messages messages) {
    ToggleButton button = new ToggleButton(messages.text("header.view." + command.id().action()));
    button.setUserData(command.id());
    bind(button, command);
    // The page decides which button is selected, not the click.
    button.setOnAction(_ -> {
      button.setSelected(!button.isSelected());
      command.run();
    });
    return button;
  }

  private static void bind(ButtonBase button, Command command) {
    button.disableProperty().bind(command.disabled());
    button.setAccessibleText(command.title());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(_ -> command.run());
  }
}
