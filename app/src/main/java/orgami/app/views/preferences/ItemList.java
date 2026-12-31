package orgami.app.views.preferences;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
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
 * An array of tables of the file: a list of its items, buttons that add, remove and move one, and
 * the sections of the item that is selected.
 */
final class ItemList implements Section {
  /**
   * What a list holds.
   *
   * @param name the kind of item, whose texts are at {@code preferences.list.} and this name
   * @param array the keys of the array in its table, with dots between them
   * @param summary the line of an item in the list
   * @param template the values of an item that is added, enough for the file to be valid
   * @param parts what is edited of an item
   * @param org the Org variables that the list stands for, and so each of its keys that names none
   */
  record Kind(
      String name,
      String array,
      BiFunction<Map<?, ?>, Messages, String> summary,
      Function<Context, Map<String, Object>> template,
      List<Part> parts,
      List<String> org)
      implements Part {
    static Kind of(
        String name,
        String array,
        BiFunction<Map<?, ?>, Messages, String> summary,
        Function<Context, Map<String, Object>> template,
        Field... fields) {
      return new Kind(name, array, summary, template, List.of(Part.fields(fields)), List.of());
    }

    /** Has another part below those of each item. */
    Kind with(Part part) {
      return new Kind(
          name,
          array,
          summary,
          template,
          Stream.concat(parts.stream(), Stream.of(part)).toList(),
          org);
    }

    Kind withOrg(String... variables) {
      return new Kind(name, array, summary, template, parts, List.of(variables));
    }

    @Override
    public Optional<String> titleKey() {
      return Optional.of("preferences.list." + name);
    }

    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return new ItemList(context, this, Part.below(table, array), titled);
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return parts.stream()
          .flatMap(part -> part.entries(host, table + array + "[]."))
          .map(entry ->
              entry.org().isEmpty()
                  ? new Entry(
                      entry.key(),
                      entry.field(),
                      entry.titleKey(),
                      entry.hintKey(),
                      org,
                      entry.nextStart())
                  : entry);
    }
  }

  /** Lines of the list that are shown before it scrolls. */
  private static final int MOST_ROWS = 7;

  /** The lines above and below a list, and its padding. */
  private static final double FRAME = 10;

  /** The index makes two items with the same text different. */
  private record Line(int index, String text) {
    @Override
    public String toString() {
      return text;
    }
  }

  private final Context context;
  private final Kind kind;
  private final PreferencePath path;
  private final Messages messages;
  private final ListView<Line> list = new ListView<>();
  private final Button add;
  private final Button remove;
  private final Button up;
  private final Button down;
  private final Label message = new Label();
  private final VBox item = new VBox();
  private final VBox box = new VBox();
  private List<Section> sections = List.of();
  private int shown = -1;
  private boolean updating;
  private boolean changedOnly;

  /**
   * @param path the array
   * @param titled whether the list shows its title and its sentence
   */
  private ItemList(Context context, Kind kind, PreferencePath path, boolean titled) {
    this.context = context;
    this.kind = kind;
    this.path = path;
    this.messages = context.messages();
    String key = "preferences.list." + kind.name();

    list.getStyleClass().add("preference-list");
    cutLines(list);
    list.setAccessibleText(messages.text(key));
    list.setPlaceholder(new Label(messages.text("preferences.list.empty")));
    list.getSelectionModel()
        .selectedIndexProperty()
        .addListener((_, _, index) -> {
          if (!updating) {
            open(index.intValue());
          }
        });
    add = button(Icon.ADD, "preferences.list.add", this::add);
    remove = button(Icon.REMOVE, "preferences.list.remove", this::remove);
    up = button(Icon.UP, "preferences.list.up", () -> exchange(shown - 1, shown - 1));
    down = button(Icon.DOWN, "preferences.list.down", () -> exchange(shown, shown + 1));
    HBox buttons = new HBox(add, remove, up, down);
    buttons.getStyleClass().add("preference-tools");
    message.getStyleClass().add("preference-message");
    message.pseudoClassStateChanged(PseudoClass.getPseudoClass("error"), true);
    message.setWrapText(true);
    message.managedProperty().bind(message.visibleProperty());
    message.visibleProperty().bind(message.textProperty().isNotEmpty());
    item.getStyleClass().add("preference-item");
    item.managedProperty().bind(item.visibleProperty());
    box.getStyleClass().add("preference-items");
    if (titled) {
      box.getChildren().setAll(heading(messages, key, list));
    }
    box.getChildren().addAll(list, buttons, message, item);
    context.store().busyProperty().addListener((_, _, _) -> allow());
    refresh();
    select(list.getItems().isEmpty() ? -1 : 0);
  }

  /** Makes the title of a list and the sentence below it. */
  static List<Label> heading(Messages messages, String key, ListView<?> list) {
    Label title = new Label(messages.text(key));
    title.getStyleClass().add("preference-heading");
    title.setLabelFor(list);
    Label hint = new Label(messages.text(key + ".hint"));
    hint.getStyleClass().add("preference-hint");
    hint.setWrapText(true);
    return List.of(title, hint);
  }

  private Button button(Icon icon, String key, Runnable action) {
    Button button = new Button(null, icon.node());
    button.getStyleClass().add("icon-button");
    // Else it is that of a text, which it has not, and is not the same each time.
    button.setMinHeight(Button.USE_PREF_SIZE);
    button.setTooltip(new Tooltip(messages.text(key)));
    button.setAccessibleText(messages.text(key));
    button.setOnAction(_ -> action.run());
    return button;
  }

  @Override
  public Node node() {
    return box;
  }

  @Override
  public Stream<Section> all() {
    return Stream.concat(Stream.of(this), sections.stream().flatMap(Section::all));
  }

  PreferencePath path() {
    return path;
  }

  List<String> lines() {
    return list.getItems().stream().map(Line::text).toList();
  }

  Button addButton() {
    return add;
  }

  Button removeButton() {
    return remove;
  }

  Button upButton() {
    return up;
  }

  Button downButton() {
    return down;
  }

  String message() {
    return message.getText();
  }

  @Override
  public void refresh() {
    List<Map<?, ?>> items = context.store().items(path);
    List<Line> lines =
        IntStream.range(0, items.size()).mapToObj(i -> new Line(i, summary(items.get(i)))).toList();
    if (!lines.equals(list.getItems())) {
      updating = true;
      list.getItems().setAll(lines);
      list.getSelectionModel().select(shown);
      updating = false;
    }
    fit(list, lines.size());
    if (shown >= lines.size()) {
      select(lines.size() - 1);
    }
    sections.forEach(Section::refresh);
    allow();
  }

  /** A line that is too long ends with dots, instead of making the list scroll sideways. */
  static <T> void cutLines(ListView<T> list) {
    list.setCellFactory(_ ->
        new ListCell<>() {
          {
            setPrefWidth(0);
          }

          @Override
          protected void updateItem(T line, boolean empty) {
            super.updateItem(line, empty);
            setText(empty || line == null ? null : line.toString());
          }
        });
  }

  /** Gives a list the height of its lines, up to a limit; the stylesheet gives that of a line. */
  static void fit(ListView<?> list, int lines) {
    list.prefHeightProperty()
        .bind(list.fixedCellSizeProperty().multiply(Math.clamp(lines, 1, MOST_ROWS)).add(FRAME));
  }

  /** A blank name must not make a line that cannot be seen. */
  private String summary(Map<?, ?> table) {
    String text = kind.summary().apply(table, messages).strip();
    return text.isEmpty() ? messages.text("list.untitled") : text.replace('\n', ' ');
  }

  @Override
  public boolean filter(boolean changedOnly) {
    this.changedOnly = changedOnly;
    boolean shown = !changedOnly || context.store().isSet(path);
    Section.show(box, shown);
    item.setVisible(this.shown >= 0 && Section.filter(sections, changedOnly));
    return shown;
  }

  @Override
  public Optional<Spot> spot(Setting setting) {
    if (!setting.isIn(path)) {
      return Optional.empty();
    }
    if (changedOnly) {
      // The item in sight may be one without the key.
      PreferencesDocument document = context.store().document();
      IntStream.range(0, list.getItems().size())
          .filter(index -> setting.isSetIn(path.item(index), document))
          .boxed()
          .min(Comparator.comparing(index -> index != shown))
          .filter(index -> index != shown)
          .ifPresent(this::select);
    }
    return sections.stream()
        .flatMap(section -> section.spot(setting).stream())
        .findFirst()
        .or(() -> Optional.of(new Spot(box, add)));
  }

  @Override
  public void close() {
    sections.forEach(Section::close);
  }

  /** Two changes of the order in one go would mean other items than those in sight. */
  private void allow() {
    boolean busy = context.store().busyProperty().get();
    int size = list.getItems().size();
    add.setDisable(busy);
    remove.setDisable(busy || shown < 0);
    up.setDisable(busy || shown < 1);
    down.setDisable(busy || shown < 0 || shown >= size - 1);
  }

  /** Selects an item as a click does. */
  void select(int index) {
    updating = true;
    list.getSelectionModel().clearAndSelect(index);
    updating = false;
    open(index);
  }

  private void open(int index) {
    sections.forEach(Section::close);
    shown = index;
    sections =
        index < 0
            ? List.of()
            : kind.parts().stream()
                .map(part -> part.section(context, path.item(index), true))
                .toList();
    item.getChildren().setAll(sections.stream().map(Section::node).toList());
    item.setVisible(index >= 0 && Section.filter(sections, changedOnly));
    message.setText("");
    allow();
  }

  private void add() {
    int index = list.getItems().size();
    change(
        new PreferencesChange.Insert(path, index, kind.template().apply(context)),
        () -> {
          select(index);
          if (sections.getFirst() instanceof Form form) {
            form.focus();
          }
        });
  }

  private void remove() {
    int index = shown;
    change(
        new PreferencesChange.Remove(path.item(index)),
        () -> select(Math.min(index, list.getItems().size() - 1)));
  }

  private void exchange(int first, int target) {
    change(new PreferencesChange.Exchange(path, first), () -> select(target));
  }

  private void change(PreferencesChange change, Runnable then) {
    message.setText("");
    context
        .store()
        .submit(
            List.of(change),
            outcome -> {
              switch (outcome) {
                case EditOutcome.Written _ -> {
                  refresh();
                  then.run();
                }
                case EditOutcome.Outdated _ -> {
                  context.notice().accept(messages.text("preferences.outdated"));
                  context.reload().run();
                }
                case EditOutcome.Refused(Phrase reason, List<PreferenceProblem> problems) ->
                    message.setText(
                        messages.text(
                            "preferences.not-saved",
                            Phrases.text(
                                problems.isEmpty() ? reason : problems.getFirst().what(),
                                messages)));
                case EditOutcome.Failed(Phrase reason) ->
                    message.setText(
                        messages.text("preferences.not-saved", Phrases.text(reason, messages)));
              }
            });
  }
}
