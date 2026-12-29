package orgami.app.controls;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel.Property;
import orgami.app.model.PropertyInput;
import orgami.orgcore.edit.LineDiff;

/**
 * Asks for the values that a state wants and the entry does not have, and shows the lines that the
 * file would get. It answers once: with a value for every property, or with nothing if the change
 * is given up. Enter goes from one value to the next, then to the button.
 */
public final class RequirementsSheet extends VBox {
  private final Messages messages;
  private final PropertyInput input;
  private final Map<Property, PropertyEditor> editors = new LinkedHashMap<>();
  private final InsertedLines lines;
  private final Label later = text("sheet-text");
  private final Label problem = text("field-problem");
  private final Button accept;
  private final FlowPane actions;
  private final Label preview;
  private Consumer<Optional<Map<String, String>>> answer;
  private Consumer<Map<String, String>> onChanged = _ -> {};

  /**
   * @param state the one that wants the values
   * @param about the entry
   * @param asked the properties, with a value if one was typed before
   * @param answer receives the value of each property by its key
   */
  public RequirementsSheet(
      Messages messages,
      PropertyInput input,
      String state,
      String about,
      List<Property> asked,
      Consumer<Optional<Map<String, String>>> answer) {
    this.messages = messages;
    this.input = input;
    this.answer = answer;
    getStyleClass().addAll("sheet", "requirements-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    setMinHeight(0);
    Label heading = text("sheet-title");
    heading.setText(messages.text("requires.title", state));
    Label entry = text("sheet-text");
    entry.setText(about);

    VBox form = new VBox();
    form.getStyleClass().add("requirements-form");
    for (Property property : asked) {
      Label name = new Label(property.label());
      name.getStyleClass().add("field-name");
      PropertyEditor editor =
          new PropertyEditor(messages, input, property, value -> given(property, value));
      editor.show(input, property, property.value().isEmpty(), true);
      editor.setOnTyped(this::changed);
      editors.put(property, editor);
      form.getChildren().add(part(name, editor));
    }
    lines = new InsertedLines(messages);
    preview = new Label(messages.text("requires.preview"));
    preview.getStyleClass().add("field-name");
    form.getChildren().addAll(part(preview, lines), later);
    ScrollPane scroll = new ScrollPane(form);
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.setMinHeight(0);
    VBox.setVgrow(scroll, Priority.ALWAYS);

    accept = new Button(messages.text("requires.do"));
    accept.getStyleClass().add("primary-button");
    accept.setOnAction(_ -> accept());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    actions = new FlowPane(accept, cancel);
    actions.getStyleClass().add("sheet-actions");
    actions.setMinHeight(USE_PREF_SIZE);
    getChildren().addAll(heading, entry, scroll, problem, actions);
    visible(later, false);
    explain(Optional.empty());
    addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
  }

  /** Sets what is told the values so far, by the keys of the properties that have one. */
  public void setOnChanged(Consumer<Map<String, String>> action) {
    onChanged = action;
  }

  /** Says which of several entries the lines are for. */
  public void setExample(String title) {
    preview.setText(messages.text("requires.preview.example", title));
    preview.setWrapText(true);
  }

  /**
   * Offers something else than the values or nothing.
   *
   * @param action answers for the sheet
   */
  public void setOther(String name, Runnable action) {
    Button other = new Button(name);
    other.setOnAction(_ -> {
      answer = _ -> {};
      onChanged = _ -> {};
      action.run();
    });
    actions.getChildren().add(1, other);
  }

  /** The values that are typed or chosen, by the keys of their properties. */
  public Map<String, String> values() {
    Map<String, String> values = new LinkedHashMap<>();
    editors.forEach(
        (property, editor) -> editor.value().ifPresent(value -> values.put(property.key(), value)));
    return values;
  }

  /**
   * Shows the lines that the change would write.
   *
   * @param asksMore whether something else is asked for afterwards
   */
  public void showLines(LineDiff diff, boolean asksMore) {
    lines.show(diff);
    later.setText(messages.text("requires.later"));
    visible(later, asksMore);
  }

  /** Says why there are no lines to show. */
  public void showNoLines(String reason) {
    lines.explain(reason);
    visible(later, false);
  }

  public InsertedLines lines() {
    return lines;
  }

  @Override
  public void requestFocus() {
    // The fields are in the scene only once the pane that scrolls them has its skin.
    applyCss();
    for (Property property : editors.keySet()) {
      if (editors.get(property).value().isEmpty()) {
        editors.get(property).requestFocus();
        return;
      }
    }
    accept.requestFocus();
  }

  private void given(Property property, String value) {
    // An erased text is no value: the property is as before then.
    editors.get(property).show(input, property.with(value), value.isBlank(), true);
    changed();
  }

  private void changed() {
    explain(Optional.empty());
    onChanged.accept(values());
  }

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      event.consume();
      answer(Optional.empty());
    } else if (event.getCode() == KeyCode.ENTER && event.isShortcutDown()) {
      event.consume();
      accept();
    } else if (event.getCode() == KeyCode.ENTER
        && actions.getChildren().stream().filter(Node::isFocused).findFirst().orElse(null)
            instanceof Button button) {
      event.consume();
      button.fire();
    } else if (event.getCode() == KeyCode.ENTER && event.getTarget() instanceof TextField) {
      // The field reads its text first, and keeps the keyboard if it is none.
      Platform.runLater(this::next);
    }
  }

  private void next() {
    if (editors.values().stream().noneMatch(PropertyEditor::isWrong)) {
      requestFocus();
    }
  }

  private void accept() {
    List<String> missing = new ArrayList<>();
    editors.forEach((property, editor) -> {
      editor.commit();
      if (editor.value().isEmpty()) {
        missing.add(property.label());
      }
    });
    if (missing.isEmpty()) {
      answer(Optional.of(values()));
      return;
    }
    explain(Optional.of(messages.text("requires.missing", String.join(", ", missing))));
    requestFocus();
  }

  private void answer(Optional<Map<String, String>> values) {
    Consumer<Optional<Map<String, String>>> once = answer;
    answer = _ -> {};
    onChanged = _ -> {};
    once.accept(values);
  }

  private void explain(Optional<String> reason) {
    problem.setText(reason.orElse(""));
    visible(problem, reason.isPresent());
    accept.setAccessibleHelp(reason.orElse(null));
  }

  private static VBox part(Label name, Node content) {
    VBox part = new VBox(name, content);
    part.getStyleClass().add("requirements-part");
    return part;
  }

  private static Label text(String styleClass) {
    Label label = new Label();
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  private static void visible(Label label, boolean visible) {
    label.setVisible(visible);
    label.setManaged(visible);
  }
}
