package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.CalendarCheckPane;
import orgami.app.controls.NavigationColumn;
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
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;

/**
 * The window where the preferences are edited (plan/UI.md §14): the search field and the tree of
 * the pages of the {@link Catalog}, and the page that is chosen or what a search has found. There
 * is no button to save, as each change is written to the file at once; and the window follows the
 * file when another program changes it. While the file has errors nothing can be changed here: the
 * errors take the place of the pages. Used on the JavaFX Application Thread.
 */
public final class PreferencesWindow {
  static final double WIDTH = 980;
  static final double HEIGHT = 680;
  static final double LEAST_WIDTH = 720;
  static final double LEAST_HEIGHT = 460;
  private static final double NAVIGATION_WIDTH = 230;

  /** The part of the page above a setting that a search leads to. */
  private static final double ABOVE = 0.2;

  private static final PseudoClass SCROLLED = PseudoClass.getPseudoClass("scrolled");

  /** Where every other platform has the search of a window, whatever the shortcuts say. */
  private static final KeyCombination FIND =
      new KeyCodeCombination(KeyCode.F, KeyCombination.SHORTCUT_DOWN);

  /** A section of the page: what is seen of it, and what stands in it. */
  private record Card(Node node, List<Section> parts) {}

  private final Stage stage = new Stage();
  private final Session session;
  private final Messages messages;
  private final PreferenceStore store;
  private final Context context;
  private final Scene scene;
  private final Navigation navigation;
  private final PageHead head = new PageHead();
  private final SearchResults results;
  private final Label notice = new Label();
  private final VBox page = new VBox();
  private final ScrollPane scroll = new ScrollPane(page);
  private InterfacePreferences appearance;
  private Palettes palettes;
  private List<Card> cards = List.of();

  /** Said on a page where nothing is left once only what the file sets is shown. */
  private final Label nothing = new Label();

  /** Every setting, in the words of the system that runs, and what finds them. */
  private List<Setting> settings = List.of();

  private SettingSearch search;

  /** The page that is made; null before the window is shown and while the file has errors. */
  private Page shown;

  /** What had the keyboard before the search. */
  private Node before;

  /** The setting that a search has led to, as long as the keyboard is in it. */
  private Optional<SettingRow> found = Optional.empty();

  private boolean opening;

  /** Whether the pages can be used; empty before anything is shown. */
  private Optional<Boolean> usable = Optional.empty();

  /**
   * Builds the window without showing it.
   *
   * @param commands those of the main window, from which the key that closes a window is taken
   * @param calendars the other calendars while the application runs
   * @param notifications what is to say of the notifications of the system; empty for nothing
   * @param place where the item in the menu bar is on this system, asked when it is shown
   * @param system the running one
   */
  public PreferencesWindow(
      Session session,
      Messages messages,
      Commands commands,
      FolderChooser chooser,
      CalendarSources calendars,
      ObservableValue<String> notifications,
      Supplier<Place> place,
      OperatingSystem system) {
    this(
        session,
        messages,
        commands,
        chooser,
        calendars,
        notifications,
        place,
        system,
        CalendarCheckPane.Source.none());
  }

  /**
   * The same, with a check of the other calendars.
   *
   * @param calendarCheck the check, and what starts it
   */
  public PreferencesWindow(
      Session session,
      Messages messages,
      Commands commands,
      FolderChooser chooser,
      CalendarSources calendars,
      ObservableValue<String> notifications,
      Supplier<Place> place,
      OperatingSystem system,
      CalendarCheckPane.Source calendarCheck) {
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
            this::showPage,
            calendars,
            notifications,
            place,
            system,
            () -> palettes.names(),
            commands.get(CommandId.RENAME_KEYWORD),
            this::setting,
            new ConnectionSection.Source(
                session.connectionProperty(),
                session.stateProperty().map(state -> state.preferences().git()),
                session::checkConnection,
                () -> close(commands.get(CommandId.CREATE_REPOSITORY)::run)),
            calendarCheck,
            () -> close(commands.get(CommandId.RENAME_KEYWORD)::run));
    this.appearance = session.appearance(session.stateProperty().get().preferences());

