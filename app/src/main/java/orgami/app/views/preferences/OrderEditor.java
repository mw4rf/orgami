package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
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
 * to check and buttons that move it. The words that are not in the list have a line too. Those that
 * the user has named are always in the list, so that their box cannot be changed.
 */
final class OrderEditor extends FieldEditor {
  /** A word with its nodes, which move together. */
  private final class Line {
    private final String word;
    private final boolean named;
    private final CheckBox box;
    private final Button up;
    private final Button down;
    private final HBox node;

    /**
     * @param named whether the user has named it
     */
    Line(String word, String name, boolean named) {
      this.word = word;
      this.named = named;
      box = new CheckBox(name);
      box.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(box, Priority.ALWAYS);
      box.setOnAction(_ -> commit(value()));
      if (named) {
        box.setSelected(true);
        box.setDisable(true);
        box.setMnemonicParsing(false);
        // It may be of any length, and the end of a long one is not seen.
        box.setMinWidth(0);
        box.setTooltip(new Tooltip(name));
      }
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

  private final Messages messages;
  private final Supplier<List<String>> named;

  /** Those of the preferences, in the order of the program, then those of the user. */
  private final List<Line> all;

  private final List<Line> lines;
  private final VBox pane = new VBox();

  private String title = "";
  private String help = "";

  /**
   * @param named the words that the user has named, asked each time that a value is shown
   */
  OrderEditor(Field.Order order, Supplier<List<String>> named, Messages messages) {
    this.messages = messages;
    this.named = named;
    all = new ArrayList<>();
    for (String word : order.words()) {
      all.add(
          new Line(word, messages.text("preferences.choice." + order.set() + "." + word), false));
    }
    named.get().forEach(word -> all.add(new Line(word, word, true)));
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
    this.title = title;
    all.forEach(this::describe);
  }

  @Override
  void setHelp(String text) {
    help = text;
    all.forEach(this::describe);
  }

  private void describe(Line line) {
    line.box.setAccessibleText(line.box.getText() + ", " + title);
    line.box.setAccessibleHelp(help);
  }

  @Override
  double leastWidth() {
    return Math.ceil(
        all.stream()
            .filter(line -> !line.named)
            .mapToDouble(line -> line.node.prefWidth(-1))
            .max()
            .orElse(0));
  }

  @Override
  void show(Object value) {
    List<String> own = named.get();
    boolean renamed = follow(own);
    List<Object> words = new ArrayList<>((List<?>) value);
    own.stream().filter(word -> !words.contains(word)).forEach(words::add);
    if (!renamed && value().equals(words)) {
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

  /** Has a line for each of the words that the user has named; returns whether others had one. */
  private boolean follow(List<String> own) {
    List<String> before = all.stream().filter(line -> line.named).map(line -> line.word).toList();
    if (before.equals(own)) {
      return false;
    }
    all.removeIf(line -> line.named);
    for (String word : own) {
      Line line = new Line(word, word, true);
      describe(line);
      all.add(line);
    }
    return true;
  }
}
