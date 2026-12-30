package orgami.app.controls;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * Asks for the name of a file or a folder. It stays open with the reason as long as the name cannot
 * be taken. Enter takes the name, Escape changes nothing.
 */
public final class NameSheet extends VBox implements Naming {
  private final TextField name = new SpokenField();
  private final Label problem = new Label();
  private final BiConsumer<String, Naming> onName;
  private final int stem;
  private Consumer<Boolean> answer;

  /**
   * @param about where the file or the folder is, or will be
   * @param text what is in the field at first
   * @param stem how much of that is selected
   * @param onName receives each name that the user wants
   * @param answer called once, when the sheet is to close: whether a name was taken
   */
  public NameSheet(
      Messages messages,
      String title,
      String about,
      String yes,
      String text,
      int stem,
      BiConsumer<String, Naming> onName,
      Consumer<Boolean> answer) {
    this.onName = onName;
    this.stem = stem;
    this.answer = answer;
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    name.setText(text);
    name.setAccessibleText(messages.text("files.name"));
    name.setPromptText(messages.text("files.name"));
    name.textProperty().addListener((_, _, _) -> say(""));
    Button take = new Button(yes);
    take.getStyleClass().add("primary-button");
    take.setOnAction(_ -> take());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(false));
    FlowPane actions = new FlowPane(take, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            SheetLabels.of(title, "sheet-title"),
            SheetLabels.of(about, "sheet-text"),
            name,
            problem,
            actions);
    problem.getStyleClass().add("refusal-text");
    problem.setWrapText(true);
    problem.setMinHeight(USE_PREF_SIZE);
    say("");
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(false);
          } else if (event.getCode() == KeyCode.ENTER && !cancel.isFocused()) {
            // With a modifier it is a shortcut of the window, pressed once too often.
            event.consume();
            if (!event.isShortcutDown()) {
              take();
            }
          }
        });
  }

  /** Where the name is typed. */
  public TextField name() {
    return name;
  }

  @Override
  public void requestFocus() {
    name.requestFocus();
    name.selectRange(0, stem);
  }

  private void take() {
    onName.accept(name.getText(), this);
  }

  @Override
  public void refuse(String reason) {
    say(reason);
    name.requestFocus();
  }

  @Override
  public void done() {
    answer(true);
  }

  private void say(String text) {
    problem.setText(text);
    problem.setVisible(!text.isEmpty());
    problem.setManaged(!text.isEmpty());
    name.setAccessibleHelp(text);
  }

  private void answer(boolean value) {
    Consumer<Boolean> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
