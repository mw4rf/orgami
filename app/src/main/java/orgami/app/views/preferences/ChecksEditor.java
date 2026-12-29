package orgami.app.views.preferences;

import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Control;
import javafx.scene.layout.FlowPane;
import orgami.app.i18n.Messages;

/** Boxes to check: one for a key that is true or false, or one for each word of a list. */
final class ChecksEditor extends FieldEditor {
  private final List<String> words;
  private final List<CheckBox> boxes;
  private final FlowPane pane = new FlowPane();

  private ChecksEditor(List<String> words, List<CheckBox> boxes) {
    this.words = words;
    this.boxes = boxes;
    pane.getStyleClass().add("preference-checks");
    pane.getChildren().setAll(boxes);
    // Told for the clicks and the keys of the user only.
    boxes.forEach(box -> box.setOnAction(_ -> commit(value())));
  }

  static ChecksEditor flag(String label) {
    return new ChecksEditor(List.of(), List.of(new CheckBox(label)));
  }

  static ChecksEditor list(Field.Checks checks, Messages messages) {
    return new ChecksEditor(
        checks.words(),
        checks.words().stream()
            .map(word ->
                new CheckBox(messages.text("preferences.choice." + checks.set() + "." + word)))
            .toList());
  }

  private Object value() {
    if (words.isEmpty()) {
      return boxes.getFirst().isSelected();
    }
    return words.stream().filter(word -> boxes.get(words.indexOf(word)).isSelected()).toList();
  }

  List<CheckBox> boxes() {
    return boxes;
  }

  @Override
  Node node() {
    return pane;
  }

  @Override
  Control control() {
    return boxes.getFirst();
  }

  @Override
  void show(Object value) {
    if (value instanceof Boolean flag) {
      boxes.getFirst().setSelected(flag);
    } else {
      for (int i = 0; i < words.size(); i++) {
        boxes.get(i).setSelected(((List<?>) value).contains(words.get(i)));
      }
    }
  }
}
