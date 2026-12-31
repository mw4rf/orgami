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

  /** Tells a screen reader whose value it is, where the control has no better name. */
  void setName(String title) {
    control().setAccessibleText(title);
  }

  /** Gives a screen reader what is said of the value. */
  void setHelp(String text) {
    control().setAccessibleHelp(text);
  }

  /** Returns the width without which a text would be cut; 0 for a control that can be narrow. */
  double leastWidth() {
    return 0;
  }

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
