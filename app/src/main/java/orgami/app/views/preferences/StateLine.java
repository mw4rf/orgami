package orgami.app.views.preferences;

import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.Label;

/** A sentence that follows something outside the file; it is not there while it is empty. */
final class StateLine implements Section {
  private final ObservableValue<String> text;
  private final Label label = new Label();
  private final ChangeListener<String> listener = (_, _, _) -> refresh();

  /** Whether only what the file sets is shown, which this is not. */
  private boolean hidden;

  StateLine(ObservableValue<String> text) {
    this.text = text;
    label.getStyleClass().add("preference-text");
    label.setWrapText(true);
    label.managedProperty().bind(label.visibleProperty());
    text.addListener(listener);
    refresh();
  }

  @Override
  public Node node() {
    return label;
  }

  @Override
  public void refresh() {
    label.setText(text.getValue());
    label.setVisible(!hidden && !text.getValue().isEmpty());
  }

  @Override
  public boolean filter(boolean changedOnly) {
    hidden = changedOnly;
    refresh();
    return label.isVisible();
  }

  @Override
  public void close() {
    text.removeListener(listener);
  }
}
