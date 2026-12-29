package orgami.app.controls;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** What a pane shows instead of its content: nothing there, not loaded yet, nothing found. */
public final class MessagePane extends VBox {
  /**
   * @param explanation may be empty
   * @param actions buttons under the text
   */
  public MessagePane(String title, String explanation, Node... actions) {
    getStyleClass().add("message-pane");
    Label heading = new Label(title);
    heading.getStyleClass().add("message-title");
    heading.setWrapText(true);
    getChildren().add(heading);
    if (!explanation.isEmpty()) {
      Label text = new Label(explanation);
      text.getStyleClass().add("message-text");
      text.setWrapText(true);
      getChildren().add(text);
    }
    getChildren().addAll(actions);
  }
}
