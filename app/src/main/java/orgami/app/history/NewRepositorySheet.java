package orgami.app.history;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.engine.sync.NewRepository.Outcome;
import orgami.engine.sync.SyncFailure;

/**
 * Says what making a repository in the folder does, has it made once the user agrees, then says how
 * that ended. It cannot be closed while git works.
 */
public final class NewRepositorySheet extends VBox {
  /** Makes the repository, and gives the end; nothing if it could not be started. */
  @FunctionalInterface
  public interface Maker {
    void make(Consumer<Optional<Outcome>> done);
  }

  private final Messages messages;
  private final Runnable onClose;
  private final VBox texts = new VBox();
  private final Button create;
  private final Button close;
  private boolean working;

  /**
   * @param folder where it is made, as the user knows it
   * @param maker called once at most
   * @param onClose called when the user has done with the sheet
   */
  public NewRepositorySheet(Messages messages, String folder, Maker maker, Runnable onClose) {
    this.messages = messages;
    this.onClose = onClose;
    getStyleClass().addAll("sheet", "new-repository");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    texts.getStyleClass().add("new-repository-texts");
    say(
        label(messages.text("connection.create.where", folder), "sheet-question"),
        label(messages.text("connection.create.git"), "sheet-text"),
        label(messages.text("connection.create.first"), "sheet-text"),
        label(messages.text("connection.create.here-only"), "sheet-text"));
    create = new Button(messages.text("connection.create.do"));
    create.getStyleClass().add("primary-button");
    create.setOnAction(_ -> {
      working(true);
      say(label(messages.text("connection.create.running"), "sheet-text"));
      maker.make(this::show);
    });
    close = new Button(messages.text("connection.create.cancel"));
    close.setOnAction(_ -> onClose.run());
    FlowPane actions = new FlowPane(create, close);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(label(messages.text("connection.create.title"), "sheet-title"), texts, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            if (!working) {
              onClose.run();
            }
          }
        });
  }

  private void show(Optional<Outcome> outcome) {
    working(false);
    create.setVisible(false);
    create.setManaged(false);
    close.setText(messages.text("connection.create.close"));
    if (outcome.isEmpty()) {
      say(label(messages.text("connection.create.not-started"), "sheet-question"));
    } else {
      switch (outcome.get()) {
        case Outcome.Made(int files) ->
            say(
                label(
                    files == 0
                        ? messages.text("connection.create.made-empty")
                        : messages.count("connection.create.made", files),
                    "sheet-question"),
                label(messages.text("connection.create.remote"), "sheet-text"));
        case Outcome.InRepository _ ->
            say(label(messages.text("connection.create.in-repository"), "sheet-question"));
        case Outcome.DryRun _ ->
            say(label(messages.text("connection.create.dry-run"), "sheet-question"));
        case Outcome.Failed(boolean made, SyncFailure reason) -> {
          String name = reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
          say(
              label(
                  messages.text(
                      made ? "connection.create.no-version" : "connection.create.failed",
                      messages.text("sync.failure." + name)),
                  "sheet-question"),
              label(messages.text("sync.help." + name), "sheet-text"));
        }
      }
    }
    close.requestFocus();
  }

  private void working(boolean now) {
    working = now;
    create.setDisable(now);
    close.setDisable(now);
  }

  private void say(Label... lines) {
    texts.getChildren().setAll(lines);
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  /** Nothing is made by a key that was meant for something else. */
  @Override
  public void requestFocus() {
    close.requestFocus();
  }
}
