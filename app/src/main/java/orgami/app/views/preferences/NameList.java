package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;

/**
 * Settings that the file keeps by name, those of a keyword or of a tag: a list of the names, and a
 * form for the one that is selected.
 */
final class NameList implements Section {
  private static final double NEW_NAME_WIDTH = 240;

  private final Supplier<List<String>> names;
  private final Function<String, Form> forms;
  private final ListView<String> list = new ListView<>();
  private final VBox item = new VBox();
  private final VBox box = new VBox();

  /** Names that the user has added and that have no setting yet. */
  private final Set<String> added = new LinkedHashSet<>();

  private final TextField newName = new SpokenField();
  private Form form;
  private boolean updating;

  /**
   * @param name its texts are at {@code preferences.list.} and this name
   * @param names those that the file knows
   * @param open whether the user can add another name
   */
  NameList(
      Messages messages,
      String name,
      Supplier<List<String>> names,
      boolean open,
      Function<String, Form> forms) {
    this.names = names;
    this.forms = forms;
    String key = "preferences.list." + name;
    Label title = new Label(messages.text(key));
    title.getStyleClass().add("preference-heading");
    title.setLabelFor(list);
    Label hint = new Label(messages.text(key + ".hint"));
    hint.getStyleClass().add("preference-hint");
    hint.setWrapText(true);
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
    newName.setVisible(open);
    newName.setManaged(open);
    newName.setMaxWidth(NEW_NAME_WIDTH);
    newName.setOnAction(_ -> add(newName.getText().strip()));
    item.getStyleClass().add("preference-item");
    item.managedProperty().bind(item.visibleProperty());
    box.getStyleClass().add("preference-items");
    box.getChildren().setAll(title, hint, list, newName, item);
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
    form = name == null ? null : forms.apply(name);
    item.setVisible(form != null);
    item.getChildren().setAll(form == null ? List.of() : List.of(form.node()));
  }

  @Override
  public void refresh() {
    Set<String> all = new LinkedHashSet<>(names.get());
    all.addAll(added);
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

  @Override
  public void close() {
    if (form != null) {
      form.close();
    }
  }
}
