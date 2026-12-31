package orgami.app.views.preferences;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * Where a capture template puts the entry: the kind of place, then the file and the headings that
 * lead to it, for the kinds that have them. The value is the table of the file.
 */
final class TargetEditor extends FieldEditor {
  static final String FILE = "file";
  static final String DATE_TREE = "datetree";
  static final String OUTLINE = "outline";

  private static final List<String> KINDS = List.of(FILE, DATE_TREE, "selected", "ask");

  private final ChoiceEditor kind;
  private final TextEditor file;
  private final TextEditor outline;
  private final Label fileLabel;
  private final Label outlineLabel;
  private final VBox box = new VBox();

  /** The table without the keys that this editor does not know. */
  private Map<String, Object> shown = Map.of();

  TargetEditor(Messages messages) {
    kind =
        new ChoiceEditor(
            new Field.Choice("target", KINDS, Optional.empty(), Optional.empty()), messages);
    kind.setOnCommit(this::choose);
    file = TextEditor.of(new Field.Text(), messages);
    file.setOnCommit(this::commitFile);
    fileLabel = label("preferences.field.template.target.file", file, messages);
    outline = TextEditor.of(new Field.Lines(false), messages);
    outline.setOnCommit(this::commitOutline);
    outlineLabel = label("preferences.field.template.target.outline", outline, messages);
    box.getStyleClass().add("preference-target");
    box.getChildren().setAll(kind.node(), fileLabel, file.node(), outlineLabel, outline.node());
  }

  /** Returns the names of the kinds of places. */
  static Stream<String> names(Messages messages) {
    return KINDS.stream().map(kind -> messages.text("preferences.choice.target." + kind));
  }

  private static Label label(String key, TextEditor editor, Messages messages) {
    Label label = new Label(messages.text(key));
    label.getStyleClass().add("preference-hint");
    label.setLabelFor(editor.node());
    return label;
  }

  /** Whether a key of the table is one of those that are edited here. */
  static boolean knows(Object key) {
    return KINDS.contains(key) || OUTLINE.equals(key);
  }

  private void choose(Object chosen) {
    arrange((String) chosen);
    if (chosen.equals(FILE) || chosen.equals(DATE_TREE)) {
      if (file.input().getText().isBlank()) {
        file.input().requestFocus();
      } else {
        commit(table((String) chosen, file.input().getText()));
      }
    } else {
      commit(Map.of((String) chosen, true));
    }
  }

  private void commitFile(Object path) {
    commit(path == null && chosen().equals(kindOf(shown)) ? null : table(chosen(), text()));
  }

  private void commitOutline(Object titles) {
    commit(titles == null ? null : table(chosen(), text()));
  }

  private String text() {
    return file.input().getText();
  }

  private Map<String, Object> table(String chosen, String path) {
    Map<String, Object> table = new LinkedHashMap<>();
    table.put(chosen, path);
    List<String> titles =
        outline.input().getText().lines().filter(title -> !title.isBlank()).toList();
    if (!titles.isEmpty()) {
      table.put(OUTLINE, titles);
    }
    return table;
  }

  private String chosen() {
    return (String) kind.chosen().orElse("ask");
  }

  private static String kindOf(Map<String, Object> table) {
    return KINDS.stream().filter(table::containsKey).findFirst().orElse("ask");
  }

  /** Shows the fields that a kind of place has. */
  private void arrange(String chosen) {
    boolean hasFile = chosen.equals(FILE) || chosen.equals(DATE_TREE);
    for (Node node : List.of(fileLabel, file.node())) {
      node.setVisible(hasFile);
      node.setManaged(hasFile);
    }
    for (Node node : List.of(outlineLabel, outline.node())) {
      node.setVisible(hasFile);
      node.setManaged(hasFile);
    }
  }

  ChoiceEditor kind() {
    return kind;
  }

  TextEditor file() {
    return file;
  }

  TextEditor outline() {
    return outline;
  }

  @Override
  Node node() {
    return box;
  }

  @Override
  Control control() {
    return kind.control();
  }

  @Override
  double leastWidth() {
    return kind.leastWidth();
  }

  @Override
  void setHelp(String text) {
    Stream.of(kind.control(), file.input(), outline.input())
        .forEach(control -> control.setAccessibleHelp(text));
  }

  @Override
  void show(Object value) {
    Map<String, Object> table = new LinkedHashMap<>();
    ((Map<?, ?>) value)
        .forEach((key, part) -> {
          if (knows(key)) {
            table.put((String) key, part);
          }
        });
    if (Stream.of(kind.control(), file.input(), outline.input()).anyMatch(Node::isFocused)
        && table.equals(shown)) {
      return;
    }
    shown = table;
    String current = kindOf(table);
    kind.show(current);
    file.show(table.getOrDefault(FILE, table.getOrDefault(DATE_TREE, "")));
    outline.show(table.getOrDefault(OUTLINE, List.of()));
    arrange(current);
  }
}
