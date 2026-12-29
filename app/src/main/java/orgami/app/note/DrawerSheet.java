package orgami.app.note;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;

/** Asks for the name of a new drawer. Enter takes it, Escape gives up. */
public final class DrawerSheet extends VBox {
  private final TextField name = new SpokenField();
  private Consumer<Optional<String>> answer;

  /**
   * @param answer called once; nothing if the user gives up
   */
  public DrawerSheet(Messages messages, Consumer<Optional<String>> answer) {
    this.answer = answer;
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label heading = new Label(messages.text("editor.drawer.title"));
    heading.getStyleClass().add("sheet-title");
    heading.setWrapText(true);
    name.setAccessibleText(messages.text("editor.drawer.name"));
    name.setPromptText(messages.text("editor.drawer.name"));
    Button insert = new Button(messages.text("editor.drawer.insert"));
    insert.getStyleClass().add("primary-button");
    insert.disableProperty().bind(name.textProperty().map(String::isBlank));
    insert.setOnAction(_ -> insert());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(insert, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, name, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(Optional.empty());
          } else if (event.getCode() == KeyCode.ENTER && name.isFocused()) {
            event.consume();
            insert();
          }
        });
  }

  /** The field of the name. */
  public TextField name() {
    return name;
  }

  @Override
  public void requestFocus() {
    name.requestFocus();
  }

  private void insert() {
    if (!name.getText().isBlank()) {
      answer(Optional.of(name.getText().strip()));
    }
  }

  private void answer(Optional<String> value) {
    Consumer<Optional<String>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
