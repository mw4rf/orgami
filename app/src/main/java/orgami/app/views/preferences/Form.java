package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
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
    private final SettingRow node;

    /** What a screen reader says after the name of the control. */
    private final String help;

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
      reset.setTooltip(
          new Tooltip(
              field
                  .fallbackName(messages)
                  .map(value -> messages.text("preferences.reset.value", value))
                  .orElseGet(() -> messages.text("preferences.reset"))));
      reset.setAccessibleText(messages.text("preferences.reset.field", label(field)));
      reset.setOnAction(_ -> reset(this));
      editor.setOnCommit(value -> commit(this, value));
      editor.node().setDisable(!field.available());

      Label title = new Label(label(field));
      title.getStyleClass().add("preference-name");
      title.setWrapText(true);
      title.setLabelFor(editor.control());
      title.setTooltip(tooltip());
      title.setOnMouseClicked(_ -> {
        editor.control().requestFocus();
        if (editor instanceof ChecksEditor box) {
          box.toggle();
        }
      });
      List<String> said =
          Stream.of(
                  messages.find(field.hintKey()),
                  Optional.of(messages.text("preferences.next-start"))
                      .filter(_ -> field.nextStart()))
              .flatMap(Optional::stream)
              .toList();
      help = String.join(" ", said);
      VBox words = new VBox(title);
      words.getStyleClass().add("preference-words");
      for (String text : said) {
        Label line = new Label(text);
        line.getStyleClass().add("preference-hint");
        line.setWrapText(true);
        words.getChildren().add(line);
      }
      words.getChildren().add(message);
      node = new SettingRow(title, words, new VBox(editor.node()), reset, editor::leastWidth);
    }

    /** The key as the file writes it and the Org variables. */
    private Tooltip tooltip() {
      Optional<Setting> setting = context.setting().apply(place.path());
      List<String> org = setting.map(Setting::org).orElseGet(() -> place.field().org());
      String key = setting.map(Setting::key).orElseGet(this::key);
      return new Tooltip(
          messages.text("preferences.key", key)
              + (org.isEmpty()
                  ? ""
                  : "\n" + messages.text("preferences.org", String.join(", ", org))));
    }

    /** Whether it stays in sight when only what the file sets does. */
    boolean isChanged() {
      return wanted != null || context.store().isSet(place.path());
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
      editor.setHelp(
          Stream.of(help, message.getText())
              .filter(text -> !text.isEmpty())
              .collect(Collectors.joining(" ")));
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
  private boolean changedOnly;

  Form(Context context, List<Place> places) {
    this.context = context;
    this.messages = context.messages();
    this.rows = places.stream().map(Row::new).toList();
    box.getStyleClass().add("preference-form");
    rows.forEach(row -> box.getChildren().add(row.node));
    refresh();
  }

  private String label(Field field) {
    return messages.text(field.nameKey());
  }

  private FieldEditor editor(Field field) {
    Field.Kind kind = field.kind() instanceof Field.Alternative one ? one.kind() : field.kind();
    FieldEditor editor =
        switch (kind) {
          case Field.Flag _ -> ChecksEditor.flag();
          case Field.Checks checks -> ChecksEditor.list(checks, messages);
          case Field.Order order ->
              new OrderEditor(order, () -> order.named().apply(context), messages);
          case Field.Choice choice ->
              new ChoiceEditor(choice, choice.named().apply(context), messages);
          case Field.Lines(boolean folders) when folders ->
              new FoldersEditor(messages, context.chooser());
          case Field.Target _ -> new TargetEditor(messages);
          case Field.Weekday _ -> new WeekdayEditor(messages);
          default -> TextEditor.of(kind, messages);
        };
    editor.setName(label(field));
    return editor;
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
    arrange();
  }

  /** Shows the rows that are to be seen, each but the first below a line. */
  private boolean arrange() {
    boolean first = true;
    for (Row row : rows) {
      boolean shown = !changedOnly || row.isChanged();
      row.node.setShown(shown);
      row.node.setFirst(shown && first);
      first &= !shown;
    }
    return !first;
  }

  @Override
  public boolean filter(boolean changedOnly) {
    this.changedOnly = changedOnly;
    boolean any = arrange();
    Section.show(box, any);
    return any;
  }

  @Override
  public Optional<Spot> spot(Setting setting) {
    return rows.stream()
        .filter(row -> setting.isAt(row.place.path()))
        .findFirst()
        .map(row -> new Spot(row.node, row.editor.control()));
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
    if (row.reset.isFocused()) {
      // The button goes with the value.
      row.editor.control().requestFocus();
    }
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
    // What is said of a field here is better than what is said of another place because of it.
    List<PreferenceProblem> problems =
        refused.problems().stream()
            .sorted(
                Comparator.comparing(
                    problem -> rows.stream().noneMatch(row -> row.concerns(problem))))
            .toList();
    for (PreferenceProblem problem : problems) {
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