    navigation = new Navigation(messages, new Asked());
    results = new SearchResults(messages, this::open, navigation::resumeSearch, this::leaveSearch);
    notice.getStyleClass().add("preference-notice");
    notice.setWrapText(true);
    notice.managedProperty().bind(notice.visibleProperty());
    notice.visibleProperty().bind(notice.textProperty().isNotEmpty());
    notice.setMaxWidth(Double.MAX_VALUE);
    page.getStyleClass().add("preference-page");
    scroll.setFitToWidth(true);
    scroll.getStyleClass().add("page-scroll");

    InvalidationListener moved =
        _ ->
            head.node()
                .pseudoClassStateChanged(
                    SCROLLED,
                    scroll.getVvalue() > 0
                        && page.getHeight() > scroll.getViewportBounds().getHeight());
    scroll.vvalueProperty().addListener(moved);
    scroll.viewportBoundsProperty().addListener(moved);
    page.heightProperty().addListener(moved);
    nothing.getStyleClass().add("preference-text");
    nothing.setWrapText(true);
    results.node().setVisible(false);
    StackPane content = new StackPane(scroll, results.node());
    VBox.setVgrow(content, Priority.ALWAYS);
    VBox main = new VBox(notice, head.node(), content);
    main.getStyleClass().add("preference-main");

    NavigationColumn root =
        new NavigationColumn(
            navigation.node(), main, NAVIGATION_WIDTH, messages.text("preferences.width"));
    root.getStyleClass().add("preferences-window");
    scene = new Scene(root, WIDTH, HEIGHT);
    scene.focusOwnerProperty().addListener((_, was, now) -> focusMoved(was, now));
    scene.getAccelerators().put(FIND, navigation::search);
    commands
        .get(CommandId.SEARCH)
        .shortcut()
        .ifPresent(keys -> scene.getAccelerators().put(keys, navigation::search));
    commands
        .get(CommandId.CLOSE_WINDOW)
        .shortcut()
        .ifPresent(keys -> scene.getAccelerators().put(keys, this::close));
    Theme.apply(scene, appearance);
    stage.setTitle(messages.text("preferences.title"));
    AppIcon.install(stage, OperatingSystem.current());
    stage.setScene(scene);
    stage.setMinWidth(LEAST_WIDTH);
    stage.setMinHeight(LEAST_HEIGHT);
    stage.setOnCloseRequest(request -> {
      request.consume();
      close();
    });

    // What is outside the window must not keep a page that nobody sees.
    stage.addEventHandler(
        WindowEvent.WINDOW_HIDDEN,
        _ -> {
          sections().forEach(Section::close);
          cards = List.of();
        });

