package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.session.EditOutcome;
import orgami.app.theme.Icon;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;

/**
 * Fields for keys of the file. A value is written as soon as it is chosen or its field is left. If
 * the file would not be valid with it, nothing is written: the field keeps it, with what the reader
 * says, and it is written with the next change that makes the file valid, for two values may need
 * each other.
 */
final class Form implements Section {
  /** A field with the place of its value. */
  record Place(Field field, PreferencePath path) {}

  /** Where the values of a form are, and how they are changed. */
  interface Values {
    PreferencesDocument document();

    /** Whether the file has a value at a path. */
    boolean isSet(PreferencePath path);

    /** Returns what applies at a path; nothing where the fallback of the field does. */
    Optional<Object> value(PreferencePath path);

    /** Asks for changes, which are made together or not at all. */
    void submit(List<PreferencesChange> changes, Consumer<EditOutcome> done);

    /** Whether something can come of changes; if not, the fields keep what the user wants. */
    default boolean isEnough(List<PreferencesChange> changes) {
      return true;
    }
  }

  /**
   * How a form differs from that of a page.
   *
   * @param values where its values are
   * @param isFolded the fields without a use now: one that has no value in the file is out of sight
   *     until a search leads to it. Asked each time the file is looked at
   * @param explained whether the explanation of a field is on the page; if not, its tooltip and
   *     what a screen reader says have it
   * @param words better words than those of the reader for what it says of a field, if there are
   */
  record Manner(
      Values values,
      Predicate<Field> isFolded,
      Predicate<Field> explained,
      BiFunction<Field, PreferenceProblem, Optional<String>> words) {
    static Manner usual(Context context) {
      return new Manner(context.store(), _ -> false, _ -> true, (_, _) -> Optional.empty());
    }

    Manner folding(Predicate<Field> some) {
      return new Manner(values, some, explained, words);
    }
  }

  private final class Row {
    private Place place;
    private final FieldEditor editor;
    private final Label message = new Label();
    private final Button reset = new Button(null, Icon.RESET.node());
    private final SettingRow node;
    private final Label title;

    /** Whether a search has led to it, which shows it although it is folded. */
    private boolean unfolded;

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

      title = new Label(label(field));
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
      for (String text : manner.explained().test(field) ? said : List.<String>of()) {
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
      String said =
          manner.explained().test(place.field())
              ? ""
              : messages.find(place.field().hintKey()).map(hint -> hint + "\n\n").orElse("");
      Tooltip tooltip = new Tooltip();
      tooltip.setWrapText(!said.isEmpty());
      tooltip.setMaxWidth(said.isEmpty() ? Region.USE_COMPUTED_SIZE : TOOLTIP_WIDTH);
      tooltip.setText(
          said
              + messages.text("preferences.key", key)
              + (org.isEmpty()
                  ? ""
                  : "\n" + messages.text("preferences.org", String.join(", ", org))));
      return tooltip;
    }

    /** Whether it stays in sight when only what the file sets does. */
    boolean isChanged() {
      return wanted != null || values.isSet(place.path());
    }

    boolean isInSight() {
      return isChanged() || !changedOnly && (unfolded || !manner.isFolded().test(place.field()));
    }

    String key() {
      return place.path().toString();
    }

    Object current() {
      return values.value(place.path()).orElse(place.field().fallback());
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
      reset.setVisible(!place.field().required() && values.isSet(place.path()));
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

  private static final double TOOLTIP_WIDTH = 420;

  private final Context context;
  private final Manner manner;
  private final Values values;
  private final Messages messages;
  private final VBox box = new VBox();
  private final List<Row> rows;

  /** What the reader said of the last change that was refused, for the fields it concerns. */
  private final Map<Row, String> errors = new HashMap<>();

  private boolean closed;
  private boolean changedOnly;

  Form(Context context, List<Place> places) {
    this(context, places, Manner.usual(context));
  }

  Form(Context context, List<Place> places, Manner manner) {
    this.context = context;
    this.manner = manner;
    this.values = manner.values();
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
    List<PreferenceProblem> problems = values.document().result().problems();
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
      boolean shown = row.isInSight();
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
        .map(row -> {
          row.unfolded = true;
          arrange();
          return new Spot(row.node, row.editor.control());
        });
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

  /** Follows an item of a list to another place: its fields are those of another table now. */
  void moveTo(PreferencePath table) {
    for (Row row : rows) {
      Field field = row.place.field();
      row.place = new Place(field, table.key(field.key()));
    }
  }

  /** Has a screen reader say whose fields these are, where a page has the same several times. */
  void setOwner(String owner) {
    for (Row row : rows) {
      String name = messages.text("preferences.field-of", owner, label(row.place.field()));
      // The label beside the control would be said in place of its name.
      row.title.setLabelFor(null);
      row.editor.setName(name);
      row.reset.setAccessibleText(messages.text("preferences.reset.field", name));
    }
  }

  /** Lets a field be used or not; its value can always be taken out of the file. */
  void setAvailable(PreferencePath path, boolean available) {
    row(path)
        .ifPresent(
            row -> row.editor.node().setDisable(!available || !row.place.field().available()));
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
    values.submit(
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
    if (!values.isEnough(changes)) {
      refresh();
      return;
    }
    Map<Row, Object> sent = new LinkedHashMap<>();
    all.forEach(row -> sent.put(row, row.wanted));
    values.submit(
        changes,
        outcome -> {
          if (outcome instanceof EditOutcome.Refused refused && all.size() > 1) {
            explain(last, refused);
            List<PreferencesChange> alone =
                last.wanted == null ? List.of() : changes(List.of(last));
            if (alone.isEmpty() || !values.isEnough(alone)) {
              refresh();
            } else {
              values.submit(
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
            words(problem));
      }
    }
    if (errors.isEmpty()) {
      errors.put(changed, Phrases.text(refused.reason(), messages));
    }
  }

  private String words(PreferenceProblem problem) {
    return rows.stream()
        .filter(row -> row.concerns(problem))
        .findFirst()
        .flatMap(row -> manner.words().apply(row.place.field(), problem))
        .orElseGet(() -> Phrases.text(problem, messages));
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
      if (values.isSet(path)) {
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
    return values.isSet(other.place.path())
        ? List.of(new PreferencesChange.Remove(other.place.path()))
        : List.of();
  }
}
