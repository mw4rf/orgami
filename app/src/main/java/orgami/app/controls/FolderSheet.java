package orgami.app.controls;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * Asks which folder a file or a folder goes to, or which file an entry. The keyboard stays in the
 * field, where a part of the name is typed: the arrows choose, Enter takes the folder, Escape
 * changes nothing. The sheet stays open with the reason as long as the folder cannot be taken.
 */
public final class FolderSheet extends VBox implements Naming {
  private static final int ROWS = 9;

  /** A folder, or a file, with what the window calls it. */
  public record Folder(Path path, String name) {
    /** Describes nothing: names of folders never reach a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Folder[]";
    }
  }

  private final List<Folder> folders;
  private final TextField field = new SpokenField();
  private final ListView<Folder> list = new ListView<>();
  private final Label problem = new Label();
  private final BiConsumer<Path, Naming> onFolder;
  private Consumer<Boolean> answer;

  /**
   * @param words what the keys of its texts begin with
   * @param folders those that it can go to
   * @param onFolder receives each folder that the user wants
   * @param answer called once, when the sheet is to close: whether a folder was taken
   */
  public FolderSheet(
      Messages messages,
      String words,
      String title,
      String about,
      List<Folder> folders,
      BiConsumer<Path, Naming> onFolder,
      Consumer<Boolean> answer) {
    this.folders = List.copyOf(folders);
    this.onFolder = onFolder;
    this.answer = answer;
    getStyleClass().addAll("sheet", "refile-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    field.setPromptText(messages.text(words + ".prompt"));
    field.setAccessibleText(messages.text(words + ".prompt"));
    field.textProperty().addListener((_, _, _) -> refresh());
    list.getStyleClass().addAll("palette-list", "place-list");
    list.setAccessibleText(messages.text(words + ".folders"));
    list.setPlaceholder(SheetLabels.of(messages.text(words + ".none"), "palette-none"));
    list.setFocusTraversable(false);
    list.setCellFactory(_ -> new Cell());
    // One more pixel on each side is the border.
    list.prefHeightProperty().bind(list.fixedCellSizeProperty().multiply(ROWS).add(2));
    list.minHeightProperty().bind(list.fixedCellSizeProperty().multiply(3));
    // A screen reader stays in the field: it tells what Enter would take.
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, folder) -> {
          say("");
          field.setAccessibleHelp(folder == null ? "" : folder.name());
        });
    problem.getStyleClass().add("refusal-text");
    problem.setWrapText(true);
    problem.setMinHeight(USE_PREF_SIZE);
    Button move = new Button(messages.text(words + ".yes"));
    move.getStyleClass().add("primary-button");
    move.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
    move.setOnAction(_ -> take());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(false));
    FlowPane actions = new FlowPane(move, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            SheetLabels.of(title, "sheet-title"),
            SheetLabels.of(about, "sheet-text"),
            field,
            list,
            problem,
            actions);
    refresh();
    say("");
    addEventFilter(KeyEvent.KEY_PRESSED, event -> keyPressed(event, cancel));
  }

  @Override
  public void requestFocus() {
    field.requestFocus();
  }

  /** Where the name of a folder is typed. */
  public TextField field() {
    return field;
  }

  /** The names of the folders that can be chosen. */
  public List<String> shown() {
    return list.getItems().stream().map(Folder::name).toList();
  }

  private static String plain(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }

  private void refresh() {
    List<String> words =
        Stream.of(plain(field.getText()).split("\\s+")).filter(word -> !word.isEmpty()).toList();
    list.getItems()
        .setAll(
            folders.stream()
                .filter(folder -> words.stream().allMatch(plain(folder.name())::contains))
                .toList());
    select(0);
  }

  private void keyPressed(KeyEvent event, Button cancel) {
    int row = list.getSelectionModel().getSelectedIndex();
    switch (event.getCode()) {
      case UP -> select(row - 1);
      case DOWN -> select(row + 1);
      case PAGE_UP -> select(row - ROWS + 1);
      case PAGE_DOWN -> select(row + ROWS - 1);
      case ESCAPE -> answer(false);
      case ENTER -> {
        // With a modifier it is a shortcut of the window, pressed once too often.
        if (event.isShortcutDown()) {
          break;
        }
        if (cancel.isFocused()) {
          answer(false);
        } else {
          take();
        }
      }
      default -> {
        return;
      }
    }
    event.consume();
  }

  private void select(int row) {
    if (!list.getItems().isEmpty()) {
      int index = Math.clamp(row, 0, list.getItems().size() - 1);
      list.getSelectionModel().clearAndSelect(index);
      list.scrollTo(Math.max(0, index - ROWS / 2));
    }
  }

  private void take() {
    Folder chosen = list.getSelectionModel().getSelectedItem();
    if (chosen != null) {
      onFolder.accept(chosen.path(), this);
    }
  }

  @Override
  public void refuse(String reason) {
    say(reason);
    field.requestFocus();
  }

  @Override
  public void done() {
    answer(true);
  }

  private void say(String text) {
    problem.setText(text);
    problem.setVisible(!text.isEmpty());
    problem.setManaged(!text.isEmpty());
    if (!text.isEmpty()) {
      field.setAccessibleHelp(text);
    }
  }

  private void answer(boolean value) {
    Consumer<Boolean> once = answer;
    answer = _ -> {};
    once.accept(value);
  }

  private final class Cell extends ListCell<Folder> {
    private final Label name = new Label();

    Cell() {
      getStyleClass().add("palette-row");
      name.getStyleClass().add("palette-title");
      setPrefWidth(0);
      setGraphic(name);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && !isEmpty()) {
          list.getSelectionModel().clearAndSelect(getIndex());
          take();
        }
      });
    }

    @Override
    protected void updateItem(Folder folder, boolean empty) {
      super.updateItem(folder, empty);
      boolean filled = !empty && folder != null;
      name.setText(filled ? folder.name() : "");
      setAccessibleText(filled ? folder.name() : null);
    }
  }
}
