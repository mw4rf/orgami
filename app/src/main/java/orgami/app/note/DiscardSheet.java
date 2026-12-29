package orgami.app.note;

import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * Asks what becomes of a text that is not in the file when its page is left: it is edited further,
 * or lost. Enter presses the button that has the focus, at first the one that loses nothing; Escape
 * loses nothing either.
 */
public final class DiscardSheet extends VBox {
  private final Button keep = new Button();
  private Consumer<Boolean> answer;

  /**
   * @param about the title of the entry
   * @param reason why the text is not saved
   * @param answer called once, with whether the text is given up
   */
  public DiscardSheet(Messages messages, String about, String reason, Consumer<Boolean> answer) {
    this.answer = answer;
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    String title = messages.text("note-editor.leave.title");
    keep.setText(messages.text("note-editor.leave.keep"));
    keep.getStyleClass().add("primary-button");
    keep.setAccessibleHelp(title + " " + reason);
    keep.setOnAction(_ -> answer(false));
    Button discard = new Button(messages.text("note-editor.leave.discard"));
    discard.setOnAction(_ -> answer(true));
    FlowPane actions = new FlowPane(keep, discard);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(title, "sheet-title"),
            label(about, "sheet-text"),
            label(reason, "sheet-question"),
            actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(false);
          } else if (event.getCode() == KeyCode.ENTER) {
            event.consume();
            if (!event.isShortcutDown()) {
              answer(discard.isFocused());
            }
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
    keep.requestFocus();
  }

  private void answer(boolean value) {
    Consumer<Boolean> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
