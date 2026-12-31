package orgami.app.shell;

import java.util.Locale;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/** How large the hours of the calendar are, between the buttons that change it. */
final class ZoomButtons extends HBox {
  private final Messages messages;
  private final Button reset = new Button();
  private final Command command;

  ZoomButtons(Messages messages, Commands commands) {
    this.messages = messages;
    this.command = commands.get(CommandId.RESET_ZOOM);
    getStyleClass().add("zoom-buttons");
    setMinWidth(USE_PREF_SIZE);
    setAccessibleRole(AccessibleRole.TOOL_BAR);
    setAccessibleText(messages.text("agenda.zoom"));
    reset.getStyleClass().addAll("quiet-button", "zoom-value");
    bind(reset, command);
    getChildren()
        .addAll(
            iconButton(commands.get(CommandId.ZOOM_OUT), Icon.REMOVE),
            reset,
            iconButton(commands.get(CommandId.ZOOM_IN), Icon.ADD));
  }

  /**
   * @param zoom 1 for the usual size
   */
  void show(double zoom) {
    String value = String.format(Locale.ROOT, "%d", Math.round(zoom * 100));
    reset.setText(messages.text("agenda.zoom.value", value));
    reset.setAccessibleText(command.title() + ", " + reset.getText());
  }

  private static Button iconButton(Command command, Icon icon) {
    Node drawing = icon.node();
    Button button = new Button(command.title(), drawing);
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(USE_PREF_SIZE);
    button.getStyleClass().add("icon-button");
    button.setAccessibleText(command.title());
    bind(button, command);
    return button;
  }

  private static void bind(Button button, Command command) {
    button.disableProperty().bind(command.disabled());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(_ -> command.run());
  }
}
