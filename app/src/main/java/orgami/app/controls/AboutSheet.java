package orgami.app.controls;

import java.util.List;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

/** Says which application this is, and which versions it runs with. Escape or Enter closes it. */
public final class AboutSheet extends VBox {
  private final Button close;

  /**
   * @param name the application
   * @param lines what there is to know of it, one under the other
   * @param closeName the name of the button
   */
  public AboutSheet(String name, List<String> lines, String closeName, Runnable closed) {
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    getChildren().add(label(name, "sheet-title"));
    lines.forEach(line -> getChildren().add(label(line, "sheet-text")));
    close = new Button(closeName);
    close.getStyleClass().add("primary-button");
    // With the button, a screen reader says the lines, which never have the focus.
    close.setAccessibleHelp(name + " " + String.join(", ", lines));
    close.setOnAction(_ -> closed.run());
    FlowPane actions = new FlowPane(close);
    actions.getStyleClass().add("sheet-actions");
    getChildren().add(actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE || event.getCode() == KeyCode.ENTER) {
            event.consume();
            closed.run();
          }
        });
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    return label;
  }

  @Override
  public void requestFocus() {
    close.requestFocus();
  }
}
