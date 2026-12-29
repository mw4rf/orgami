package orgami.app.controls;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * A text of a file that can be changed. What the user types is a draft; Enter, or leaving the
 * field, commits it, and Escape drops it. A commit is handed on and changes nothing here: the field
 * waits until it is shown the text that the file then has.
 */
public final class DraftField extends VBox {
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");

  private final TextField field = new SpokenField();
  private final Label problem = new Label();
  private final Messages messages;
  private final Function<String, Optional<String>> check;
  private final Consumer<String> commit;
  private Runnable onDropped = () -> {};
  private String value = "";
  private boolean editable;
  private boolean waiting;

  /**
   * @param name for a screen reader
   * @param check returns what is wrong with a text, to be shown under it; it is then not committed
   */
  public DraftField(
      Messages messages,
      String name,
      Function<String, Optional<String>> check,
      Consumer<String> commit) {
    this.messages = messages;
    this.check = check;
    this.commit = commit;
    getStyleClass().add("draft-field");
    field.setAccessibleText(name);
    problem.getStyleClass().add("field-problem");
    problem.setWrapText(true);
    problem.setMinHeight(USE_PREF_SIZE);
    getChildren().add(field);
    field.setOnAction(_ -> commit());
    field
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (!focused) {
            commit();
          }
        });
    field.addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE && !waiting && (isDraft() || isProblemShown())) {
            drop();
            event.consume();
          }
        });
  }

  /** Sets what is done after a draft is dropped. */
  public void setOnDropped(Runnable action) {
    onDropped = action;
  }

  /** Shows the text that the file has. A draft stays, with a remark if that text has changed. */
  public void show(String now, boolean editable) {
    boolean draft = isDraft() && !waiting;
    boolean changed = !now.equals(value);
    value = now;
    this.editable = editable;
    waiting(false);
    if (!draft || !editable) {
      field.setText(now);
      explain(Optional.empty());
    } else if (changed) {
      explain(Optional.of(messages.text("inspector.changed-below", now)));
    }
  }

  /** Commits the draft, if there is one that can be. */
  public void commit() {
    if (waiting || !editable) {
      return;
    }
    if (!isDraft()) {
      explain(Optional.empty());
      return;
    }
    Optional<String> wrong = check.apply(field.getText());
    explain(wrong);
    if (wrong.isEmpty()) {
      waiting(true);
      commit.accept(field.getText());
    }
  }

  /** Whether the user has typed something that is not committed. */
  public boolean isDraft() {
    return !field.getText().equals(value);
  }

  public TextField field() {
    return field;
  }

  /** Returns what is wrong with the draft, as it is shown. */
  public Optional<String> problem() {
    return isProblemShown() ? Optional.of(problem.getText()) : Optional.empty();
  }

  private boolean isProblemShown() {
    return getChildren().contains(problem);
  }

  private void drop() {
    field.setText(value);
    explain(Optional.empty());
    onDropped.run();
  }

  private void waiting(boolean waits) {
    waiting = waits;
    pseudoClassStateChanged(WAITING, waits);
    field.setEditable(editable && !waits);
    field.setDisable(!editable);
  }

  private void explain(Optional<String> wrong) {
    pseudoClassStateChanged(INVALID, wrong.isPresent());
    getChildren().remove(problem);
    wrong.ifPresent(text -> {
      problem.setText(text);
      getChildren().add(problem);
    });
    field.setAccessibleHelp(wrong.orElse(null));
  }
}
