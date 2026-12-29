package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import orgami.engine.preferences.CapturePreferences.Template;

/**
 * The templates of new entries. The arrows show what each gives; its key, or Enter, chooses it and
 * goes on. A key of several characters is typed one after the other.
 */
public final class TemplateList extends ListView<Template> {
  private static final int ROWS = 5;

  private String typed = "";

  /**
   * @param none how the template without a name is called
   * @param shown told each time another one is selected
   * @param chosen called once the user is done with the list
   */
  public TemplateList(String name, String none, Consumer<Template> shown, Runnable chosen) {
    getStyleClass().addAll("palette-list", "template-list");
    setAccessibleText(name);
    setCellFactory(_ -> new Cell(none, chosen));
    prefHeightProperty()
        .bind(
            fixedCellSizeProperty()
                .multiply(Bindings.max(1, Bindings.min(ROWS, Bindings.size(getItems()))))
                .add(3));
    minHeightProperty().bind(prefHeightProperty());
    getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, template) -> {
          if (template != null) {
            shown.accept(template);
          }
        });
    focusedProperty().addListener((_, _, _) -> typed = "");
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ENTER && !event.isShortcutDown()) {
            event.consume();
            chosen.run();
          } else if (event.getCode() == KeyCode.SPACE) {
            // It is a character here, and the list would clear the selection.
            event.consume();
          }
        });
    addEventHandler(
        KeyEvent.KEY_TYPED,
        event -> {
          if (!event.isShortcutDown() && !event.isControlDown() && type(event.getCharacter())) {
            event.consume();
            chosen.run();
          }
        });
  }

  /** Shows templates; the first one is the current one. */
  public void show(List<Template> templates, Template current) {
    if (!getItems().equals(templates)) {
      getItems().setAll(templates);
    }
    int index = Math.max(0, templates.indexOf(current));
    if (getSelectionModel().getSelectedIndex() != index) {
      getSelectionModel().clearAndSelect(index);
    }
  }

  /** Adds characters to the key that is typed; returns whether it is the one of a template. */
  private boolean type(String characters) {
    if (characters.isEmpty() || characters.chars().anyMatch(Character::isISOControl)) {
      return false;
    }
    if (starting(typed + characters).isEmpty()) {
      typed = "";
    }
    typed += characters;
    List<Template> left = starting(typed);
    if (left.isEmpty()) {
      typed = "";
      return false;
    }
    Optional<Template> exact =
        left.stream()
            .filter(template -> template.key().filter(typed::equals).isPresent())
            .findFirst();
    Template next = exact.orElse(left.getFirst());
    getSelectionModel().clearAndSelect(getItems().indexOf(next));
    scrollTo(next);
    // Another key may go on from there; Enter then takes the short one.
    boolean done =
        exact.isPresent()
            && left.stream().allMatch(template -> template.key().equals(exact.get().key()));
    if (done) {
      typed = "";
    }
    return done;
  }

  private List<Template> starting(String key) {
    return getItems().stream()
        .filter(template -> template.key().filter(other -> other.startsWith(key)).isPresent())
        .toList();
  }

  private static final class Cell extends ListCell<Template> {
    private final Label key = new Label();
    private final Label name = new Label();
    private final HBox line = new HBox(key, name);
    private final String none;

    Cell(String none, Runnable chosen) {
      this.none = none;
      getStyleClass().add("palette-row");
      line.getStyleClass().add("palette-line");
      key.getStyleClass().addAll("palette-keys", "template-key");
      key.setMinWidth(USE_PREF_SIZE);
      name.getStyleClass().add("palette-title");
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && getItem() != null) {
          chosen.run();
        }
      });
    }

    @Override
    protected void updateItem(Template template, boolean empty) {
      super.updateItem(template, empty);
      boolean shown = !empty && template != null;
      line.setVisible(shown);
      String title = !shown ? "" : template.name().isEmpty() ? none : template.name();
      key.setText(shown ? template.key().orElse("") : "");
      name.setText(title);
      setAccessibleText(
          shown ? template.key().map(typed -> title + ", " + typed).orElse(title) : null);
    }
  }
}
