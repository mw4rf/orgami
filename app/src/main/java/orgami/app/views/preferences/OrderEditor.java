package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Control;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * A list of some of a few words in the order that the user wants: a line for each word, with a box
 * to check and buttons that move it. The words that are not in the list have a line too.
 */
final class OrderEditor extends FieldEditor {
  /** A word with its nodes, which move together. */
  private final class Line {
    private final String word;
    private final CheckBox box;
    private final Button up;
    private final Button down;
    private final HBox node;

    Line(String word, String name, Messages messages) {
      this.word = word;
      box = new CheckBox(name);
      box.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(box, Priority.ALWAYS);
      box.setOnAction(_ -> commit(value()));
      up = button(Icon.UP, messages.text("preferences.order.up", name), -1);
      down = button(Icon.DOWN, messages.text("preferences.order.down", name), 1);
      node = new HBox(box, up, down);
      node.getStyleClass().add("preference-order-line");
    }

    private Button button(Icon icon, String name, int by) {
      Button button = new Button(null, icon.node());
      button.getStyleClass().add("icon-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      button.setMinHeight(Button.USE_PREF_SIZE);
      button.setTooltip(new Tooltip(name));
      button.setAccessibleText(name);
      button.setOnAction(_ -> move(this, by));
      return button;
    }
  }

  /** Those of the preferences, in the order of the program. */
  private final List<Line> all;

  private final List<Line> lines;
  private final VBox pane = new VBox();

  OrderEditor(Field.Order order, Messages messages) {
    all =
        order.words().stream()
            .map(word ->
                new Line(
                    word,
                    messages.text("preferences.choice." + order.set() + "." + word),
                    messages))
            .toList();
    lines = new ArrayList<>(all);
    pane.getStyleClass().add("preference-order");
    arrange();
  }

  private List<String> value() {
    return lines.stream().filter(line -> line.box.isSelected()).map(line -> line.word).toList();
  }

  private void move(Line line, int by) {
    int from = lines.indexOf(line);
    List<String> before = value();
    lines.remove(from);
    lines.add(from + by, line);
    arrange();
    // The line has been taken out for a moment, and its button may be at the end of its way.
    Button used = by < 0 ? line.up : line.down;
    (used.isDisabled() ? by < 0 ? line.down : line.up : used).requestFocus();
    // A word that is not in the list moves in the window only.
    if (!value().equals(before)) {
      commit(value());
    }
  }

  private void arrange() {
    pane.getChildren().setAll(lines.stream().map(line -> line.node).toList());
    lines.forEach(line -> {
      line.up.setDisable(line == lines.getFirst());
      line.down.setDisable(line == lines.getLast());
    });
  }

  /** Returns the words in the order of their lines, with those that are not in the list. */
  List<String> words() {
    return lines.stream().map(line -> line.word).toList();
  }

  CheckBox box(String word) {
    return line(word).box;
  }

  Button upButton(String word) {
    return line(word).up;
  }

  Button downButton(String word) {
    return line(word).down;
  }

  private Line line(String word) {
    return all.stream().filter(line -> line.word.equals(word)).findFirst().orElseThrow();
  }

  @Override
  Node node() {
    return pane;
  }

  @Override
  Control control() {
    return all.getFirst().box;
  }

  @Override
  void setName(String title) {
    all.forEach(line -> line.box.setAccessibleText(line.box.getText() + ", " + title));
  }

  @Override
  void setHelp(String text) {
    all.forEach(line -> line.box.setAccessibleHelp(text));
  }

  @Override
  double leastWidth() {
    return Math.ceil(all.stream().mapToDouble(line -> line.node.prefWidth(-1)).max().orElse(0));
  }

  @Override
  void show(Object value) {
    List<?> words = (List<?>) value;
    if (value().equals(words)) {
      return;
    }
    all.forEach(line -> line.box.setSelected(words.contains(line.word)));
    // Those that are not in the list are last.
    List<Line> wanted =
        Stream.concat(
                words.stream().flatMap(word -> all.stream().filter(line -> line.word.equals(word))),
                all.stream())
            .distinct()
            .toList();
    lines.clear();
    lines.addAll(wanted);
    arrange();
  }
}
