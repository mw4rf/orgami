package orgami.app.views.preferences;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.platform.FolderChooser;

/** Folders, one on each line, with a button that asks for another one. */
final class FoldersEditor extends FieldEditor {
  private final TextEditor text;
  private final VBox box;
  private final Button add;
  private List<Object> folders = List.of();

  FoldersEditor(Messages messages, FolderChooser chooser) {
    text = TextEditor.of(new Field.Lines(true), messages);
    text.setOnCommit(this::commit);
    add = new Button(messages.text("preferences.add-folder"));
    add.setOnAction(_ ->
        chooser.choose(
            add.getScene().getWindow(),
            messages.text("preferences.add-folder"),
            Optional.empty(),
            this::add));
    box = new VBox(text.node(), add);
    box.getStyleClass().add("preference-folders");
  }

  private void add(Path folder) {
    if (!folders.contains(folder.toString())) {
      List<Object> longer = new ArrayList<>(folders);
      longer.add(folder.toString());
      commit(longer);
    }
  }

  TextEditor text() {
    return text;
  }

  Button addButton() {
    return add;
  }

  @Override
  Node node() {
    return box;
  }

  @Override
  Control control() {
    return text.control();
  }

  @Override
  double leastWidth() {
    return Math.ceil(add.prefWidth(-1));
  }

  @Override
  void show(Object value) {
    folders = List.copyOf((List<?>) value);
    text.show(value);
  }
}
