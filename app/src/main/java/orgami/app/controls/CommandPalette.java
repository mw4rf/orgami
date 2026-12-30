package orgami.app.controls;

import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.command.PaletteItem;
import orgami.app.i18n.Messages;

/**
 * Every action by its name (plan/UI.md §4): a field and the actions that match what is typed in it.
 * It lies over the window while it is open, and closes when the focus goes elsewhere.
 *
 * <p>Keys: up, down, Page Up and Page Down choose; Enter runs what is chosen, unless it is not
 * available; Escape closes.
 *
 * <p>It also serves to go to a view by its key ({@link #openByKey}), as the agenda dispatcher of
 * Org does: what is typed is a key then, and runs what it chooses.
 */
public final class CommandPalette extends StackPane {
  private static final PseudoClass UNAVAILABLE = PseudoClass.getPseudoClass("unavailable");
  private static final int ROWS = 10;

  private final StackPane overlay;
  private final TextField field = new SpokenField();
  private final ListView<PaletteItem> list = new ListView<>();
  private final Messages messages;
  private final Label none;
  private final ChangeListener<Node> focus = (_, _, owner) -> focusMoved(owner);

  private List<PaletteItem> items = List.of();

  /** Whether keys are typed, not names. */
  private boolean byKey;

  private Node before;

  /** The first line in sight. */
  private int top;

  /**
   * @param overlay what lies over the content of the window
   */
  public CommandPalette(Messages messages, StackPane overlay) {
    this.overlay = overlay;
    this.messages = messages;
    getStyleClass().add("palette");
    field.getStyleClass().add("palette-field");
    field.textProperty().addListener((_, _, _) -> filter());
    field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);

    none = new Label();
    none.getStyleClass().add("palette-none");
    list.getStyleClass().add("palette-list");
    list.setPlaceholder(none);
    list.setFocusTraversable(false);
    list.setCellFactory(_ -> new Cell());
    list.prefHeightProperty()
        .bind(
            list.fixedCellSizeProperty()
                .multiply(Bindings.max(1, Bindings.min(ROWS, Bindings.size(list.getItems()))))
                .add(1));
    list.setMinHeight(0);
    // A screen reader stays in the field: it tells what Enter would run.
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, item) -> field.setAccessibleHelp(item == null ? "" : spoken(item)));

    VBox card = new VBox(field, list);
    card.getStyleClass().add("palette-card");
    card.setMaxHeight(Region.USE_PREF_SIZE);
    // What is clicked around the card is not meant for what lies under the palette.
    card.addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          close();
          event.consume();
        });
    getChildren().add(card);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** Opens the palette on some actions, or closes it. */
  public void toggle(List<PaletteItem> actions) {
    if (isOpen()) {
      close();
    } else {
      open(actions, false);
    }
  }

  /**
   * Opens it on what a key chooses. One that is complete runs at once, unless it is the start of
   * another one: Enter then decides.
   */
  public void openByKey(List<PaletteItem> actions) {
    if (isOpen()) {
      close();
    }
    open(actions, true);
  }

  private void open(List<PaletteItem> actions, boolean keys) {
    byKey = keys;
    String kind = keys ? "palette.views." : "palette.";
    field.setPromptText(messages.text(kind + "prompt"));
    field.setAccessibleText(messages.text(kind + "name"));
    list.setAccessibleText(messages.text(kind + "name"));
    none.setText(messages.text(kind + "none"));
    items = List.copyOf(actions);
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    field.clear();
    filter();
    field.requestFocus();
    scene.focusOwnerProperty().addListener(focus);
  }

  /** Closes the palette and gives the focus back. */
  private void close() {
    remove();
    if (before != null && before.getScene() == overlay.getScene()) {
      before.requestFocus();
    } else {
      overlay.getScene().getRoot().requestFocus();
    }
    before = null;
  }

  private void remove() {
    overlay.getScene().focusOwnerProperty().removeListener(focus);
    overlay.getChildren().remove(this);
  }

  private void focusMoved(Node owner) {
    for (Node node = owner; node != null; node = node.getParent()) {
      if (node == this) {
        return;
      }
    }
    if (isOpen()) {
      remove();
    }
  }

  private void filter() {
    String typed = field.getText();
    List<PaletteItem> found =
        byKey ? PaletteItem.withKey(typed, items) : PaletteItem.matching(typed, items);
    if (byKey && isOpen() && found.size() == 1 && found.getFirst().isKey(typed)) {
      run(found.getFirst());
      return;
    }
    list.getItems().setAll(found);
    top = 0;
    int first = 0;
    // What matches best stays chosen even if it cannot run: Enter must not run something else.
    while (field.getText().isBlank() && first < found.size() && !found.get(first).available()) {
      first++;
    }
    select(first < found.size() ? first : 0);
  }

  private void select(int index) {
    if (list.getItems().isEmpty()) {
      list.getSelectionModel().clearSelection();
      return;
    }
    int row = Math.clamp(index, 0, list.getItems().size() - 1);
    list.getSelectionModel().clearAndSelect(row);
    top = Math.clamp(top, Math.max(0, row - ROWS + 1), row);
    list.scrollTo(top);
  }

  private void move(int step) {
    select(list.getSelectionModel().getSelectedIndex() + step);
  }

  private void keyPressed(KeyEvent event) {
    switch (event.getCode()) {
      case UP -> move(-1);
      case DOWN -> move(1);
      case PAGE_UP -> move(1 - ROWS);
      case PAGE_DOWN -> move(ROWS - 1);
      case ENTER -> {
        // With a modifier it is the shortcut of a command, which is not meant here.
        if (!event.isShortcutDown() && !event.isAltDown() && !event.isControlDown()) {
          run(list.getSelectionModel().getSelectedItem());
        }
      }
      case ESCAPE -> close();
      // There is nowhere else to go in the palette.
      case TAB -> {}
      default -> {
        return;
      }
    }
    event.consume();
  }

  private void run(PaletteItem item) {
    if (item != null && item.available()) {
      // An action may need what had the focus, or give it to something else.
      close();
      item.action().run();
    }
  }

  private String spoken(PaletteItem item) {
    String name =
        item.key().map(key -> messages.text("palette.key", item.title(), key)).orElse(item.title());
    return item.reason().map(reason -> name + ", " + reason).orElse(name);
  }

  private final class Cell extends ListCell<PaletteItem> {
    private final Label title = new Label();
    private final Label reason = new Label();
    private final Label keys = new Label();
    private final HBox line = new HBox(title, reason, keys);

    Cell() {
      getStyleClass().add("palette-row");
      line.getStyleClass().add("palette-line");
      title.getStyleClass().add("palette-title");
      reason.getStyleClass().add("palette-reason");
      keys.getStyleClass().add("palette-keys");
      title.setMinWidth(Region.USE_PREF_SIZE);
      keys.setMinWidth(Region.USE_PREF_SIZE);
      reason.setMinWidth(0);
      reason.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(reason, Priority.ALWAYS);
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY) {
          CommandPalette.this.run(getItem());
        }
      });
    }

    @Override
    protected void updateItem(PaletteItem item, boolean empty) {
      super.updateItem(item, empty);
      boolean shown = !empty && item != null;
      line.setVisible(shown);
      pseudoClassStateChanged(UNAVAILABLE, shown && !item.available());
      title.setText(shown ? item.title() : "");
      reason.setText(shown ? item.reason().orElse("") : "");
      keys.setText(shown ? item.keys() : "");
      setAccessibleText(shown ? spoken(item) : null);
    }
  }
}
