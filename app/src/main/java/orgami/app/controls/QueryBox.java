package orgami.app.controls;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import orgami.app.i18n.Messages;
import orgami.engine.query.QueryError;

/**
 * A field for a query at work: it asks for a search when the user stops typing, or at once with
 * Enter, which goes on to the results as the arrow down does. Escape ends the search, as an empty
 * field does. Used on the JavaFX Application Thread.
 */
public final class QueryBox {
  /** Shorter than a pause to think, longer than the time between two keys. */
  private static final Duration PAUSE = Duration.millis(200);

  private final TextField field;
  private final Messages messages;
  private final QueryNote note;
  private final PauseTransition pause = new PauseTransition(PAUSE);

  private Runnable onTyping = () -> {};
  private Consumer<String> onSearch = _ -> {};
  private Runnable onResults = () -> {};
  private Runnable onEnd = () -> {};
  private Runnable onLeave = () -> {};
  private boolean setting;

  public QueryBox(TextField field, StackPane overlay, Messages messages) {
    this.field = field;
    this.messages = messages;
    this.note = new QueryNote(field, overlay);
    pause.setOnFinished(_ -> onSearch.accept(field.getText()));
    field.textProperty().addListener((_, _, _) -> textChanged());
    field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
  }

  /** The text has changed: what is being computed is of no use any more. */
  public void setOnTyping(Runnable action) {
    onTyping = action;
  }

  public void setOnSearch(Consumer<String> action) {
    onSearch = action;
  }

  /** The user wants to go to the results of the search just asked for. */
  public void setOnResults(Runnable action) {
    onResults = action;
  }

  public void setOnEnd(Runnable action) {
    onEnd = action;
  }

  /** The user leaves the field. */
  public void setOnLeave(Runnable action) {
    onLeave = action;
  }

  public String text() {
    return field.getText();
  }

  /** Puts the text of the page shown in the field, unless the user is typing another one. */
  public void show(String text) {
    if (pause.getStatus() == PauseTransition.Status.RUNNING) {
      return;
    }
    if (!text.equals(field.getText())) {
      setting = true;
      field.setText(text);
      setting = false;
    }
    if (text.isEmpty()) {
      note.hide();
    }
  }

  /** Forgets the search that was about to be asked for. */
  public void stop() {
    pause.stop();
  }

  /** Shows what is wrong in the text, and where. */
  public void mark(Optional<QueryError> problem) {
    problem.ifPresentOrElse(
        error ->
            note.show(
                messages.text(
                    "search.problem", messages.text(error.kind().key()), error.offset() + 1),
                error.offset(),
                error.length()),
        note::hide);
  }

  private void textChanged() {
    if (setting) {
      return;
    }
    note.hide();
    onTyping.run();
    if (field.getText().isBlank()) {
      stop();
      onEnd.run();
    } else {
      pause.playFromStart();
    }
  }

  private void keyPressed(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    boolean results = event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.DOWN;
    if (results && !field.getText().isBlank()) {
      stop();
      onSearch.accept(field.getText());
      onResults.run();
    } else if (event.getCode() == KeyCode.ESCAPE) {
      field.clear();
      onLeave.run();
    } else {
      return;
    }
    event.consume();
  }
}
