package orgami.app.shell;

import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableValue;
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
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * The title of the page under the {@link TopBar}, with what the page can be moved by: the period
 * before and after, today, and the views of the calendar. Hidden while the page has no title.
 */
final class PageHead extends HBox {
  private static final List<CommandId> VIEWS =
      List.of(CommandId.SHOW_DAY, CommandId.SHOW_WEEK, CommandId.SHOW_MONTH);

  private final List<ToggleButton> viewButtons;
  private final HBox views = new HBox();
  private final HBox steps;
  private final Button today;

  /** Whether the page is one of the calendar. */
  private boolean inCalendar;

  PageHead(Commands commands, Messages messages, ObservableValue<String> title) {
    getStyleClass().add("page-head");
    Label name = new Label();
    name.getStyleClass().add("page-title");
    name.textProperty().bind(title);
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

    getChildren().addAll(steps, name, today, views);
    setMinWidth(0);
    select(null);
  }

  /** Marks the view that the page is; null if it is none of the calendar. */
  void select(CommandId kind) {
    CommandId view = kind == CommandId.SHOW_THREE_DAYS ? CommandId.SHOW_DAY : kind;
    for (ToggleButton button : viewButtons) {
      button.setSelected(button.getUserData() == view);
    }
    inCalendar = kind != null && kind != CommandId.SHOW_DAY_NOTE;
    requestLayout();
  }

  /** The views are in the menu too: they give way to the title and to the steps. */
  @Override
  protected void layoutChildren() {
    double others =
        snappedLeftInset()
            + snappedRightInset()
            + (steps.isManaged() ? steps.prefWidth(-1) + today.prefWidth(-1) : 0);
    boolean there = inCalendar && others * 2 + views.prefWidth(-1) <= getWidth();
    if (views.isManaged() != there) {
      views.setVisible(there);
      views.setManaged(there);
    }
    super.layoutChildren();
  }

  private static Button iconButton(Command command, Icon icon) {
    Node drawing = icon.node();
    Button button = new Button(command.title(), drawing);
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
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
