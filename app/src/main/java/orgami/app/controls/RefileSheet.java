package orgami.app.controls;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.CapturePlace;
import orgami.app.model.RefileTargets;
import orgami.app.model.RefileTargets.Target;

/**
 * Asks which heading an entry goes under. The keyboard stays in the field, where a part of the name
 * is typed: the arrows choose, Enter moves the entry, Escape changes nothing.
 */
public final class RefileSheet extends VBox {
  private static final int ROWS = 9;

  private final RefileTargets targets;
  private final List<CapturePlace> recent;
  private final Set<CapturePlace> known;
  private final Messages messages;
  private final TextField field = new SpokenField();
  private final ListView<Target> list = new ListView<>();
  private Consumer<Optional<Target>> answer;

  /**
   * @param about the title of the entry
   * @param recent the headings that were chosen last, the latest first
   * @param answer called once; with nothing if the entry stays where it is
   */
  public RefileSheet(
      Messages messages,
      String about,
      RefileTargets targets,
      List<CapturePlace> recent,
      Consumer<Optional<Target>> answer) {
    this.messages = messages;
    this.targets = targets;
    this.recent = List.copyOf(recent);
    this.known = new HashSet<>(recent);
    this.answer = answer;
    getStyleClass().addAll("sheet", "refile-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    String name = messages.text("refile.title");

    field.setPromptText(messages.text("refile.prompt"));
    field.setAccessibleText(name + " " + messages.text("refile.prompt"));
    field.textProperty().addListener((_, _, _) -> refresh());
    Label none =
        label(messages.text(targets.isEmpty() ? "refile.empty" : "refile.none"), "palette-none");
    list.getStyleClass().addAll("palette-list", "place-list");
    list.setAccessibleText(name);
    list.setPlaceholder(none);
    list.setFocusTraversable(false);
    list.setCellFactory(_ -> new Cell());
    // One more pixel on each side is the border.
    list.prefHeightProperty().bind(list.fixedCellSizeProperty().multiply(ROWS).add(2));
    list.minHeightProperty().bind(list.fixedCellSizeProperty().multiply(3));

    Button move = new Button(messages.text("refile.yes"));
    move.getStyleClass().add("primary-button");
    move.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
    move.setOnAction(_ -> take());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(move, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(label(name, "sheet-title"), label(about, "sheet-text"), field, list, actions);
    refresh();
    addEventFilter(KeyEvent.KEY_PRESSED, event -> keyPressed(event, cancel));
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    return label;
  }

  @Override
  public void requestFocus() {
    field.requestFocus();
  }

  /** Where the name of a heading is typed. */
  public TextField field() {
    return field;
  }

  /** The names of the headings that can be chosen, as they are shown. */
  public List<String> shown() {
    return list.getItems().stream().map(Target::name).toList();
  }

  private void refresh() {
    list.getItems().setAll(targets.matching(field.getText(), recent));
    select(0);
  }

  private void keyPressed(KeyEvent event, Button cancel) {
    int row = list.getSelectionModel().getSelectedIndex();
    switch (event.getCode()) {
      case UP -> select(row - 1);
      case DOWN -> select(row + 1);
      case PAGE_UP -> select(row - ROWS + 1);
      case PAGE_DOWN -> select(row + ROWS - 1);
      case ESCAPE -> answer(Optional.empty());
      case ENTER -> {
        // With a modifier it is a shortcut of the window, pressed once too often.
        if (event.isShortcutDown()) {
          break;
        }
        if (cancel.isFocused()) {
          answer(Optional.empty());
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
    Target chosen = list.getSelectionModel().getSelectedItem();
    if (chosen != null) {
      answer(Optional.of(chosen));
    }
  }

  private void answer(Optional<Target> value) {
    Consumer<Optional<Target>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }

  private final class Cell extends ListCell<Target> {
    private final Label place = new Label();
    private final Label note = new Label();
    private final HBox line = new HBox(place, note);

    Cell() {
      getStyleClass().add("palette-row");
      line.getStyleClass().add("palette-line");
      place.getStyleClass().add("palette-title");
      place.setMaxWidth(Double.MAX_VALUE);
      place.setMinWidth(0);
      HBox.setHgrow(place, Priority.ALWAYS);
      note.getStyleClass().add("palette-keys");
      note.setMinWidth(Region.USE_PREF_SIZE);
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
          take();
        }
      });
    }

    @Override
    protected void updateItem(Target target, boolean empty) {
      super.updateItem(target, empty);
      boolean shown = !empty && target != null;
      line.setVisible(shown);
      place.setText(shown ? target.name() : "");
      note.setText(shown && known.contains(target.place()) ? messages.text("refile.recent") : "");
      setAccessibleText(
          shown ? target.name() + (note.getText().isEmpty() ? "" : ", " + note.getText()) : null);
    }
  }
}
