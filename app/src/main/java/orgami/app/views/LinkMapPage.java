package orgami.app.views;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.LinkMapView;
import orgami.app.controls.ListFocusRing;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.links.MapPicture;
import orgami.app.links.MapPicture.Point;
import orgami.app.links.MapPicture.Scope;
import orgami.app.links.PlaceNames;
import orgami.app.model.TypeAhead;
import orgami.app.session.WorkspaceContent;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.links.Backlinks;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The page of the map of the links, with the same files in a list beside it: the list is what a
 * screen reader reads. What is selected in one is in the other. The map is made in the background;
 * the former one stays until it is there. Used on the JavaFX Application Thread.
 */
public final class LinkMapPage {
  private static final Log LOG = Log.of(LinkMapPage.class);
  private static final int FARTHEST = 3;

  private final Messages messages;
  private final Background.Slot slot;
  private final Runnable onSelected;
  private final Consumer<Path> open;
  private final Function<WorkspaceContent, PlaceNames> names;
  private final LinkMapView view;
  private final ListView<Point> list = new ListView<>();
  private final ChoiceButton scopes;
  private final Button center;
  private final Label status = new Label();
  private final StackPane middle = new StackPane();
  private final BorderPane page = new BorderPane();
  private final TypeAhead typing = new TypeAhead();

  private Scope scope = Scope.WHOLE;

  /** What the choices are around: the file that is selected, or that was before the map opened. */
  private Optional<Path> subject = Optional.empty();

  private WorkspaceContent content;
  private Backlinks links;

  /** What is made or shown; nothing before the first map. */
  private Optional<Asked> asked = Optional.empty();

  /** Grows with each map that is asked for, so that one that nobody wants ends early. */
  private volatile long requests;

  /** Whether the keyboard goes to the map once it is there. */
  private boolean awaited;

  /** Whether the list follows the map, or the map the list. */
  private boolean following;

  private record Asked(Backlinks links, Scope scope) {}

