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
  private final TextArea text = new SpokenArea();
  private final FlowPane actions;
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
    text.setAccessibleHelp(messages.text("text.leave"));
    Label leave = new Label(messages.text("text.leave"));
    leave.getStyleClass().add("text-leave");

    Button save = new Button(messages.text("note.save"));
    save.getStyleClass().add("primary-button");
    save.setOnAction(_ -> save());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    Button without = new Button(messages.text("note.without"));
    without.setOnAction(_ -> answer(Optional.of(new NoteInput.Cancelled())));
    actions = new FlowPane(save, cancel);
    if (optional) {
      actions.getChildren().add(1, without);
    }
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, entry, text, leave, actions);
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

  /**
   * Says that the change was refused with this note, which is there again to be saved or copied.
   *
   * @param reason why
   */
  public void showRefused(String typed, String reason) {
    text.setText(typed);
    text.positionCaret(typed.length());
    text.setAccessibleHelp(reason + ". " + text.getAccessibleHelp());
    Label why = new Label(reason);
    why.getStyleClass().add("refusal-text");
    why.setWrapText(true);
    why.setMinHeight(USE_PREF_SIZE);
    getChildren().add(2, why);
  }

  /**
   * Adds a button for a change that only the policy refuses.
   *
   * @param action receives the note, in place of the answer
   */
  public void setOnAnyway(String name, Consumer<NoteInput.Text> action) {
    Button anyway = new Button(name);
    anyway.setOnAction(_ -> {
      answer = _ -> {};
      action.accept(new NoteInput.Text(text.getText()));
    });
    actions.getChildren().add(1, anyway);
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
