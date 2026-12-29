package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.PropertyInput;
import orgami.engine.preferences.TypedProperty;

/**
 * Changes the value of a property by its type: a list of values where no other one is accepted,
 * else a field, with the values that the file or the preferences suggest beside it. A value is
 * handed on only if it matches the type, and the editor then waits until it is shown the value that
 * the property has.
 */
public final class PropertyEditor extends HBox {
  private static final PseudoClass WAITING = PseudoClass.getPseudoClass("waiting");

  private final Messages messages;
  private final Property first;
  private final Consumer<String> commit;
  private final DraftField field;
  private final ChoiceButton choice;
  private PropertyInput input;
  private Property property;
  private boolean isNew;
  private Optional<String> prompt = Optional.empty();

  /**
   * @param commit receives the text that the file is to have
   */
  public PropertyEditor(
      Messages messages, PropertyInput input, Property property, Consumer<String> commit) {
    this.messages = messages;
    this.input = input;
    this.first = property;
    this.property = property;
    this.commit = commit;
    getStyleClass().add("property-editor");
    boolean closed = isClosed(property);
    choice =
        new ChoiceButton(
            closed ? property.label() : messages.text("property.suggestions", property.label()));
    if (closed) {
      field = null;
      HBox.setHgrow(choice, Priority.ALWAYS);
      getChildren().add(choice);
    } else {
      field =
          new DraftField(
              messages,
              property.label(),
              text -> this.input.problem(this.property, text),
              text -> commit.accept(this.input.read(this.property, text).orElseThrow()));
      field.field().setPromptText(input.example(property));
      HBox.setHgrow(field, Priority.ALWAYS);
      getChildren().add(field);
      if (!property.definition().values().isEmpty()) {
        choice.getStyleClass().add("suggestions");
        choice.setMinWidth(USE_PREF_SIZE);
        getChildren().add(choice);
      }
    }
  }

  private static boolean isClosed(Property property) {
    return property.definition().type() == TypedProperty.Type.ENUM && !property.definition().open();
  }

  /** Sets what is said in the place of a value, from the next time that it is shown. */
  public void setPrompt(Optional<String> text) {
    prompt = text;
  }

  /** Whether this editor is the one that another state of the property needs. */
  public boolean fits(Property other) {
    return other.key().equals(first.key())
        && other.label().equals(first.label())
        && other.definition().type() == first.definition().type()
        && other.definition().values().isEmpty() == first.definition().values().isEmpty()
        && isClosed(other) == isClosed(first);
  }

  /**
   * Shows the value that the property has.
   *
   * @param isNew whether it has none yet
   */
  public void show(PropertyInput input, Property now, boolean isNew, boolean enabled) {
    this.input = input;
    this.property = now;
    this.isNew = isNew;
    if (field != null) {
      field.show(now.value(), enabled);
      field.field().setPromptText(prompt.orElseGet(() -> input.example(now)));
    }
    List<Choice> choices =
        now.definition().values().stream()
            .map(value ->
                new Choice(value, !isNew && value.equals(now.value()), () -> choose(value)))
            .toList();
    choice.show(
        field != null
            ? ""
            : isNew
                ? prompt.orElseGet(() -> messages.text("inspector.property.choose"))
                : now.value(),
        choices);
    choice.pseudoClassStateChanged(WAITING, false);
    choice.setDisable(!enabled);
  }

  private void choose(String value) {
    choice.pseudoClassStateChanged(WAITING, true);
    commit.accept(value);
  }

  /** Commits what is typed, if it can be. */
  public void commit() {
    if (field != null) {
      field.commit();
    }
  }

  /** Returns the value that is typed or chosen; nothing if there is none, or not one yet. */
  public Optional<String> value() {
    Optional<String> value =
        field != null
            ? input.read(property, field.field().getText())
            : isNew ? Optional.empty() : Optional.of(property.value());
    return value.filter(text -> !text.isBlank());
  }

  /** Whether what is typed was looked at and does not match the type. */
  public boolean isWrong() {
    return field != null && field.problem().isPresent();
  }

  /** Sets what is done after a draft is dropped. */
  public void setOnDropped(Runnable action) {
    if (field != null) {
      field.setOnDropped(action);
    }
  }

  /** Sets what is done whenever the text of the field changes. */
  public void setOnTyped(Runnable action) {
    if (field != null) {
      field.field().textProperty().addListener((_, _, _) -> action.run());
    }
  }

  @Override
  public void requestFocus() {
    Node target = field != null ? field.field() : choice;
    target.requestFocus();
  }
}
