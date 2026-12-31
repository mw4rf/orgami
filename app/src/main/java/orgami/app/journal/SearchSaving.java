package orgami.app.journal;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;

/**
 * Asks for the name of the view that a search becomes; hidden until it is opened. Used on the
 * JavaFX Application Thread.
 */
public final class SearchSaving extends VBox {
  private final Messages messages;
  private final ObservableBooleanValue savable;
  private final TextField name = new SpokenField();
  private final Label problem = new Label();
  private String notice = "";
  private Predicate<String> isTaken = _ -> false;
  private BiConsumer<String, Consumer<String>> onSave = (_, _) -> {};

  /**
   * @param savable whether there is a search that can be saved
   * @param onCancel the user gives up; the row is hidden already
   */
  public SearchSaving(Messages messages, ObservableBooleanValue savable, Runnable onCancel) {
    this.messages = messages;
    this.savable = savable;
    name.setPromptText(messages.text("search.save.name"));
    name.setAccessibleText(messages.text("search.save.name"));
    name.setOnAction(_ -> save());
    name.setPrefColumnCount(16);
    problem.getStyleClass().add("save-problem");
    problem.setWrapText(true);
    problem.setMaxWidth(Double.MAX_VALUE);
    problem.setMinHeight(Region.USE_PREF_SIZE);
    Button confirm = button("search.save.confirm", this::save);
    confirm
        .disableProperty()
        .bind(
            Bindings.createBooleanBinding(
                () -> !savable.get() || name.getText().isBlank(), savable, name.textProperty()));
    Button cancel =
        button(
            "search.save.cancel",
            () -> {
              close();
              onCancel.run();
            });
    HBox bar = new HBox(name, confirm, cancel);
    bar.getStyleClass().add("search-bar");
    getChildren().addAll(bar, problem);
    tell("");
    show(false);
  }

  /** Sets which names other views have. */
  public void setTaken(Predicate<String> value) {
    isTaken = value;
  }

  /** Receives the name, and what to tell why it could not be saved. */
  public void setOnSave(BiConsumer<String, Consumer<String>> action) {
    onSave = action;
  }

  public boolean isOpen() {
    return isVisible();
  }

  /**
   * Asks for a name.
   *
   * @param value what is to know of the view, or nothing
   */
  public void open(String value) {
    show(true);
    notice = value;
    tell(value);
    name.requestFocus();
  }

  /** Says something else of the view, unless there is a problem to tell. */
  public void setNotice(String value) {
    if (isOpen() && problem.getText().equals(notice)) {
      tell(value);
    }
    notice = value;
  }

  public void close() {
    show(false);
  }

  private void show(boolean value) {
    if (value != isVisible()) {
      name.clear();
    }
    notice = "";
    tell("");
    name.setDisable(false);
    setVisible(value);
    setManaged(value);
  }

  private void tell(String text) {
    problem.setText(text);
    problem.setVisible(!text.isEmpty());
    problem.setManaged(!text.isEmpty());
  }

  private void save() {
    String wanted = name.getText().strip();
    if (wanted.isEmpty() || !savable.get() || name.isDisabled()) {
      return;
    }
    if (isTaken.test(wanted)) {
      tell(messages.text("search.save.taken"));
      return;
    }
    tell("");
    name.setDisable(true);
    onSave.accept(
        wanted,
        reason -> {
          name.setDisable(false);
          tell(messages.text("search.save.failed", reason));
          name.requestFocus();
        });
  }

  private Button button(String key, Runnable action) {
    Button button = new Button(messages.text(key));
    button.setMinWidth(Region.USE_PREF_SIZE);
    button.setOnAction(_ -> action.run());
    return button;
  }
}
