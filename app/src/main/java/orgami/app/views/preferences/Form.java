package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.session.EditOutcome;
import orgami.app.theme.Icon;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesChange;

/**
 * Fields for keys of the file. A value is written as soon as it is chosen or its field is left. If
 * the file would not be valid with it, nothing is written: the field keeps it, with what the reader
 * says, and it is written with the next change that makes the file valid, for two values may need
 * each other.
 */
final class Form implements Section {
  /** A field with the place of its value. */
  record Place(Field field, PreferencePath path) {}

  private final class Row {
    private final Place place;
    private final FieldEditor editor;
    private final Label message = new Label();
    private final Button reset = new Button(null, Icon.RESET.node());

    /** What the user wants and the file does not have; null for nothing. */
    private Object wanted;

    Row(Place place) {
      this.place = place;
      Field field = place.field();
      this.editor = editor(field);
      message.getStyleClass().add("preference-message");
      message.setWrapText(true);
      message.managedProperty().bind(message.visibleProperty());
      message.visibleProperty().bind(message.textProperty().isNotEmpty());
      reset.getStyleClass().add("icon-button");
      // Else it is that of a text, which it has not, and is not the same each time.
      reset.setMinHeight(Button.USE_PREF_SIZE);
      reset.setTooltip(new Tooltip(messages.text("preferences.reset")));
      reset.setAccessibleText(messages.text("preferences.reset.field", label(field)));
      reset.setOnAction(_ -> reset(this));
      editor.setOnCommit(value -> commit(this, value));
    }

    String key() {
      return place.path().toString();
    }

    Object current() {
      return context.store().value(place.path()).orElse(place.field().fallback());
    }

    /** Whether a problem that the reader has found is one of this field. */
    boolean concerns(PreferenceProblem problem) {
      String path = problem.path();
      return path.equals(key()) || path.startsWith(key() + ".") || path.startsWith(key() + "[");
    }

    void show() {
      if (wanted == null) {
        editor.show(current());
      }
      reset.setVisible(!place.field().required() && context.store().isSet(place.path()));
    }

    void say(Optional<String> error, Optional<String> warning) {
      message.setText(
          error
              .map(text -> messages.text("preferences.not-saved", text))
              .or(() -> warning)
              .orElse(""));
      message.pseudoClassStateChanged(ERROR, error.isPresent());
      editor.control().setAccessibleHelp(message.getText());
    }
  }

  private static final PseudoClass ERROR = PseudoClass.getPseudoClass("error");

  private final Context context;
  private final Messages messages;
  private final VBox box = new VBox();
  private final List<Row> rows;

  /** What the reader said of the last change that was refused, for the fields it concerns. */
  private final Map<Row, String> errors = new HashMap<>();

  private boolean closed;

  Form(Context context, List<Place> places) {
    this.context = context;
    this.messages = context.messages();
    this.rows = places.stream().map(Row::new).toList();
    box.getStyleClass().add("preference-form");
    box.getChildren().setAll(grid());
    refresh();
  }

  /** Makes a form for keys that stand where their name says, such as {@code log.done}. */
  static Form of(Context context, Field... fields) {
    return new Form(
        context,
        Stream.of(fields)
            .map(field -> new Place(field, PreferencePath.of(field.id().split("\\."))))
            .toList());
  }

  /** Makes a form for keys of the table at a path. */
  static Form of(Context context, PreferencePath table, Field... fields) {
    return new Form(
        context, Stream.of(fields).map(field -> new Place(field, table.key(field.key()))).toList());
  }

  private String label(Field field) {
    return messages.text(field.nameKey());
  }

  private FieldEditor editor(Field field) {
    Field.Kind kind = field.kind() instanceof Field.Alternative one ? one.kind() : field.kind();
    FieldEditor editor =
        switch (kind) {
          case Field.Flag _ -> ChecksEditor.flag(label(field));
          case Field.Checks checks -> ChecksEditor.list(checks, messages);
          case Field.Order order -> new OrderEditor(order, messages);
          case Field.Choice choice -> new ChoiceEditor(choice, messages);
          case Field.Lines(boolean folders) when folders ->
              new FoldersEditor(messages, context.chooser());
          case Field.Target _ -> new TargetEditor(messages);
          case Field.Weekday _ -> new WeekdayEditor(messages);
          default -> TextEditor.of(kind, messages);
        };
    if (!(field.kind() instanceof Field.Flag
        || field.kind() instanceof Field.Checks
        || field.kind() instanceof Field.Order)) {
      editor.control().setAccessibleText(label(field));
    }
    return editor;
  }

