package orgami.app.note;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.engine.links.LinkCompletion.Candidate;

/**
 * Asks what a new link leads to: a field, and under it the headings and the files that have what is
 * typed. The keyboard stays in the fields: the arrows choose, Enter takes, Escape gives up.
 */
public final class LinkSheet extends VBox {
  /** How many places are looked for. */
  public static final int LIMIT = 50;

  private static final int ROWS = 8;

  /**
   * A place to link to.
   *
   * @param note where it is
   * @param candidate nothing for a new place, which is made if it is chosen
   */
  public record Row(String name, String note, Optional<Candidate> candidate) {
    private String spoken() {
      return note.isEmpty() ? name : name + ", " + note;
    }

    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Row[new=" + candidate.isEmpty() + "]";
    }
  }

  /**
   * What the user has chosen.
   *
   * @param candidate nothing for a new place
   * @param typed what was looked for: the name of a new place
   * @param shown the text of the link; blank for the name of the place
   */
  public record Choice(Optional<Candidate> candidate, String typed, String shown) {
    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Choice[new=" + candidate.isEmpty() + "]";
    }
  }

  /** Looks for places in the background. Only the answer to the last question comes. */
  public interface Search {
    void find(String typed, Consumer<List<Row>> found);
  }

  private final Messages messages;
  private final Search search;
  private final TextField field = new SpokenField();
  private final TextField shown = new SpokenField();
  private final ListView<Row> list = new ListView<>();
  private final Label none = new Label();
  private Consumer<Optional<Choice>> answer;

  /** Whether the list is not the one of what is typed yet. */
  private boolean searching;

  /** Whether Enter was pressed before the list was there. */
  private boolean takes;

  /**
   * @param selected what the link is to show, as far as it is known
   * @param answer called once; nothing if the user gives up
   */
  public LinkSheet(
      Messages messages, String selected, Search search, Consumer<Optional<Choice>> answer) {
    this(
        messages,
        messages.text("link.sheet.title"),
        messages.text("link.sheet.prompt"),
        selected,
        search,
        answer);
  }

  /**
   * @param title the question
   * @param prompt what to type
   */
  public LinkSheet(
      Messages messages,
      String title,
      String prompt,
      String selected,
      Search search,
      Consumer<Optional<Choice>> answer) {
    this.messages = messages;
    this.search = search;
    this.answer = answer;
    getStyleClass().addAll("sheet", "link-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label heading = new Label(title);
    heading.getStyleClass().add("sheet-title");
    heading.setWrapText(true);
    field.setPromptText(prompt);
    field.setAccessibleText(prompt);
    field.textProperty().addListener((_, _, _) -> find());

    none.getStyleClass().add("palette-none");
    none.setWrapText(true);
    list.getStyleClass().addAll("palette-list", "place-list");
    list.setAccessibleText(title);
    list.setPlaceholder(none);
    list.setFocusTraversable(false);
    list.setCellFactory(_ -> new Cell());
    // Always as high, so that the fields do not move with each key.
    list.prefHeightProperty()
        .bind(
            Bindings.createDoubleBinding(
                () -> list.getFixedCellSize() * ROWS + 3, list.fixedCellSizeProperty()));
    list.minHeightProperty().bind(list.prefHeightProperty());
    // A screen reader stays in the field: it tells what Enter would take.
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, row) -> field.setAccessibleHelp(row == null ? "" : row.spoken()));

    shown.setText(selected.replaceAll("\\s*\\R\\s*", " ").strip());
    shown.setPromptText(messages.text("link.sheet.shown.prompt"));
    Label name = new Label(messages.text("link.sheet.shown"));
    name.getStyleClass().add("field-name");
    name.setMinWidth(USE_PREF_SIZE);
    name.setLabelFor(shown);
    HBox.setHgrow(shown, Priority.ALWAYS);
    HBox line = new HBox(name, shown);
    line.getStyleClass().add("link-shown");

    Button insert = new Button(messages.text("link.sheet.insert"));
    insert.getStyleClass().add("primary-button");
    insert.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
    insert.setOnAction(_ -> take());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(insert, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, field, list, line, actions);
    addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    find();
  }

  /** Where the name of a place is typed. */
  public TextField field() {
    return field;
  }

  /** Where the text of the link is typed. */
  public TextField shown() {
    return shown;
  }

  /** What can be chosen, as it is shown. */
  public List<Row> rows() {
    return List.copyOf(list.getItems());
  }

  /** Whether the list is not the one of what is typed yet. */
  public boolean isSearching() {
    return searching;
  }

  @Override
  public void requestFocus() {
    field.requestFocus();
  }

  private void find() {
    searching = true;
    takes = false;
    none.setText(messages.text("link.sheet.searching"));
    search.find(
        field.getText(),
        found -> {
          searching = false;
          none.setText(messages.text("link.sheet.none"));
          list.getItems().setAll(found);
          select(0);
          if (takes) {
            take();
          }
        });
  }

  private void keyPressed(KeyEvent event) {
    int row = list.getSelectionModel().getSelectedIndex();
    boolean typing = field.isFocused() || shown.isFocused();
    if (event.getCode() == KeyCode.ESCAPE) {
      answer(Optional.empty());
    } else if (typing && event.getCode() == KeyCode.UP) {
      select(row - 1);
    } else if (typing && event.getCode() == KeyCode.DOWN) {
      select(row + 1);
    } else if (typing && event.getCode() == KeyCode.ENTER) {
      if (!event.isShortcutDown()) {
        take();
      }
    } else {
      return;
    }
    event.consume();
  }

  private void select(int row) {
    if (list.getItems().isEmpty()) {
      list.getSelectionModel().clearSelection();
    } else {
      int index = Math.clamp(row, 0, list.getItems().size() - 1);
      list.getSelectionModel().clearAndSelect(index);
      list.scrollTo(Math.max(0, index - ROWS / 2));
    }
  }

  private void take() {
    if (searching) {
      // What is in the list was found for another text.
      takes = true;
      return;
    }
    Row row = list.getSelectionModel().getSelectedItem();
    if (row != null) {
      answer(Optional.of(new Choice(row.candidate(), field.getText().strip(), shown.getText())));
    }
  }

  private void answer(Optional<Choice> value) {
    Consumer<Optional<Choice>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }

  private final class Cell extends ListCell<Row> {
    private final Label name = new Label();
    private final Label note = new Label();
    private final HBox line = new HBox(name, note);

    Cell() {
      getStyleClass().addAll("palette-row", "link-row");
      line.getStyleClass().add("palette-line");
      name.getStyleClass().add("palette-title");
      name.setMaxWidth(Double.MAX_VALUE);
      name.setMinWidth(0);
      HBox.setHgrow(name, Priority.ALWAYS);
      note.getStyleClass().add("palette-keys");
      note.setMinWidth(0);
      note.maxWidthProperty().bind(widthProperty().multiply(0.5));
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && getItem() != null) {
          getListView().getSelectionModel().clearAndSelect(getIndex());
          if (event.getClickCount() == 2) {
            take();
          }
        }
      });
    }

    @Override
    protected void updateItem(Row row, boolean empty) {
      super.updateItem(row, empty);
      boolean there = !empty && row != null;
      line.setVisible(there);
      name.setText(there ? row.name() : "");
      note.setText(there ? row.note() : "");
      setAccessibleText(there ? row.spoken() : null);
    }
  }
}
