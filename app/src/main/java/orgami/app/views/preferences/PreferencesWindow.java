package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.platform.AppIcon;
import orgami.app.platform.FolderChooser;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Palettes;
import orgami.app.session.Session;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.theme.Theme;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesDocument;

/**
 * The window where the preferences are edited: a list of panes and the one that is chosen. There is
 * no button to save, as each change is written to the file at once; and the window follows the file
 * when another program changes it. While the file has errors nothing can be changed here: the
 * errors take the place of the panes. Used on the JavaFX Application Thread.
 */
public final class PreferencesWindow {
  private static final double WIDTH = 820;
  private static final double HEIGHT = 640;
  private static final double NAVIGATION_WIDTH = 210;

  private final Stage stage = new Stage();
  private final Session session;
  private final Messages messages;
  private final PreferenceStore store;
  private final Context context;
  private final Scene scene;
  private final ListView<Panes> navigation = new ListView<>();
  private final Label notice = new Label();
  private final VBox page = new VBox();
  private final ScrollPane scroll = new ScrollPane(page);
  private InterfacePreferences appearance;
  private Palettes palettes;
  private List<Section> sections = List.of();

  private boolean opening;

  /** Whether the panes can be used; empty before anything is shown. */
  private Optional<Boolean> usable = Optional.empty();

