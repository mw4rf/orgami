package orgami.app.controls;

import java.util.List;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;

/**
 * A place, on a button, and under it, once the button is pressed, a field and the places that have
 * what is typed. The keyboard stays in the field: the arrows choose, Enter takes, Escape closes.
 */
public final class PlaceChooser extends VBox {
  private static final int ROWS = 6;

  /**
   * A place that can be chosen.
   *
   * @param note what it is, if its name does not say it
   */
  public record Row(String name, String note, Runnable chosen) {
    private String spoken() {
      return note.isEmpty() ? name : name + ", " + note;
    }

    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Row[length=" + name.length() + "]";
    }
  }

  private final Button button = new Button();
  private final TextField field = new SpokenField();
  private final ListView<Row> list = new ListView<>();
  private final VBox panel = new VBox(field, list);
  private final Function<String, List<Row>> rows;
  private final String name;

  /**
   * @param name what the place is for, for a screen reader
   * @param rows returns the places for a text, the best first; for all of them if it is blank
   */
  public PlaceChooser(Messages messages, String name, Function<String, List<Row>> rows) {
    this.rows = rows;
    this.name = name;
    getStyleClass().add("place-chooser");
    button.getStyleClass().add("place-button");
    button.setMnemonicParsing(false);
    button.setMaxWidth(Double.MAX_VALUE);
    button.setOnAction(_ -> toggle());
    panel.getStyleClass().add("place-panel");
    field.setPromptText(messages.text("capture.where.prompt"));
    field.setAccessibleText(messages.text("capture.where.prompt"));
    field.textProperty().addListener((_, _, _) -> refresh());
    field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);

    Label none = new Label(messages.text("capture.where.none"));
    none.getStyleClass().add("palette-none");
    none.setWrapText(true);
    list.getStyleClass().addAll("palette-list", "place-list");
    list.setAccessibleText(name);
    list.setPlaceholder(none);
    list.setFocusTraversable(false);
    list.setCellFactory(_ -> new Cell());
    list.prefHeightProperty()
        .bind(
            list.fixedCellSizeProperty()
                .multiply(Bindings.max(1, Bindings.min(ROWS, Bindings.size(list.getItems()))))
                .add(3));
    list.minHeightProperty().bind(list.prefHeightProperty());
    // A screen reader stays in the field: it tells what Enter would take.
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, row) -> field.setAccessibleHelp(row == null ? "" : row.spoken()));
    getChildren().add(button);
  }

  /** Shows the place that is chosen. */
  public void show(String place) {
    button.setText(place);
    button.setAccessibleText(name + ", " + place);
  }

  /** Looks for the places again, if they are shown. */
  public void refresh() {
    if (isOpen()) {
      list.getItems().setAll(rows.apply(field.getText()));
      list.getSelectionModel().clearAndSelect(0);
      list.scrollTo(0);
    }
  }

  public boolean isOpen() {
    return getChildren().contains(panel);
  }

  /** The button that shows the place. */
  public Button button() {
    return button;
  }

  /** Where the name of a place is typed. */
  public TextField field() {
    return field;
  }

  /** What can be chosen, as it is shown. */
  public List<Row> shown() {
    return List.copyOf(list.getItems());
  }

  private void toggle() {
    if (isOpen()) {
      close();
    } else {
      getChildren().add(panel);
      field.clear();
      refresh();
      field.requestFocus();
    }
  }

  private void close() {
    // Else the focus goes to the next control for a moment.
    button.requestFocus();
    getChildren().remove(panel);
  }

  private void keyPressed(KeyEvent event) {
    int row = list.getSelectionModel().getSelectedIndex();
    switch (event.getCode()) {
      case UP -> select(row - 1);
      case DOWN -> select(row + 1);
      case ENTER -> {
        if (event.isShortcutDown()) {
          return;
        }
        take(list.getSelectionModel().getSelectedItem());
      }
      case ESCAPE -> close();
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

  private void take(Row row) {
    if (row != null) {
      close();
      row.chosen().run();
    }
  }

  private final class Cell extends ListCell<Row> {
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
        if (event.getButton() == MouseButton.PRIMARY) {
          take(getItem());
        }
      });
    }

    @Override
    protected void updateItem(Row row, boolean empty) {
      super.updateItem(row, empty);
      boolean shown = !empty && row != null;
      line.setVisible(shown);
      place.setText(shown ? row.name() : "");
      note.setText(shown ? row.note() : "");
      setAccessibleText(shown ? row.spoken() : null);
    }
  }
}
