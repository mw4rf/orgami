package orgami.app.note;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;

/**
 * Asks for the title of a new note, for its kind if the user has declared some, and for its folder
 * if there are several; or for the line that is added to a note.
 */
public final class NewNoteSheet extends VBox {
  /**
   * What the user wants.
   *
   * @param kind the place of the kind in the list
   * @param folder the place of the folder in the list
   */
  public record Wanted(String title, int kind, int folder) {
    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Wanted[kind=" + kind + ", folder=" + folder + "]";
    }
  }

  private final TextField title = new SpokenField();
  private final ComboBox<String> kind = new ComboBox<>();
  private final ComboBox<String> folder = new ComboBox<>();
  private Consumer<Optional<Wanted>> answer;

  /**
   * @param kinds the names of the kinds of notes; the first one is chosen, and asked for if it is
   *     not the only one
   * @param folders the names of the folders that notes are in; the first one is chosen
   * @param answer called once; nothing if the user gives up
   */
  public NewNoteSheet(
      Messages messages,
      List<String> kinds,
      List<String> folders,
      Consumer<Optional<Wanted>> answer) {
    this(messages, "notes.new", kinds, folders, answer);
  }

  private NewNoteSheet(
      Messages messages,
      String keys,
      List<String> kinds,
      List<String> folders,
      Consumer<Optional<Wanted>> answer) {
    this.answer = answer;
    getStyleClass().addAll("sheet", "note-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label heading = new Label(messages.text(keys + ".title"));
    heading.getStyleClass().add("sheet-title");
    heading.setWrapText(true);
    title.setAccessibleText(messages.text(keys + ".name"));
    title.setPromptText(messages.text(keys + ".name"));
    getChildren().addAll(heading, title);
    addChoice(kind, messages.text("notes.new.kind"), kinds);
    addChoice(folder, messages.text("notes.new.folder"), folders);
    Button create = new Button(messages.text(keys + ".create"));
    create.getStyleClass().add("primary-button");
    create.disableProperty().bind(title.textProperty().map(String::isBlank));
    create.setOnAction(_ -> create());
    Button cancel = new Button(messages.text("note.cancel"));
    cancel.setOnAction(_ -> answer(Optional.empty()));
    FlowPane actions = new FlowPane(create, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren().add(actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE && !folder.isShowing() && !kind.isShowing()) {
            event.consume();
            answer(Optional.empty());
          } else if (event.getCode() == KeyCode.ENTER && title.isFocused()) {
            event.consume();
            create();
          }
        });
  }

  /** Shows a choice only if there is one. */
  private void addChoice(ComboBox<String> choice, String label, List<String> items) {
    choice.getItems().setAll(items);
    choice.getSelectionModel().select(0);
    if (items.size() > 1) {
      Label name = new Label(label);
      name.getStyleClass().add("field-name");
      name.setMinWidth(USE_PREF_SIZE);
      name.setLabelFor(choice);
      HBox line = new HBox(name, choice);
      line.getStyleClass().add("link-shown");
      getChildren().add(line);
    }
  }

  /**
   * Asks for a line of text.
   *
   * @param text what is in the field at first
   */
  public static NewNoteSheet ofLine(
      Messages messages, String text, Consumer<Optional<String>> answer) {
    NewNoteSheet sheet =
        new NewNoteSheet(
            messages,
            "notes.add",
            List.of(),
            List.of(),
            wanted -> answer.accept(wanted.map(Wanted::title)));
    sheet.title.setText(text);
    return sheet;
  }

  /** The field of the title. */
  public TextField title() {
    return title;
  }

  /** The choice of the kind, which is shown only if there are several. */
  public ComboBox<String> kind() {
    return kind;
  }

  /** The choice of the folder, which is shown only if there are several. */
  public ComboBox<String> folder() {
    return folder;
  }

  @Override
  public void requestFocus() {
    title.requestFocus();
  }

  private void create() {
    if (!title.getText().isBlank()) {
      answer(
          Optional.of(
              new Wanted(
                  title.getText().strip(),
                  kind.getSelectionModel().getSelectedIndex(),
                  folder.getSelectionModel().getSelectedIndex())));
    }
  }

  private void answer(Optional<Wanted> value) {
    Consumer<Optional<Wanted>> once = answer;
    answer = _ -> {};
    once.accept(value);
  }
}