  private GridPane grid() {
    GridPane grid = new GridPane();
    grid.getStyleClass().add("preference-grid");
    ColumnConstraints names = new ColumnConstraints();
    names.setPercentWidth(30);
    ColumnConstraints values = new ColumnConstraints();
    values.setHgrow(Priority.ALWAYS);
    grid.getColumnConstraints().setAll(names, values, new ColumnConstraints());
    int line = 0;
    for (Row row : rows) {
      Field field = row.place.field();
      if (!(field.kind() instanceof Field.Flag)) {
        Label name = new Label(label(field));
        name.getStyleClass().add("preference-name");
        name.setWrapText(true);
        name.setLabelFor(row.editor.control());
        GridPane.setValignment(name, VPos.TOP);
        grid.add(name, 0, line);
      }
      VBox value = new VBox(row.editor.node());
      row.editor.node().setDisable(!field.available());
      value.getStyleClass().add("preference-value");
      if (field.hint().isPresent()) {
        Label hint = new Label(messages.text(field.messageKey() + "." + field.hint().get()));
        hint.getStyleClass().add("preference-hint");
        hint.setWrapText(true);
        value.getChildren().add(hint);
      }
      value.getChildren().add(row.message);
      grid.add(value, 1, line);
      GridPane.setValignment(row.reset, VPos.TOP);
      grid.add(row.reset, 2, line);
      line++;
    }
    return grid;
  }

  @Override
  public Node node() {
    return box;
  }

  @Override
  public void refresh() {
    List<PreferenceProblem> problems = context.store().document().result().problems();
    for (Row row : rows) {
      row.show();
      row.say(
          Optional.ofNullable(errors.get(row)),
          problems.stream()
              .filter(row::concerns)
              .map(problem -> Phrases.text(problem, messages))
              .findFirst());
    }
  }

  @Override
  public void close() {
    closed = true;
  }

  /** Puts the focus on the first field. */
  void focus() {
    if (!rows.isEmpty()) {
      rows.getFirst().editor.control().requestFocus();
    }
  }

  List<Place> places() {
    return rows.stream().map(row -> row.place).toList();
  }

  /** Returns the editor of the value at a path, if it has one here. */
  Optional<FieldEditor> editor(PreferencePath path) {
    return row(path).map(row -> row.editor);
  }

  /** Returns what is said below a field; empty for nothing. */
  Optional<String> message(PreferencePath path) {
    return row(path).map(row -> row.message.getText());
  }

  Optional<Button> resetButton(PreferencePath path) {
    return row(path).map(row -> row.reset);
  }

  private Optional<Row> row(PreferencePath path) {
    return rows.stream().filter(row -> row.place.path().equals(path)).findFirst();
  }

  // --- Changes ---------------------------------------------------------------

  private void commit(Row row, Object value) {
    // A field that is taken out of the window loses the focus and tells its text.
    if (closed || value == null && row.wanted == null) {
      return;
    }
    row.wanted = value;
    errors.remove(row);
    write(row);
  }

  private void reset(Row row) {
    row.wanted = null;
    errors.remove(row);
    context
        .store()
        .submit(
            List.of(new PreferencesChange.Remove(row.place.path())), outcome -> end(row, outcome));
  }

  /** Writes everything that is wanted, or else the last value alone. */
  private void write(Row last) {
    List<Row> all = rows.stream().filter(row -> row.wanted != null).toList();
    List<PreferencesChange> changes = changes(all);
    if (changes.isEmpty()) {
      all.forEach(row -> row.wanted = null);
      errors.clear();
      refresh();
      return;
    }
    Map<Row, Object> sent = new LinkedHashMap<>();
    all.forEach(row -> sent.put(row, row.wanted));
    context
        .store()
        .submit(
            changes,
            outcome -> {
              if (outcome instanceof EditOutcome.Refused refused && all.size() > 1) {
                explain(last, refused);
                List<PreferencesChange> alone =
                    last.wanted == null ? List.of() : changes(List.of(last));
                if (alone.isEmpty()) {
                  refresh();
                } else {
                  context
                      .store()
                      .submit(
                          alone,
                          second -> {
                            if (second instanceof EditOutcome.Written) {
                              written(Map.of(last, sent.getOrDefault(last, "")));
                              refresh();
                            } else {
                              end(last, second instanceof EditOutcome.Refused ? refused : second);
                            }
                          });
                }
              } else {
                if (outcome instanceof EditOutcome.Written) {
                  written(sent);
                }
                end(last, outcome);
              }
            });
  }