  /**
   * @param onSelected runs when {@link #selected} is another one
   * @param open opens a file
   * @param names what the files of a state are called
   */
  public LinkMapPage(
      Background background,
      Messages messages,
      Runnable onSelected,
      Consumer<Path> open,
      Function<WorkspaceContent, PlaceNames> names) {
    this.messages = messages;
    this.slot = background.slot();
    this.onSelected = onSelected;
    this.open = open;
    this.names = names;
    this.view = new LinkMapView(messages.text("map.title"));
    this.scopes = new ChoiceButton(messages.text("map.scope"));
    this.center = new Button(messages.text("map.center"));

    scopes.setMaxWidth(320);
    scopes.setMinWidth(0);
    center.setMinWidth(Button.USE_PREF_SIZE);
    center.setOnAction(_ -> choose(new Scope(selected(), scope.distance())));
    HBox bar =
        new HBox(
            scopes,
            center,
            space(),
            icon(Icon.REMOVE, "map.zoom-out", view::zoomOut),
            icon(Icon.ADD, "map.zoom-in", view::zoomIn),
            icon(Icon.FIT, "map.fit", view::fit));
    bar.getStyleClass().add("map-bar");
    status.getStyleClass().add("map-status");
    status.setWrapText(true);

    list.getStyleClass().add("map-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("map.list"));
    list.setCellFactory(_ -> new Cell());
    list.setMinHeight(0);
    VBox.setVgrow(list, Priority.ALWAYS);
    VBox side = new VBox(list);
    side.getStyleClass().add("map-side");
    side.prefWidthProperty().bind(page.widthProperty().multiply(0.32));
    side.setMinWidth(0);
    side.setMaxWidth(260);

    page.getStyleClass().add("map-page");
    page.setMinSize(0, 0);
    page.setTop(new VBox(bar, status));
    page.setCenter(middle);
    page.setRight(side);

    view.setOnOpen(index -> open.accept(view.picture().points().get(index).file()));
    view.selectedProperty().addListener((_, _, index) -> followMap(index.intValue()));
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, point) -> {
          if (!following && point != null) {
            view.select(view.picture().indexOf(point.file()));
          }
        });
    view.addEventHandler(KeyEvent.KEY_TYPED, this::type);
    list.addEventHandler(KeyEvent.KEY_TYPED, this::type);
    list.addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ENTER && !event.isShortcutDown()) {
            event.consume();
            selected().ifPresent(open);
          }
        });
    showChoices();
    showStatus();
  }

  private static Node space() {
    HBox space = new HBox();
    HBox.setHgrow(space, Priority.ALWAYS);
    return space;
  }

  private Button icon(Icon icon, String key, Runnable action) {
    Button button = new Button();
    button.setGraphic(icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(Button.USE_PREF_SIZE);
    button.setAccessibleText(messages.text(key));
    button.setTooltip(new Tooltip(messages.text(key)));
    button.getStyleClass().add("icon-button");
    button.setMinWidth(Button.USE_PREF_SIZE);
    button.setOnAction(_ -> action.run());
    return button;
  }

  public Node node() {
    return page;
  }

  public LinkMapView view() {
    return view;
  }

  /** Gives the keyboard to the map; until it is there, to what chooses its part. */
  public void focus() {
    awaited = view.getScene() == null;
    (awaited ? scopes : view).requestFocus();
  }

  /** The files of the map, by their names. */
  public ListView<Point> list() {
    return list;
  }

  /** The file that is selected. */
  public Optional<Path> selected() {
    int index = view.selectedProperty().get();
    return index < 0 ? Optional.empty() : Optional.of(view.picture().points().get(index).file());
  }

  // --- What is shown ---------------------------------------------------------

  /**
   * Prepares the page for a user who comes to it.
   *
   * @param from the file that was shown or selected: it is selected on the map, and a map around a
   *     file is around this one
   */
  public void open(Optional<Path> from) {
    if (from.isEmpty()) {
      return;
    }
    subject = from;
    wanted = from;
    if (scope.center().isPresent()) {
      scope = new Scope(from, scope.distance());
    }
    // The picture that is there may already have it.
    view.select(view.picture().indexOf(from.get()));
    showChoices();
  }

  /** The file to select once the map has it. */
  private Optional<Path> wanted = Optional.empty();

  /** Shows a part of the map, that of the whole workspace or that around a file. */
  public void choose(Scope wantedScope) {
    scope = wantedScope;
    showChoices();
    if (content != null) {
      make();
    }
  }

  /** Follows the files; nothing is made again as long as the links are the same. */
  public void show(WorkspaceContent content, Backlinks links) {
    this.content = content;
    this.links = links;
    make();
  }

  private void make() {
    if (scope.center().filter(file -> content.outline(file).isEmpty()).isPresent()) {
      // The file is gone.
      scope = Scope.WHOLE;
      showChoices();
    }
    Asked now = new Asked(links, scope);
    if (asked
        .filter(before -> before.links() == links && before.scope().equals(scope))
        .isPresent()) {
      return;
    }
    asked = Optional.of(now);
    long request = ++requests;
    WorkspaceContent state = content;
    PlaceNames named = names.apply(state);
    MapPicture before = view.picture();
    if (before == MapPicture.EMPTY) {
      status.setText(messages.text("map.loading"));
    }
    slot.submit(
        () ->
            MapPicture.of(
                state, now.links(), named, now.scope(), before, () -> request != requests),
        made -> show(made, !before.scope().equals(made.scope())),
        failure -> {
          asked = Optional.empty();
          LOG.error("The map of the links could not be made: {0}", LogValue.type(failure));
        });
  }

  private void show(MapPicture picture, boolean whole) {
    Optional<Path> chosen = wanted.or(this::selected);
    wanted = Optional.empty();
    following = true;
    view.show(picture, whole);
    List<Point> points = new ArrayList<>(picture.points());
    points.sort(
        Comparator.comparing((Point point) -> TypeAhead.folded(point.name()))
            .thenComparing(Point::name)
            .thenComparing(Point::file));
    list.getItems().setAll(points);
    following = false;
    int index = chosen.map(picture::indexOf).orElse(-1);
    view.select(index);
    // It may be the same place of another picture.
    followMap(index);
    boolean focused = view.isFocused() || list.isFocused();
    boolean any = !picture.points().isEmpty();
    String none = picture.scope().center().isPresent() ? "map.none.around" : "map.none";
    middle
        .getChildren()
        .setAll(
            any
                ? view
                : new MessagePane(messages.text(none + ".title"), messages.text(none + ".text")));
    list.setVisible(any);
    if (awaited && scopes.isFocused() && any) {
      view.requestFocus();
    } else if (focused && !any) {
      awaited = true;
      scopes.requestFocus();
    }
    awaited &= !any;
    showStatus();
  }

  private void followMap(int index) {
    if (following) {
      return;
    }
    following = true;
    if (index < 0) {
      list.getSelectionModel().clearSelection();
    } else {
      Point point = view.picture().points().get(index);
      if (!Objects.equals(list.getSelectionModel().getSelectedItem(), point)) {
        list.getSelectionModel().select(point);
        list.scrollTo(point);
      }
      subject = Optional.of(point.file());
      wanted = Optional.empty();
    }
    following = false;
    showChoices();
    onSelected.run();
  }

  // --- The bar ---------------------------------------------------------------

  private void showChoices() {
    // Around the file that the map is around, or else around the one that is selected.
    Optional<Path> around = scope.center().or(() -> subject);
    List<ChoiceButton.Choice> choices = new ArrayList<>();
    choices.add(
        new ChoiceButton.Choice(
            messages.text("map.whole"), scope.equals(Scope.WHOLE), () -> choose(Scope.WHOLE)));
    around
        .filter(file -> content != null && content.outline(file).isPresent())
        .ifPresent(file ->
            IntStream.rangeClosed(1, FARTHEST)
                .mapToObj(distance -> new Scope(Optional.of(file), distance))
                .map(
                    one -> new ChoiceButton.Choice(name(one), scope.equals(one), () -> choose(one)))
                .forEach(choices::add));
    scopes.show(scope.center().isPresent() ? name(scope) : messages.text("map.whole"), choices);
    boolean other = scope.center().isPresent() && !scope.center().equals(selected());
    center.setVisible(scope.center().isPresent());
    center.setManaged(scope.center().isPresent());
    center.setDisable(!other || selected().isEmpty());
  }

  private String name(Scope around) {
    Path file = around.center().orElseThrow();
    return messages.text(
        "map.around",
        content == null ? "" : names.apply(content).name(file, Optional.empty()),
        messages.count("map.links", around.distance()));
  }

  private void showStatus() {
    MapPicture picture = view.picture();
    if (picture == MapPicture.EMPTY) {
      status.setText(messages.text("map.loading"));
      return;
    }
    List<String> parts = new ArrayList<>();
    parts.add(messages.count("map.files", picture.points().size()));
    parts.add(messages.count("map.links", picture.map().total()));
    if (picture.scope().equals(Scope.WHOLE) && picture.map().unlinked() > 0) {
      parts.add(messages.count("map.unlinked", picture.map().unlinked()));
    }
    status.setText(String.join(" · ", parts));
  }

  // --- The keyboard and the list ---------------------------------------------

  /** Goes to the file whose name starts with what is typed, from the map as from the list. */
  private void type(KeyEvent event) {
    String character = event.getCharacter();
    long now = System.nanoTime();
    if (event.isShortcutDown()
        || event.isControlDown()
        || event.isMetaDown()
        || character.isEmpty()
        || character.codePointAt(0) < ' '
        || character.codePointAt(0) == 0x7F
        || character.equals(" ") && !typing.isActive(now)) {
      return;
    }
    event.consume();
    OptionalInt found =
        typing.type(
            character,
            list.getItems().size(),
            index -> list.getItems().get(index).name(),
            list.getSelectionModel().getSelectedIndex(),
            now);
    found.ifPresent(
        index -> view.select(view.picture().indexOf(list.getItems().get(index).file())));
  }

  private final class Cell extends ListCell<Point> {
    private final Label name = new Label();
    private final Label count = new Label();
    private final HBox line = new HBox(name, count);

    Cell() {
      getStyleClass().add("map-row");
      line.getStyleClass().add("map-row-line");
      name.getStyleClass().add("map-row-name");
      name.setMinWidth(0);
      name.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(name, Priority.ALWAYS);
      count.getStyleClass().add("map-row-links");
      count.setMinWidth(USE_PREF_SIZE);
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setGraphic(line);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY
            && event.getClickCount() == 2
            && getItem() != null) {
          open.accept(getItem().file());
        }
      });
    }

    @Override
    protected void updateItem(Point point, boolean empty) {
      super.updateItem(point, empty);
      boolean there = !empty && point != null;
      line.setVisible(there);
      name.setText(there ? point.name() : "");
      count.setText(there ? messages.whole(point.links()) : "");
      setAccessibleText(
          there
              ? point.name()
                  + ", "
                  + point.place()
                  + ", "
                  + messages.count("map.links", point.links())
              : null);
    }
  }
}
