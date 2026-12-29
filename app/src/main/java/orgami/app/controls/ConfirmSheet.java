package orgami.app.controls;

import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

/** Asks for a yes or a no. Enter presses the button that has the focus, Escape is no. */
public final class ConfirmSheet extends VBox {
  private final Button yes;
  private final Button refuse;
  private final FlowPane actions;
  private Consumer<Boolean> answer;

  /**
   * @param title the question
   * @param about the title of the entry
   * @param yes the name of the button that says yes
   * @param answer called once
   */
  public ConfirmSheet(
      String title, String about, String text, String yes, String no, Consumer<Boolean> answer) {
    this.answer = answer;
    this.yes = new Button(yes);
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    this.yes.getStyleClass().add("primary-button");
    this.yes.setAccessibleHelp(title + " " + text);
    this.yes.setOnAction(_ -> answer(true));
    refuse = new Button(no);
    refuse.setOnAction(_ -> answer(false));
    actions = new FlowPane(this.yes, refuse);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(title, "sheet-title"),
            label(about, "sheet-text"),
            label(text, "sheet-question"),
            actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(false);
          } else if (event.getCode() == KeyCode.ENTER) {
            // With a modifier it is a shortcut of the window, pressed once too often.
            event.consume();
            if (!event.isShortcutDown()) {
              actions.getChildren().stream()
                  .filter(Node::isFocused)
                  .map(Button.class::cast)
                  .findFirst()
                  .orElse(this.yes)
                  .fire();
            }
          }
        });
  }

  /**
   * Offers something else than a yes and a no, between them.
   *
   * @param action answers for the sheet
   */
  public void setOther(String name, Runnable action) {
    Button other = new Button(name);
    other.setOnAction(_ -> {
      answer = _ -> {};
      action.run();
    });
    actions.getChildren().add(1, other);
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    return label;
  }

  @Override
  public void requestFocus() {
    yes.requestFocus();
  }

  private void answer(boolean value) {
    Consumer<Boolean> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
