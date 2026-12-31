package orgami.app.controls;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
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
import orgami.app.command.PaletteItem.Kind;
import orgami.app.i18n.Messages;

/**
 * Every action by its name (plan/UI.md §4), then the views, the files and the entries, unless the
 * preferences order or choose them otherwise: a field and what matches what is typed in it. The
 * files and the entries are looked for elsewhere ({@link Names}) and come a moment later; those of
 * the text before stay until then. It lies over the window while it is open, and closes when the
 * focus goes elsewhere.
 *
 * <p>Keys: up, down, Page Up and Page Down choose; Enter runs what is chosen, unless it is not
 * available; Escape closes.
 *
 * <p>It also serves to go to a view by its key ({@link #openByKey}), as the agenda dispatcher of
 * Org does: what is typed is a key then, and runs what it chooses. And it goes to a file or an
 * entry by its name ({@link #toggleNames}), without the actions and the views.
 */
public final class CommandPalette extends StackPane {
  private static final PseudoClass UNAVAILABLE = PseudoClass.getPseudoClass("unavailable");

  /**
   * The files and the entries that are found.
   *
   * @param close the first one that has more than the letters in order, or -1
   */
  public record Lines(List<PaletteItem> items, int close) {
    public static final Lines NONE = new Lines(List.of(), -1);
  }

  /** Finds the files and the entries, in the background. */
  public interface Names {
    /**
     * Only the answer to the last question comes.
     *
     * @param typed if it is blank, the places opened last are found
     * @param wanted the kinds to look for, files or entries, in the order of the lines
     */
    void find(String typed, List<Kind> wanted, Consumer<Lines> found);

    /** The answer is not wanted any more. */
    void cancel();
  }

  private enum Mode {
    ALL(""),
    /** Keys of views are typed, not names. */
    KEYS("views."),
    /** Files and entries only. */
    NAMES("names.");

    private final String key;

    Mode(String key) {
      this.key = key;
    }
  }

  private final StackPane overlay;
  private final TextField field = new SpokenField();
  private final ListView<PaletteItem> list = new ListView<>();
  private final Messages messages;
  private final Label none;
  private final ChangeListener<Node> focus = (_, _, owner) -> focusMoved(owner);

  private List<PaletteItem> items = List.of();

  /** How many lines are in sight at most. */
  private final IntegerProperty rows = new SimpleIntegerProperty(this, "rows", 10);

  /** What it finds when it opens on everything, in the order of the lines. */
  private List<Kind> all = List.of(Kind.values());

  /** The same for the mode that it is open in. */
  private List<Kind> order = all;

  /** Where the files and entries come from when it opens on everything. */
  private final Names ofAll;

  private Names names;

  /** The lines of actions and views, in the order of the list. */
  private List<PaletteItem> own = List.of();

  /** The first of them that has more than the letters typed in order; null if none has. */
  private PaletteItem close;

  /** The lines of files and entries, in the order of the list. */
  private Lines others = Lines.NONE;

  /** Whether the files and entries are not those of what is typed yet. */
  private boolean searching;

  /** Whether the user has chosen a line since the last key. */
  private boolean moved;

  /** Whether Enter was pressed before there was anything to run. */
  private boolean takes;

  private Mode mode = Mode.ALL;

  private Node before;

  /** The first line in sight. */
  private int top;