    session
        .documentProperty()
        .addListener((_, before, after) -> after.ifPresent(document -> follow(before, document)));
    session.stateProperty().addListener((_, _, state) -> follow(state));
    session
        .connectionProperty()
        .addListener((_, _, state) -> {
          if (!state.running()) {
            showChecked();
          }
        });
    calendarCheck.check().addListener((_, _, _) -> showCalendarsChecked());
  }

  public Stage stage() {
    return stage;
  }

  /** Shows the window, or brings it to the front. */
  public void show() {
    if (!stage.isShowing()) {
      opening = true;
      say("");
      // What the system has decides on some sentences, and is asked each time.
      settings = Catalog.settings(context.host());
      search = new SettingSearch(settings, messages);
      navigation.clearSearch();
      navigation.setChangedOnly(false);
      showPage();
      opening = false;
      stage.show();
      navigation.focus();
    }
    stage.setIconified(false);
    stage.toFront();
    stage.requestFocus();
  }

  /** Goes to the check of the connection and starts it, unless the file has errors. */
  public void checkConnection() {
    navigation.clearSearch();
    navigation.setChangedOnly(false);
    if (!isUsable()) {
      return;
    }
    navigation.show(SyncPages.GIT);
    layOut();
    ConnectionSection connection = section(ConnectionSection.class);
    goTo(new Section.Spot(connection.node(), connection.button()));
    session.checkConnection();
  }

  /** Goes to the check of the other calendars and starts it, unless the file has errors. */
  public void checkCalendars() {
    navigation.clearSearch();
    navigation.setChangedOnly(false);
    if (!isUsable()) {
      return;
    }
    navigation.show(CalendarPages.OTHERS);
    layOut();
    CalendarCheckSection check = section(CalendarCheckSection.class);
    check.start();
    // Its first lines are there, and have their room before the page is scrolled to them.
    layOut();
    goTo(new Section.Spot(check.node(), check.button()));
  }

  /** Keeps the lines of the check of the calendars in sight while they come, as below. */
  private void showCalendarsChecked() {
    sections()
        .filter(CalendarCheckSection.class::isInstance)
        .map(CalendarCheckSection.class::cast)
        .filter(check -> check.button().isFocused())
        .findFirst()
        .ifPresent(check -> {
          layOut();
          goTo(new Section.Spot(check.node(), check.button()));
        });
  }

  /** Brings the lines of a check into sight, unless the user has gone on to something else. */
  private void showChecked() {
    sections()
        .filter(ConnectionSection.class::isInstance)
        .map(ConnectionSection.class::cast)
        .filter(connection -> connection.button().isFocused())
        .findFirst()
        .ifPresent(connection -> {
          connection.refresh();
          layOut();
          goTo(new Section.Spot(connection.node(), connection.button()));
        });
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
    navigation.focus();
  }

  // --- The file --------------------------------------------------------------

  private void follow(Optional<PreferencesDocument> before, PreferencesDocument document) {
    if (store.busyProperty().get()) {
      return; // The one who asked for the change is told, and shows what comes of it.
    }
    boolean other = !document.equals(store.document());
    boolean boxes = other && changesBoxesOnly(store.document(), document);
    store.follow(document);
    if (boxes && !cards.isEmpty()) {
      refresh();
      return;
    }
    if (other || usable.isEmpty() || usable.get() != isUsable()) {
      if (before.isPresent()) {
        say(messages.text("preferences.changed-elsewhere"));
      }
      showPage();
    }
  }

  /** Whether only the calendars that are shown differ, as after a click on a box of this page. */
  private static boolean changesBoxesOnly(PreferencesDocument before, PreferencesDocument after) {
    List<PreferencesChange> changes =
        Stream.of("system_calendars", "hidden_calendars")
            .map(key -> PreferencePath.of("calendar", key))
            .filter(path -> !before.value(path).equals(after.value(path)))
            .<PreferencesChange>map(path ->
                after
                    .value(path)
                    .<PreferencesChange>map(value -> new PreferencesChange.Set(path, value))
                    .orElseGet(() -> new PreferencesChange.Remove(path)))
            .toList();
    return !changes.isEmpty()
        && before.apply(changes) instanceof PreferencesEdit.Done(String text, _)
        && text.equals(after.text());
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
      showPage();
    } else if (!palettes.equals(before)) {
      store.whenIdle(() -> showPalettes(before));
    }
  }

  /** The same file says something else of a palette once the file of the palette is another one. */
  private void showPalettes(Palettes before) {
    session.documentProperty().get().ifPresent(store::follow);
    if (!palettes.names().equals(before.names())
        && editor(PreferencePath.of("ui", "palette")).isPresent()) {
      showPage();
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

  // --- The page --------------------------------------------------------------

  /** Makes the page that is chosen, from the file as it is. */
  private void showPage() {
    if (!stage.isShowing() && !opening) {
      return; // It is made when the window is shown.
    }
    sections().forEach(Section::close);
    cards = List.of();
    boolean now = isUsable();
    usable = Optional.of(now);
    navigation.node().setDisable(!now);
    if (!now) {
      shown = null;
      navigation.clearSearch();
      head.hide();
      showProblems();
      scroll.setVvalue(0);
      return;
    }
    Page chosen = navigation.current();
    double at = chosen.equals(shown) ? scroll.getVvalue() : 0;
    shown = chosen;
    cards = chosen.blocks().stream().map(block -> card(chosen, block)).toList();
    page.getChildren().setAll(cards.stream().map(Card::node).toList());
    page.getChildren().add(nothing);
    showHead();
    filter();
    if (at > 0) {
      // The same page, made again: the user stays where he was.
      layOut();
    }
    scroll.setVvalue(at);
  }

  private void showHead() {
    if (shown != null && !isSearching()) {
      head.show(
          Stream.of(shown.category().titleKey(), shown.titleKey())
              .map(messages::text)
              .distinct()
              .toList());
    }
  }

  /** Shows a setting by its key, with the keyboard in it. The window must be open. */
  public void show(PreferencePath key) {
    if (isSearching()) {
      navigation.clearSearch();
      showPage();
    }
    settings.stream().filter(setting -> setting.isAt(key)).findFirst().ifPresent(this::open);
  }

  /** What one section changes may be in others: a new keyword has settings, a name is in a list. */
  private void refresh() {
    cards.stream().flatMap(card -> card.parts().stream()).forEach(Section::refresh);
    filter();
    if (isSearching() && navigation.isChangedOnly()) {
      search(navigation.field().getText());
    }
  }

  /** Leaves in the tree, on the page and among the results what is to be seen. */
  private void filter() {
    boolean changedOnly = navigation.isChangedOnly();
    boolean any = false;
    for (Card card : cards) {
      boolean left = Section.filter(card.parts(), changedOnly);
      Section.show(card.node(), left);
      any |= left;
    }
    if (changedOnly) {
      Set<Page> changed =
          settings.stream().filter(this::isChanged).map(Setting::page).collect(Collectors.toSet());
      navigation.leave(Optional.of(changed));
      nothing.setText(
          messages.text(
              changed.isEmpty()
                  ? "preferences.changed-only.none"
                  : "preferences.changed-only.page"));
    } else {
      navigation.leave(Optional.empty());
    }
    Section.show(nothing, !any && !cards.isEmpty());
  }

  private boolean isChanged(Setting setting) {
    return setting.isSet(store.document());
  }

  private Optional<Setting> setting(PreferencePath path) {
    return settings.stream().filter(setting -> setting.isAt(path)).findFirst();
  }

  private Card card(Page of, Block block) {
    List<Section> parts =
        block.parts().stream()
            .map(part -> part.section(context, Part.TOP, part != block.parts().getFirst()))
            .toList();
    return new Card(block(of, block, parts), parts);
  }

  private Node block(Page of, Block block, List<Section> parts) {
    VBox box = new VBox();
    box.getStyleClass().add("preference-block");
    String text = messages.text(block.titleKey(of));
    // The only section of a page may have its title, which is above it already.
    if (of.blocks().size() > 1 || !text.equals(messages.text(of.titleKey()))) {
      Label title = new Label(text);
      title.getStyleClass().add("preference-heading");
      title.setWrapText(true);
      box.getChildren().add(title);
    }
    messages
        .find(block.introKey(of))
        .ifPresent(sentence -> {
          Label intro = new Label(sentence);
          intro.getStyleClass().add("preference-hint");
          intro.setWrapText(true);
          box.getChildren().add(intro);
        });
    parts.stream().map(Section::node).forEach(box.getChildren()::add);
    return box;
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

  // --- The search ------------------------------------------------------------

  /** What the user asks for in the column at the left. */
  private final class Asked implements Navigation.Listener {
    @Override
    public void pageChosen(Page page) {
      navigation.clearSearch();
      if (!page.equals(shown)) {
        say("");
        showPage();
      }
    }

    @Override
    public void searchChanged(String typed) {
      search(typed);
    }

    @Override
    public void openFirst() {
      results.openChosen();
    }

    @Override
    public void goToResults() {
      if (!results.node().getItems().isEmpty()) {
        results.node().requestFocus();
      }
    }

    @Override
    public void leaveSearch() {
      PreferencesWindow.this.leaveSearch();
    }

    @Override
    public void changedOnlyChanged(boolean changedOnly) {
      if (cards.isEmpty()) {
        return;
      }
      filter();
      if (changedOnly && nothing.isVisible()) {
        settings.stream()
            .filter(PreferencesWindow.this::isChanged)
            .findFirst()
            .ifPresent(first -> navigation.show(first.page()));
      }
      search(navigation.field().getText());
    }
  }

  private boolean isSearching() {
    return results.node().isVisible();
  }

  /** Shows what is found in the place of the page, which stays as it is behind it. */
  private void search(String typed) {
    boolean searching = !typed.isBlank() && shown != null;
    results.node().setVisible(searching);
    scroll.setVisible(!searching);
    if (!searching) {
      results.show(List.of());
      showHead();
      return;
    }
    List<SettingSearch.Hit> hits =
        search.find(typed, setting -> !navigation.isChangedOnly() || isChanged(setting));
    results.show(hits);
    head.show(
        List.of(
            hits.isEmpty()
                ? messages.text("preferences.search.results")
                : messages.count("preferences.search.count", hits.size())));
  }

  /** Returns to the page, where it was, and to what had the keyboard. */
  private void leaveSearch() {
    navigation.clearSearch();
    if (before != null && before.getScene() == scene && isReachable(before)) {
      before.requestFocus();
    } else {
      navigation.focus();
    }
  }

  private static boolean isReachable(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible() || one.isDisabled()) {
        return false;
      }
    }
    return true;
  }

  /** Goes from a result to the setting on its page. */
  private void open(Setting setting) {
    navigation.show(setting.page());
    layOut();
    sections().flatMap(section -> section.spot(setting).stream()).findFirst().ifPresent(this::goTo);
  }

  private void goTo(Section.Spot spot) {
    Bounds place = page.sceneToLocal(spot.node().localToScene(spot.node().getLayoutBounds()));
    double height = scroll.getViewportBounds().getHeight();
    double rest = page.getHeight() - height;
    scroll.setVvalue(
        rest <= 0 ? 0 : Math.clamp((place.getMinY() - height * ABOVE) / rest, 0.0, 1.0));
    if (spot.control().isDisabled()) {
      navigation.focus();
    } else {
      spot.control().requestFocus();
    }
    if (spot.node() instanceof SettingRow row) {
      row.setFound(true);
      found = Optional.of(row);
    }
  }

  /** The height of a text that wraps depends on a width that a first layout gives. */
  private void layOut() {
    for (int i = 0; i < 2; i++) {
      scene.getRoot().applyCss();
      scene.getRoot().layout();
    }
  }

  private void focusMoved(Node was, Node now) {
    if (now == navigation.field() && !isIn(results.node(), was)) {
      before = was == null || navigation.isIn(was) ? null : was;
    }
    found
        .filter(row -> !isIn(row, now))
        .ifPresent(row -> {
          row.setFound(false);
          found = Optional.empty();
        });
  }

  private static boolean isIn(Node parent, Node node) {
    return Stream.iterate(node, one -> one != null, Node::getParent).anyMatch(one -> one == parent);
  }

  // --- For the tests ---------------------------------------------------------

  void select(Page chosen) {
    navigation.show(chosen);
  }

  Navigation navigation() {
    return navigation;
  }

  SearchResults results() {
    return results;
  }

  ScrollPane scroll() {
    return scroll;
  }

  /** What stands above the page. */
  String head() {
    return head.text();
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
    return cards.stream().flatMap(card -> card.parts().stream()).flatMap(Section::all);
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
