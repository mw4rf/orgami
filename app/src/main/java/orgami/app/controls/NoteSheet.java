package orgami.app.controls;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.engine.operations.NoteInput;

/** Asks for a note. Command-Enter saves it, Escape gives the whole change up. */
public final class NoteSheet extends VBox {
  private final TextArea text = new TextArea();
  private Consumer<Optional<NoteInput>> answer;

  /**
   * @param title what the note is for
   * @param about the title of the entry
   * @param optional whether the change can be made without a note
   * @param answer called once
   */
  public NoteSheet(
      Messages messages,
      String title,
      String about,
      boolean optional,
      Consumer<Optional<NoteInput>> answer) {
    this.answer = answer;
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label heading = new Label(title);
    heading.getStyleClass().add("sheet-title");
    heading.setWrapText(true);
    Label entry = new Label(about);
    entry.getStyleClass().add("sheet-text");
    entry.setWrapText(true);
    text.setAccessibleText(title);
    text.setWrapText(true);
    text.setPrefRowCount(5);

    Button save = new Button(messages.text("note.save"));
    save.getStyleClass().add("primary-button");
    save.setOnAction(_ -> save());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(save);
    actions.getStyleClass().add("sheet-actions");
    if (optional) {
      Button without = new Button(messages.text("note.without"));
      without.setOnAction(_ -> answer(Optional.of(new NoteInput.Cancelled())));
      actions.getChildren().add(without);
    }
    actions.getChildren().add(cancel);
    getChildren().addAll(heading, entry, text, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(Optional.empty());
          } else if (event.getCode() == KeyCode.ENTER && event.isShortcutDown()) {
            event.consume();
            save();
          }
        });
  }

  /** The field of the note. */
  public TextArea text() {
    return text;
  }

  @Override
  public void requestFocus() {
    text.requestFocus();
  }

  private void save() {
    answer(Optional.of(new NoteInput.Text(text.getText())));
  }

  private void answer(Optional<NoteInput> value) {
    Consumer<Optional<NoteInput>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
