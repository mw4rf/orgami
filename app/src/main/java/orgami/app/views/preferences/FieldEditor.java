package orgami.app.views.preferences;

import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.control.Control;

/** The control that edits one value, given and taken as the file writes it. */
abstract class FieldEditor {
  private Consumer<Object> onCommit = _ -> {};

  /** Returns what the form shows. */
  abstract Node node();

  /** Returns the control that has the focus while the value is edited, the first one of several. */
  abstract Control control();

  /** Shows a value; to be ignored while the user is writing another one. */
  abstract void show(Object value);

  /** Tells what the user has chosen, or written and left. */
  final void setOnCommit(Consumer<Object> action) {
    onCommit = action;
  }

  final void commit(Object value) {
    onCommit.accept(value);
  }
}
