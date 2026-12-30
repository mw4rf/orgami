package orgami.app.views.preferences;

import javafx.scene.Node;
import javafx.scene.control.Button;
import orgami.app.command.Command;

/** A button for a command of the main window that belongs to what a pane is about. */
final class CommandSection implements Section {
  private final Button button;

  /**
   * @param run what the button does
   */
  CommandSection(Command command, Runnable run) {
    button = new Button(command.title());
    button.disableProperty().bind(command.disabled());
    button.setOnAction(_ -> run.run());
  }

  @Override
  public Node node() {
    return button;
  }

  @Override
  public void refresh() {}

  @Override
  public void close() {
    button.disableProperty().unbind();
  }
}
