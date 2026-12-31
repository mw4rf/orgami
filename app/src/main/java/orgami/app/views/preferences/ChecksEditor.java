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

  /** Makes a box without a text: the title of the setting is beside it. */
  static ChecksEditor flag() {
    return new ChecksEditor(List.of(), List.of(new CheckBox()));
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
  void setName(String title) {
    for (CheckBox box : boxes) {
      box.setAccessibleText(words.isEmpty() ? title : box.getText() + ", " + title);
    }
  }

  @Override
  void setHelp(String text) {
    boxes.forEach(box -> box.setAccessibleHelp(text));
  }

  @Override
  double leastWidth() {
    return Math.ceil(boxes.stream().mapToDouble(box -> box.prefWidth(-1)).max().orElse(0));
  }

  /** Ticks the only box, or takes the tick away, as a click on it does. */
  void toggle() {
    if (words.isEmpty() && !boxes.getFirst().isDisabled()) {
      boxes.getFirst().fire();
    }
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
