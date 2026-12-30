package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * Says what changes with the place of a file or a folder, before it does, and offers to change the
 * title of a note with its name. Enter agrees, Escape changes nothing.
 */
public final class FileChangeSheet extends VBox {
  /**
   * What the user agrees to.
   *
   * @param title the new title; empty if it stays
   */
  public record Agreed(Optional<String> title) {
    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Agreed[]";
    }
  }

  private final CheckBox change = new CheckBox();
  private final TextField title = new SpokenField();
  private final Button yes;
  private Consumer<Optional<Agreed>> answer;

  /**
   * @param about the change of place
   * @param texts what goes with it
   * @param offered the title that goes with the new name, if the old one went with the old name
   * @param answer called once; with nothing if nothing is to be done
   */
  public FileChangeSheet(
      Messages messages,
      String heading,
      String about,
      List<String> texts,
      Optional<String> offered,
      String agree,
      Consumer<Optional<Agreed>> answer) {
    this.answer = answer;
    getStyleClass().add("sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    getChildren()
        .addAll(SheetLabels.of(heading, "sheet-title"), SheetLabels.of(about, "sheet-text"));
    texts.forEach(text -> getChildren().add(SheetLabels.of(text, "sheet-question")));
    yes = new Button(agree);
    yes.getStyleClass().add("primary-button");
    yes.setAccessibleHelp(String.join(" ", texts));
    yes.setOnAction(_ -> agree());
    if (offered.isPresent()) {
      change.setText(messages.text("files.title.change"));
      change.setWrapText(true);
      change.setSelected(true);
      title.setText(offered.get());
      title.setAccessibleText(messages.text("files.title.name"));
      title.disableProperty().bind(change.selectedProperty().not());
      yes.disableProperty()
          .bind(
              Bindings.createBooleanBinding(
                  () -> change.isSelected() && title.getText().isBlank(),
                  change.selectedProperty(),
                  title.textProperty()));
      getChildren().addAll(change, title);
    }
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(yes, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren().add(actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            answer(Optional.empty());
          } else if (event.getCode() == KeyCode.ENTER) {
            // With a modifier it is a shortcut of the window, pressed once too often.
            event.consume();
            if (!event.isShortcutDown() && cancel.isFocused()) {
              answer(Optional.empty());
            } else if (!event.isShortcutDown()) {
              agree();
            }
          }
        });
  }

  /** Whether the title changes too. */
  public CheckBox change() {
    return change;
  }

  /** The new title. */
  public TextField title() {
    return title;
  }

  @Override
  public void requestFocus() {
    yes.requestFocus();
  }

  private void agree() {
    if (!yes.isDisabled()) {
      answer(
          Optional.of(
              new Agreed(
                  change.isSelected() ? Optional.of(title.getText().strip()) : Optional.empty())));
    }
  }

  private void answer(Optional<Agreed> value) {
    Consumer<Optional<Agreed>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