  /** Forgets what is in the file now, but not what the user has chosen meanwhile. */
  private void written(Map<Row, Object> sent) {
    sent.forEach((row, value) -> {
      if (value.equals(row.wanted)) {
        row.wanted = null;
        errors.remove(row);
      }
    });
  }

  private void end(Row row, EditOutcome outcome) {
    switch (outcome) {
      case EditOutcome.Written _ -> {}
      case EditOutcome.Refused refused -> explain(row, refused);
      case EditOutcome.Outdated _ -> {
        context.notice().accept(messages.text("preferences.outdated"));
        context.reload().run();
        return;
      }
      case EditOutcome.Failed(Phrase reason) -> errors.put(row, Phrases.text(reason, messages));
    }
    if (closed && errors.containsKey(row)) {
      // The field is gone.
      context
          .notice()
          .accept(
              messages.text(
                  "preferences.not-saved.field", label(row.place.field()), errors.get(row)));
    }
    refresh();
  }

  /** Puts what the reader says at the fields it is about, or at the one that was changed. */
  private void explain(Row changed, EditOutcome.Refused refused) {
    errors.clear();
    for (PreferenceProblem problem : refused.problems()) {
      if (problem.severity() == PreferenceProblem.Severity.ERROR) {
        errors.putIfAbsent(
            rows.stream().filter(row -> row.concerns(problem)).findFirst().orElse(changed),
            Phrases.text(problem, messages));
      }
    }
    if (errors.isEmpty()) {
      errors.put(changed, Phrases.text(refused.reason(), messages));
    }
  }

  private List<PreferencesChange> changes(List<Row> wanted) {
    List<PreferencesChange> changes = new ArrayList<>();
    for (Row row : wanted) {
      changes.addAll(changes(row));
    }
    return changes;
  }

  private List<PreferencesChange> changes(Row row) {
    PreferencePath path = row.place.path();
    Field field = row.place.field();
    Object value = row.wanted;
    List<PreferencesChange> changes = new ArrayList<>();
    if (value instanceof Map<?, ?> table && !table.isEmpty()) {
      // A key without a value has none of the parts.
      Map<?, ?> before = row.current() instanceof Map<?, ?> parts ? parts : Map.of();
      table.forEach((key, part) -> {
        if (!part.equals(before.get(key))) {
          changes.add(new PreferencesChange.Set(path.key((String) key), part));
        }
      });
      for (Object key : before.keySet()) {
        // What this version does not know stays.
        if (!table.containsKey(key)
            && (field.kind() instanceof Field.Pairs || TargetEditor.knows(key))) {
          changes.add(new PreferencesChange.Remove(path.key((String) key)));
        }
      }
    } else if (field.isAbsent(value)) {
      if (context.store().isSet(path)) {
        changes.add(new PreferencesChange.Remove(path));
      }
    } else if (!value.equals(row.current())) {
      changes.add(new PreferencesChange.Set(path, value));
    }
    if (field.kind() instanceof Field.Choice choice) {
      choice
          .exclusive()
          .filter(exclusive -> !exclusive.value().equals(value))
          .ifPresent(exclusive -> changes.addAll(without(exclusive.key())));
    }
    if (field.kind() instanceof Field.Alternative one && !field.isAbsent(value)) {
      one.others().forEach(other -> changes.addAll(without(other)));
    }
    return changes;
  }

  /** Forgets what is wanted for another key of the same table, and takes it out of the file. */
  private List<PreferencesChange> without(String key) {
    Row other =
        rows.stream().filter(row -> row.place.field().key().equals(key)).findFirst().orElseThrow();
    other.wanted = null;
    return context.store().isSet(other.place.path())
        ? List.of(new PreferencesChange.Remove(other.place.path()))
        : List.of();
  }
}