  /**
   * @param overlay what lies over the content of the window
   * @param names finds what is no action and no view
   */
  public CommandPalette(Messages messages, StackPane overlay, Names names) {
    this.overlay = overlay;
    this.ofAll = names;
    this.names = names;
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
                .multiply(Bindings.max(1, Bindings.min(rows, Bindings.size(list.getItems()))))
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

  /**
   * Takes what the preferences say.
   *
   * @param most how many lines are in sight at most
   * @param shown what it finds when it opens on everything, in this order; the others are not
   *     looked for. It counts from the next time that it opens
   */
  public void follow(int most, List<Kind> shown) {
    rows.set(most);
    all = List.copyOf(shown);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** Whether the files and the entries are not those of what is typed yet. */
  public boolean isSearching() {
    return searching;
  }

  /** Opens the palette on some actions, or closes it. */
  public void toggle(List<PaletteItem> actions) {
    if (isOpen()) {
      close();
    } else {
      open(actions, Mode.ALL, ofAll);
    }
  }

  /**
   * Opens the palette on the files and the entries alone, or closes it.
   *
   * @param source finds them
   */
  public void toggleNames(Names source) {
    boolean shown = isOpen() && mode == Mode.NAMES;
    if (isOpen()) {
      close();
    }
    if (!shown) {
      open(List.of(), Mode.NAMES, source);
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
    open(actions, Mode.KEYS, ofAll);
  }

  private void open(List<PaletteItem> actions, Mode wanted, Names source) {
    mode = wanted;
    names = source;
    String kind = "palette." + mode.key;
    field.setPromptText(messages.text(kind + "prompt"));
    field.setAccessibleText(messages.text(kind + "name"));
    list.setAccessibleText(messages.text(kind + "name"));
    order = wanted == Mode.ALL ? all : List.of(Kind.values());
    items = actions.stream().filter(item -> order.contains(item.kind())).toList();
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    field.clear();
    list.getItems().clear();
    own = List.of();
    others = Lines.NONE;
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
    names.cancel();
    searching = false;
    takes = false;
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
    names.cancel();
    searching = false;
    takes = false;
    moved = false;
    List<PaletteItem> found =
        mode == Mode.KEYS ? PaletteItem.withKey(typed, items) : PaletteItem.matching(typed, items);
    if (mode == Mode.KEYS && isOpen() && found.size() == 1 && found.getFirst().isKey(typed)) {
      run(found.getFirst());
      return;
    }
    List<Kind> sought = order.stream().filter(kind -> !isOwn(kind)).toList();
    boolean more = mode != Mode.KEYS && isOpen() && !sought.isEmpty();
    own = mode == Mode.KEYS ? found : inOrder(found);
    close = own.stream().filter(item -> item.isClose(typed)).findFirst().orElse(null);
    // The places opened last are no answer to a name.
    if (!more || typed.isBlank()) {
      others = Lines.NONE;
    }
    showLines();
    top = 0;
    PaletteItem first = close;
    if (typed.isBlank()) {
      // What matches best is chosen even if it cannot run: Enter must not run something else.
      first = own.stream().filter(PaletteItem::available).findFirst().orElse(null);
    }
    select(first == null ? 0 : placeOf(first));
    searching = more;
    showNone();
    if (more) {
      names.find(typed, sought, this::found);
    }
  }

  private static boolean isOwn(Kind kind) {
    return kind == Kind.ACTION || kind == Kind.VIEW;
  }

  /**
   * Returns lines with those of one kind together, as the preferences order the kinds, after the
   * one whose key is typed.
   */
  private List<PaletteItem> inOrder(List<PaletteItem> lines) {
    String typed = field.getText();
    return Stream.concat(
            lines.stream().filter(item -> item.isKey(typed)),
            order.stream()
                .flatMap(kind ->
                    lines.stream().filter(item -> item.kind() == kind && !item.isKey(typed))))
        .toList();
  }

  private void showLines() {
    list.getItems()
        .setAll(
            mode == Mode.KEYS
                ? own
                : inOrder(Stream.concat(own.stream(), others.items().stream()).toList()));
  }

  /** Two lines may say the same: a line is itself only. */
  private int placeOf(PaletteItem item) {
    List<PaletteItem> lines = list.getItems();
    return IntStream.range(0, lines.size()).filter(i -> lines.get(i) == item).findFirst().orElse(0);
  }

  /** Whether an action or a view stays before every file and entry, whatever is found. */
  private boolean isBeforeOthers(PaletteItem item) {
    return item.isKey(field.getText())
        || order.stream().takeWhile(CommandPalette::isOwn).anyMatch(item.kind()::equals);
  }

  /**
   * Takes the files and the entries. What the user has chosen among the actions and the views stays
   * so; else the first line that matches closely is chosen, whatever its kind.
   */
  private void found(Lines lines) {
    searching = false;
    showNone();
    PaletteItem chosen = list.getSelectionModel().getSelectedItem();
    boolean ofOwn = chosen != null && isOwn(chosen.kind());
    boolean latest = field.getText().isBlank();
    others = lines;
    showLines();
    if (ofOwn && (moved || latest && isBeforeOthers(chosen))) {
      select(placeOf(chosen));
    } else if (latest && !moved) {
      select(0);
    } else {
      PaletteItem name =
          lines.items().isEmpty() ? null : lines.items().get(Math.max(lines.close(), 0));
      PaletteItem closest = lines.close() < 0 ? null : name;
      int place;
      if (moved) {
        place = name == null ? list.getItems().size() - 1 : placeOf(name);
      } else {
        place =
            Stream.of(close, closest)
                .filter(Objects::nonNull)
                .mapToInt(this::placeOf)
                .min()
                .orElse(0);
      }
      select(place);
      moved = false;
    }
    if (takes) {
      takes = false;
      run(list.getSelectionModel().getSelectedItem());
    }
  }

  private void showNone() {
    String key =
        mode == Mode.KEYS
            ? "palette.views.none"
            : searching
                ? "palette.searching"
                : field.getText().isBlank() ? "palette.names.none" : "palette.none";
    none.setText(messages.text(key));
  }

  private void select(int index) {
    if (list.getItems().isEmpty()) {
      list.getSelectionModel().clearSelection();
      return;
    }
    int row = Math.clamp(index, 0, list.getItems().size() - 1);
    list.getSelectionModel().clearAndSelect(row);
    top = Math.clamp(top, Math.max(0, row - rows.get() + 1), row);
    list.scrollTo(top);
  }

  private void move(int step) {
    moved = true;
    select(list.getSelectionModel().getSelectedIndex() + step);
  }

  private void keyPressed(KeyEvent event) {
    switch (event.getCode()) {
      case UP -> move(-1);
      case DOWN -> move(1);
      case PAGE_UP -> move(1 - rows.get());
      case PAGE_DOWN -> move(rows.get() - 1);
      case ENTER -> {
        // With a modifier it is the shortcut of a command, which is not meant here.
        if (!event.isShortcutDown() && !event.isAltDown() && !event.isControlDown()) {
          take();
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

  /** Runs what is chosen, once it is known if the user has not chosen it. */
  private void take() {
    PaletteItem chosen = list.getSelectionModel().getSelectedItem();
    boolean known =
        field.getText().isBlank()
            ? chosen != null && isBeforeOthers(chosen)
            : close != null && isBeforeOthers(close);
    if (searching && !moved && !known) {
      takes = true;
    } else {
      run(chosen);
    }
  }

  private void run(PaletteItem item) {
    if (item != null && item.available()) {
      // An action may need what had the focus, or give it to something else.
      close();
      item.action().run();
    }
  }

  /** What a file or an entry is; the others say it themselves. */
  private Optional<String> kind(PaletteItem item) {
    return switch (item.kind()) {
      case ACTION, VIEW -> Optional.empty();
      case FILE -> Optional.of(messages.text("palette.kind.file"));
      case ENTRY -> Optional.of(messages.text("palette.kind.entry"));
    };
  }

  private String spoken(PaletteItem item) {
    if (item.isName()) {
      return Stream.of(
              Optional.of(item.title()),
              item.available() ? kind(item) : Optional.<String>empty(),
              item.place())
          .flatMap(Optional::stream)
          .collect(Collectors.joining(", "));
    }
    String name =
        item.key().map(key -> messages.text("palette.key", item.title(), key)).orElse(item.title());
    return item.reason().map(reason -> name + ", " + reason).orElse(name);
  }

  private final class Cell extends ListCell<PaletteItem> {
    private final Label title = new Label();
    private final Label reason = new Label();
    private final Label keys = new Label();
    private final HBox line = new HBox(title, reason, keys);
    private final BooleanProperty named = new SimpleBooleanProperty();

    Cell() {
      getStyleClass().add("palette-row");
      line.getStyleClass().add("palette-line");
      title.getStyleClass().add("palette-title");
      reason.getStyleClass().add("palette-reason");
      keys.getStyleClass().add("palette-keys");
      // A long title leaves some room for the place.
      title
          .maxWidthProperty()
          .bind(
              Bindings.when(named).then(widthProperty().multiply(0.6)).otherwise(Double.MAX_VALUE));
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

    /**
     * The name of an action is whole. In a narrow window its keys give way, which the menu has too;
     * a name that has no room even then is cut.
     */
    @Override
    protected void layoutChildren() {
      if (!isEmpty() && !named.get()) {
        // The reason between the two may be empty, and has its distance all the same.
        double room = getWidth() - snappedLeftInset() - snappedRightInset() - line.getSpacing();
        double whole = Math.ceil(title.prefWidth(-1));
        show(whole + line.getSpacing() + Math.ceil(keys.prefWidth(-1)) <= room);
        title.setMinWidth(Math.clamp(room, 0, whole));
      }
      super.layoutChildren();
    }

    private void show(boolean there) {
      keys.setVisible(there);
      keys.setManaged(there);
    }

    @Override
    protected void updateItem(PaletteItem item, boolean empty) {
      super.updateItem(item, empty);
      boolean shown = !empty && item != null;
      line.setVisible(shown);
      pseudoClassStateChanged(UNAVAILABLE, shown && !item.available());
      title.setText(shown ? item.title() : "");
      reason.setText(shown ? item.reason().or(item::place).orElse("") : "");
      // The name of an action has its room; that of an entry may be of any length.
      boolean name = shown && item.isName();
      named.set(name);
      title.setMinWidth(name ? 0 : Region.USE_PREF_SIZE);
      show(true);
      reason.setPrefWidth(name ? 0 : Region.USE_COMPUTED_SIZE);
      keys.setText(!shown ? "" : name && item.available() ? kind(item).orElse("") : item.keys());
      setAccessibleText(shown ? spoken(item) : null);
    }
  }
}