  /**
   * Builds the window without showing it.
   *
   * @param commands those of the main window, from which the key that closes a window is taken
   * @param systemCalendar what is to say of the calendar of the system; empty for nothing
   * @param notifications what is to say of the notifications of the system; empty for nothing
   * @param place where the item in the menu bar is on this system, asked when it is shown
   * @param system the running one
   */
  public PreferencesWindow(
      Session session,
      Messages messages,
      Commands commands,
      FolderChooser chooser,
      ObservableValue<String> systemCalendar,
      ObservableValue<String> notifications,
      Supplier<Place> place,
      OperatingSystem system) {
    this.session = session;
    this.messages = messages;
    this.palettes = session.stateProperty().get().palettes();
    this.store = new PreferenceStore(session, this::refresh);
    this.context =
        new Context(
            store,
            messages,
            chooser,
            this::say,
            this::showPane,
            systemCalendar,
            notifications,
            place,
            system,
            () -> palettes.names(),
            commands.get(CommandId.RENAME_KEYWORD),
            () -> close(commands.get(CommandId.RENAME_KEYWORD)::run));
    this.appearance = session.appearance(session.stateProperty().get().preferences());

    navigation.getStyleClass().add("preference-navigation");
    navigation.setAccessibleText(messages.text("preferences.panes"));
    navigation.getItems().setAll(Panes.values());
    navigation.setCellFactory(_ -> new PaneCell());
    navigation.setPrefWidth(NAVIGATION_WIDTH);
    navigation.getSelectionModel().select(0);
    navigation
        .getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, _) -> {
          say("");
          showPane();
        });
    notice.getStyleClass().add("preference-notice");
    notice.setWrapText(true);
    notice.managedProperty().bind(notice.visibleProperty());
    notice.visibleProperty().bind(notice.textProperty().isNotEmpty());
    notice.setMaxWidth(Double.MAX_VALUE);
    page.getStyleClass().add("preference-page");
    scroll.setFitToWidth(true);
    scroll.getStyleClass().add("page-scroll");

    BorderPane root = new BorderPane(scroll);
    root.getStyleClass().add("preferences-window");
    root.setLeft(navigation);
    root.setTop(notice);
    scene = new Scene(root, WIDTH, HEIGHT);
    commands
        .get(CommandId.CLOSE_WINDOW)
        .shortcut()
        .ifPresent(keys -> scene.getAccelerators().put(keys, this::close));
    Theme.apply(scene, appearance);
    stage.setTitle(messages.text("preferences.title"));
    AppIcon.install(stage, OperatingSystem.current());
    stage.setScene(scene);
    stage.setMinWidth(620);
    stage.setMinHeight(400);
    stage.setOnCloseRequest(request -> {
      request.consume();
      close();
    });

    session
        .documentProperty()
        .addListener((_, before, after) -> after.ifPresent(document -> follow(before, document)));
    session.stateProperty().addListener((_, _, state) -> follow(state));
  }

  public Stage stage() {
    return stage;
  }

  /** Shows the window, or brings it to the front. */
  public void show() {
    if (!stage.isShowing()) {
      opening = true;
      say("");
      showPane();
      opening = false;
      stage.show();
      navigation.requestFocus();
    }
    stage.setIconified(false);
    stage.toFront();
    stage.requestFocus();
  }

  /**
   * Leaves the field that is written in, then hides the window once the file has answered: a text
   * that is typed is written if the file is valid with it, and else dropped, as are the values that
   * were refused before. The window stays until then, for the application ends with the last one.
   */
  public void close() {
    close(() -> {});
  }

  /**
   * @param then runs when the window is hidden and nothing is left to write
   */
  public void close(Runnable then) {
    leaveField();
    store.whenIdle(() -> {
      stage.hide();
      then.run();
    });
  }

  /** A field that loses the focus gives its text. */
  private void leaveField() {
    navigation.requestFocus();
  }

  // --- The file --------------------------------------------------------------

  private void follow(Optional<PreferencesDocument> before, PreferencesDocument document) {
    if (store.busyProperty().get()) {
      return; // The one who asked for the change is told, and shows what comes of it.
    }
    boolean other = !document.equals(store.document());
    store.follow(document);
    if (other || usable.isEmpty() || usable.get() != isUsable()) {
      if (before.isPresent()) {
        say(messages.text("preferences.changed-elsewhere"));
      }
      showPane();
    }
  }

  private void follow(SessionState state) {
    InterfacePreferences asked = session.appearance(state.preferences());
    if (!asked.equals(appearance) || !state.palettes().own().equals(palettes.own())) {
      appearance = asked;
      Theme.apply(scene, appearance);
    }
    Palettes before = palettes;
    palettes = state.palettes();
    if (usable.isEmpty() || usable.get() != isUsable()) {
      showPane();
    } else if (!palettes.equals(before)) {
      store.whenIdle(() -> showPalettes(before));
    }
  }

  /** The same file says something else of a palette once the file of the palette is another one. */
  private void showPalettes(Palettes before) {
    session.documentProperty().get().ifPresent(store::follow);
    if (!palettes.names().equals(before.names())
        && navigation.getSelectionModel().getSelectedItem() == Panes.INTERFACE) {
      showPane();
    } else {
      refresh();
    }
  }

  private boolean isUsable() {
    return session.documentProperty().get().isPresent()
        && !store.document().result().hasErrors()
        && unreadable().isEmpty();
  }

  private Optional<SessionProblem> unreadable() {
    return session.stateProperty().get().problems().stream()
        .filter(problem -> problem.kind() == SessionProblem.Kind.PREFERENCES_UNREADABLE)
        .findFirst();
  }

  private void say(String text) {
    notice.setText(text);
  }

  // --- The pane --------------------------------------------------------------

  private void showPane() {
    if (!stage.isShowing() && !opening) {
      return; // It is made when the window is shown.
    }
    sections.forEach(Section::close);
    sections = List.of();
    boolean now = isUsable();
    usable = Optional.of(now);
    navigation.setDisable(!now);
    if (now) {
      Panes pane = navigation.getSelectionModel().getSelectedItem();
      sections = pane.sections(context);
      page.getChildren().setAll(title(messages.text(pane.messageKey())));
      sections.stream().map(Section::node).forEach(page.getChildren()::add);
    } else {
      showProblems();
    }
    scroll.setVvalue(0);
  }

  /** What one section changes may be in others: a new keyword has settings, a name is in a list. */
  private void refresh() {
    sections.forEach(Section::refresh);
  }

  private static Label title(String text) {
    Label title = new Label(text);
    title.getStyleClass().add("preference-title");
    title.setWrapText(true);
    return title;
  }

  /** Says why nothing can be changed. */
  private void showProblems() {
    page.getChildren().clear();
    Optional<SessionProblem> unreadable = unreadable();
    if (unreadable.isPresent()) {
      page.getChildren()
          .setAll(
              title(messages.text("session.problem.preferences-unreadable.title")),
              text(
                  messages.text(
                      "session.problem.preferences-unreadable.text", unreadable.get().detail())));
      return;
    }
    List<PreferenceProblem> errors = store.document().result().errors();
    if (session.documentProperty().get().isEmpty() || errors.isEmpty()) {
      return; // Not read yet.
    }
    page.getChildren()
        .setAll(
            title(messages.text("problems.preferences.title")),
            text(messages.text("preferences.errors")));
    for (PreferenceProblem error : errors) {
      page.getChildren()
          .add(
              text(
                  messages.text(
                      "problems.preferences.error",
                      error.line(),
                      error.column(),
                      Phrases.withPath(error, messages))));
    }
  }

  private static Label text(String text) {
    Label label = new Label(text);
    label.getStyleClass().add("preference-text");
    label.setWrapText(true);
    return label;
  }

  private final class PaneCell extends ListCell<Panes> {
    private static final PseudoClass FILLED = PseudoClass.getPseudoClass("filled");

    @Override
    protected void updateItem(Panes pane, boolean empty) {
      super.updateItem(pane, empty);
      setText(empty || pane == null ? null : messages.text(pane.messageKey()));
      pseudoClassStateChanged(FILLED, !empty);
    }
  }

  // --- For the tests ---------------------------------------------------------

  void select(Panes pane) {
    navigation.getSelectionModel().select(pane);
  }

  /** Whether every change asked for has come to its end. */
  boolean isIdle() {
    return !store.busyProperty().get();
  }

  String notice() {
    return notice.getText();
  }

  Node page() {
    return page;
  }

  Stream<Section> sections() {
    return sections.stream().flatMap(Section::all);
  }

  private Stream<Form> forms() {
    return sections().filter(Form.class::isInstance).map(Form.class::cast);
  }

  Optional<FieldEditor> editor(PreferencePath path) {
    return forms().flatMap(form -> form.editor(path).stream()).findFirst();
  }

  /** The form that has a field for a path. */
  Form form(PreferencePath path) {
    return forms().filter(form -> form.editor(path).isPresent()).findFirst().orElseThrow();
  }

  ItemList list(PreferencePath path) {
    return sections()
        .filter(ItemList.class::isInstance)
        .map(ItemList.class::cast)
        .filter(list -> list.path().equals(path))
        .findFirst()
        .orElseThrow();
  }

  <S extends Section> S section(Class<S> type) {
    return sections().filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
  }
}
