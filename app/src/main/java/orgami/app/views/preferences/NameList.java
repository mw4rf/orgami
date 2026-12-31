package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.PreferencePath;

/**
 * Settings that the file keeps by name, those of a keyword or of a tag: a list of the names, and a
 * form for the one that is selected.
 */
final class NameList implements Section {
  /**
   * What a list holds.
   *
   * @param name its texts are at {@code preferences.list.} and this name
   * @param names those that the file knows
   * @param open whether the user can add another name
   * @param place where the value of a field is for a name
   */
  record Kind(
      String name,
      Function<PreferenceStore, List<String>> names,
      boolean open,
      BiFunction<Field, String, PreferencePath> place,
      List<Field> fields)
      implements Part {
    @Override
    public Optional<String> titleKey() {
      return Optional.of("preferences.list." + name);
    }

    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return new NameList(context, this, titled);
    }

    @Override
    public Stream<Entry> entries(Host host, String table) {
      return fields.stream()
          .map(field ->
              Entry.of(
                  place.apply(field, "<name>").steps().stream()
                      .map(Object::toString)
                      .collect(Collectors.joining(".")),
                  field.on(host)));
    }

    private Form form(Context context, String chosen) {
      return new Form(
          context,
          fields.stream()
              .map(field -> new Form.Place(field.on(context.host()), place.apply(field, chosen)))
              .toList());
    }
  }

  private static final double NEW_NAME_WIDTH = 240;

  private final Context context;
  private final Kind kind;
  private final ListView<String> list = new ListView<>();
  private final VBox item = new VBox();
  private final VBox box = new VBox();

  /** Names that the user has added and that have no setting yet. */
  private final Set<String> added = new LinkedHashSet<>();

  private final TextField newName = new SpokenField();
  private Form form;
  private boolean updating;
  private boolean changedOnly;

  /**
   * @param titled whether the list shows its title and its sentence
   */
  private NameList(Context context, Kind kind, boolean titled) {
    this.context = context;
    this.kind = kind;
    Messages messages = context.messages();
    String key = "preferences.list." + kind.name();
    list.getStyleClass().add("preference-list");
    ItemList.cutLines(list);
    list.setAccessibleText(messages.text(key));
    list.setPlaceholder(new Label(messages.text("preferences.list.empty")));
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, chosen) -> {
          if (!updating) {
            open(chosen);
          }
        });
    newName.setPromptText(messages.text(key + ".add"));
    newName.setAccessibleText(messages.text(key + ".add"));
    newName.setVisible(kind.open());
    newName.setManaged(kind.open());
    newName.setMaxWidth(NEW_NAME_WIDTH);
    newName.setOnAction(_ -> add(newName.getText().strip()));
    item.getStyleClass().add("preference-item");
    item.managedProperty().bind(item.visibleProperty());
    box.getStyleClass().add("preference-items");
    if (titled) {
      box.getChildren().setAll(ItemList.heading(messages, key, list));
    }
    box.getChildren().addAll(list, newName, item);
    refresh();
    if (!list.getItems().isEmpty()) {
      select(list.getItems().getFirst());
    } else {
      open(null);
    }
  }

  @Override
  public Node node() {
    return box;
  }

  @Override
  public Stream<Section> all() {
    return form == null ? Stream.of(this) : Stream.of(this, form);
  }

  List<String> lines() {
    return List.copyOf(list.getItems());
  }

  TextField newName() {
    return newName;
  }

  private void add(String name) {
    if (!name.isEmpty()) {
      added.add(name);
      newName.clear();
      refresh();
      select(name);
    }
  }

  void select(String name) {
    updating = true;
    list.getSelectionModel().select(name);
    list.scrollTo(name);
    updating = false;
    open(name);
  }

  private void open(String name) {
    if (form != null) {
      form.close();
    }
    form = name == null ? null : kind.form(context, name);
    item.getChildren().setAll(form == null ? List.of() : List.of(form.node()));
    item.setVisible(form != null && form.filter(changedOnly));
  }

  @Override
  public void refresh() {
    Set<String> all = new LinkedHashSet<>(kind.names().apply(context.store()));
    all.addAll(added);
    if (changedOnly) {
      all.removeIf(name -> !isSet(name));
    }
    List<String> lines = new ArrayList<>(all);
    if (!lines.equals(list.getItems())) {
      String selected = list.getSelectionModel().getSelectedItem();
      updating = true;
      list.getItems().setAll(lines);
      list.getSelectionModel().clearSelection();
      if (selected != null && all.contains(selected)) {
        list.getSelectionModel().select(selected);
      }
      updating = false;
      if (selected != null && !all.contains(selected)) {
        open(null);
      }
    }
    ItemList.fit(list, lines.size());
    if (form != null) {
      form.refresh();
    }
  }

  private boolean isSet(String name) {
    return kind.fields().stream()
        .anyMatch(field -> context.store().isSet(kind.place().apply(field, name)));
  }

  @Override
  public boolean filter(boolean changedOnly) {
    if (this.changedOnly != changedOnly) {
      this.changedOnly = changedOnly;
      refresh();
      if (form == null && !list.getItems().isEmpty()) {
        select(list.getItems().getFirst());
      }
    }
    boolean shown = !changedOnly || !list.getItems().isEmpty();
    Section.show(box, shown);
    Section.show(newName, kind.open() && !changedOnly);
    item.setVisible(form != null && form.filter(changedOnly));
    return shown;
  }

  @Override
  public Optional<Spot> spot(Setting setting) {
    Optional<Field> field =
        kind.fields().stream()
            .filter(one -> setting.isAt(kind.place().apply(one, "any name")))
            .findFirst();
    if (field.isEmpty()) {
      return Optional.empty();
    }
    if (changedOnly) {
      // The name in sight may be one without the key.
      String chosen = list.getSelectionModel().getSelectedItem();
      list.getItems().stream()
          .filter(name -> context.store().isSet(kind.place().apply(field.get(), name)))
          .min(Comparator.comparing(name -> !name.equals(chosen)))
          .filter(name -> !name.equals(chosen))
          .ifPresent(this::select);
    }
    return Optional.ofNullable(form)
        .flatMap(one -> one.spot(setting))
        .or(() -> Optional.of(new Spot(box, kind.open() ? newName : list)));
  }

  @Override
  public void close() {
    if (form != null) {
      form.close();
    }
  }
}
