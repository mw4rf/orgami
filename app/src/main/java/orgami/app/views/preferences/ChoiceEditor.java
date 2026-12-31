package orgami.app.views.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import orgami.app.i18n.Messages;

/** A list of values to choose from, with a field for a value that is not among them. */
final class ChoiceEditor extends FieldEditor {
  /** One line of the list; the one for other values has none. */
  record Option(Optional<Object> value, String label) {
    @Override
    public String toString() {
      return label;
    }
  }

  /** The words that Org accepts for others, as the reader does. */
  private static final Map<String, String> SYNONYMS =
      Map.of("fold", "overview", "nofold", "showall");

  private final ComboBox<Option> list = new ComboBox<>();
  private final HBox box = new HBox(list);
  private final Optional<TextEditor> other;
  private boolean showing;

  ChoiceEditor(Field.Choice choice, Messages messages) {
    this(choice, List.of(), messages);
  }

  /**
   * @param named the values that the user has named
   */
  ChoiceEditor(Field.Choice choice, List<String> named, Messages messages) {
    String key = "preferences.choice." + choice.set() + ".";
    list.getItems()
        .setAll(
            choice.values().stream()
                .map(value ->
                    new Option(
                        Optional.of(value),
                        messages.text(key + (value.equals("") ? "absent" : value))))
                .toList());
    named.forEach(name -> list.getItems().add(new Option(Optional.of(name), name)));
    box.getStyleClass().add("preference-choice");
    other = choice.other().map(notation -> TextEditor.field(notation.text(), notation.value()));
    other.ifPresent(editor -> {
      list.getItems().add(new Option(Optional.empty(), messages.text(key + "other")));
      editor.setOnCommit(this::commit);
      editor.input().setAccessibleText(messages.text(key + "other"));
      editor.input().managedProperty().bind(editor.input().visibleProperty());
      editor.input().setVisible(false);
      HBox.setHgrow(editor.input(), Priority.ALWAYS);
      box.getChildren().add(editor.input());
    });
    list.valueProperty()
        .addListener((_, _, option) -> {
          boolean written = option != null && option.value().isEmpty();
          other.ifPresent(editor -> editor.input().setVisible(written));
          if (!showing && option != null) {
            if (written) {
              other.orElseThrow().input().requestFocus();
            } else {
              commit(option.value().get());
            }
          }
        });
  }

  @Override
  Node node() {
    return box;
  }

  @Override
  Control control() {
    return list;
  }

  /** The field for other values, which is visible while they are chosen. */
  Optional<TextEditor> other() {
    return other;
  }

  @Override
  void show(Object value) {
    Object known = value instanceof String word ? SYNONYMS.getOrDefault(word, word) : value;
    Optional<Option> option =
        Stream.concat(option(known).stream(), option(value).stream()).findFirst();
    if (option.isEmpty() && other.isPresent()) {
      other.get().show(value);
      option = Optional.of(list.getItems().getLast());
    } else if (other.isPresent()
        && list.getValue() != null
        && list.getValue().value().isEmpty()
        && other.get().input().isFocused()) {
      return; // The user is writing the value that no choice has.
    }
    showing = true;
    list.setValue(option.orElse(null));
    showing = false;
  }

  private Optional<Option> option(Object value) {
    return list.getItems().stream()
        .filter(option -> option.value().filter(value::equals).isPresent())
        .findFirst();
  }

  /** Chooses a value as the user does. */
  void choose(Object value) {
    list.setValue(option(value).orElseThrow());
  }

  /** Chooses to write another value. */
  void chooseOther() {
    list.setValue(list.getItems().getLast());
  }

  Optional<Object> chosen() {
    return Optional.ofNullable(list.getValue()).flatMap(Option::value);
  }

  List<Option> options() {
    return List.copyOf(list.getItems());
  }
}
