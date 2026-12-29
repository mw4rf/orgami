package orgami.app.shell;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.MessagePane;
import orgami.app.controls.MiniMonth;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.FirstLook;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel;
import orgami.app.model.ViewNames;
import orgami.app.platform.FolderChooser;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Loading;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.SessionState.Starting;
import orgami.app.views.DayView;
import orgami.app.views.ListPage;
import orgami.app.views.LoadingPage;
import orgami.app.views.OutlinePage;
import orgami.app.views.Pages;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.view.Views;
import orgami.store.FileSnapshot;

/**
 * Puts what a {@link Session} has open in a {@link MainWindow}: the sidebar, the page that the user
 * has chosen and the status. It keeps where the user is; a new state of the files changes what the
 * page shows and not which page it is. Used on the JavaFX Application Thread.
 */
public final class Workbench {
  private static final Logger LOG = System.getLogger(Workbench.class.getName());

  /** Where the user is. */
  private sealed interface Place {}

  /** The first view, whichever it is. */
  private record Start() implements Place {}

  private record View(String name) implements Place {}

  private record Day(LocalDate day) implements Place {}

  private record File(Path path) implements Place {}

  /** What was found in the files when the first folder was chosen. */
  private record Found() implements Place {}

  private record Problems() implements Place {}

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final FolderChooser chooser;
  private final Pages pages;
  private final LoadingPage loading;
  private final ListPage list;
  private final OutlinePage outline;
  private final MiniMonth month;
  private final SidebarView sidebar;
  private final Background.Slot sidebarSlot;
  private final Background.Slot monthSlot;
  private final Background.Slot pageSlot;
  private final BooleanProperty ready = new SimpleBooleanProperty();
  private final BooleanProperty outlined = new SimpleBooleanProperty();
  private final ReadOnlyObjectWrapper<List<EntryInfo>> selected =
      new ReadOnlyObjectWrapper<>(this, "selected", List.of());

  private SessionState state;
  private Place place = new Start();

  /** The view or the day that the filters apply to, to come back to it. */
  private Place lastList = new Start();

  private Filter filter = Filter.NONE;
  private Node shown;

  /** The preferences that the window was built with; null as long as none are read. */
  private Preferences built;

  /** What could not be made, for the check of the start. */
  private int failures;

  private boolean sidebarReady;

  /**
   * @param handler receives what the user asks for an entry
   */
  public Workbench(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      FolderChooser chooser,
      RowIntent.Handler handler) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.chooser = chooser;
    this.state = session.stateProperty().get();
    this.pages = new Pages(window.commands(), messages);
    this.loading = new LoadingPage(messages);
    this.list = new ListPage(background, messages, handler);
    this.outline = new OutlinePage(background, messages, pages, handler);
    this.month = new MiniMonth(messages, state.today());
    this.sidebar = new SidebarView(messages, month, window.sidebarGroupsProperty().get());
    this.sidebarSlot = background.slot();
    this.monthSlot = background.slot();
    this.pageSlot = background.slot();

    window.sidebarGroupsProperty().bind(sidebar.toggledProperty());
    window.setOnSettingsNotice(() -> go(new Problems()));
    sidebar.setOnChoose(this::choose);
    month.setOnDay(day -> go(new Day(day)));
    month.monthProperty().addListener((_, _, _) -> markMonth());

    Commands commands = window.commands();
    commands.on(CommandId.CHOOSE_WORKSPACE, this::chooseFolder);
    commands.on(CommandId.SHOW_LIST, () -> go(lastList), ready);
    commands.on(
        CommandId.GO_TODAY,
        () -> {
          month.goTo(state.today());
          go(new Day(state.today()));
        },
        ready);
    commands.on(CommandId.BODY_PREVIEW, outline::toggleBodies, outlined);
    commands.on(CommandId.FOLD_ALL, outline.outline()::foldAll, outlined);
    commands.on(CommandId.UNFOLD_ALL, outline.outline()::unfoldAll, outlined);
    for (AgendaListView view : List.of(list.list(), outline.outline().list())) {
      view.selectionProperty().addListener((_, _, _) -> updateSelected());
      // The same places may hold other entries.
      view.listProperty().addListener((_, _, _) -> updateSelected());
    }
    window
        .stage()
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (focused) {
            session.refresh();
          }
        });

    session.stateProperty().addListener((_, before, after) -> follow(before, after));
    follow(null, state);
  }

  /** The list of the views, with the rows that the user has selected in it. */
  public ListPage list() {
    return list;
  }

  /** The outline of the file that is shown, or was last. */
  public OutlinePage outline() {
    return outline;
  }

  /**
   * The entries that are selected in what the middle pane shows, from the top, whether it is a list
   * or an outline; each once. After a change of the files they are those of the new state as soon
   * as the pane shows it, which takes a moment: compare {@code file()} before relying on it.
   */
  public ReadOnlyObjectProperty<List<EntryInfo>> selectedEntriesProperty() {
    return selected.getReadOnlyProperty();
  }

  private void updateSelected() {
    List<EntryRow> rows =
        shown == list.node()
            ? list.list().selectedRows()
            : shown == outline.node() ? outline.outline().selectedRows() : List.of();
    selected.set(rows.stream().map(EntryRow::entry).distinct().toList());
  }

  public SidebarView sidebar() {
    return sidebar;
  }

  /** Whether the sidebar and the list that was asked for are shown. */
  boolean isComplete() {
    return state.phase() instanceof Ready
        && sidebarReady
        && (shown == list.node()
                && list.list().statusProperty().get() == AgendaListView.Status.READY
            || shown == outline.node()
                && outline.outline().list().statusProperty().get() == AgendaListView.Status.READY);
  }

  /** Whether something of the window could not be made; the log says what. */
  boolean hasFailed() {
    return failures > 0
        || Stream.of(list.list(), outline.outline().list())
            .anyMatch(view -> view.statusProperty().get() == AgendaListView.Status.FAILED);
  }

  // --- The state of the session ----------------------------------------------

  /**
   * @param before null for the first one
   */
  private void follow(SessionState before, SessionState after) {
    state = after;
    ready.set(after.phase() instanceof Ready);
    boolean opening = before == null || !(before.phase() instanceof Ready);
    boolean same =
        before != null
            && !opening
            && before.content() == after.content()
            && before.preferences().equals(after.preferences())
            && before.today().equals(after.today())
            && before.preferenceProblems().equals(after.preferenceProblems())
            && before.problems().equals(after.problems());
    if (built == null && !(after.phase() instanceof Starting)) {
      built = after.preferences();
    }
    if (before != null && !before.preferences().ui().equals(after.preferences().ui())) {
      window.follow(after.preferences().ui());
    }
    showStatus();
    if (after.phase() instanceof Ready) {
      if (same) {
        return;
      }
      month.setToday(after.today(), after.preferences().agenda().weekStart());
      if (opening) {
        place = after.firstLaunch() ? new Found() : remembered();
        lastList = place instanceof View ? place : new Start();
        filter = Filter.NONE;
        if (hasNews()) {
          place = new Problems();
        }
      }
      markMonth();
      countSidebar();
    } else {
      sidebarSlot.cancel();
      window.showSidebar(new MessagePane(messages.text("empty.sidebar.title"), ""));
    }
    showPage();
  }

  /** Returns what was shown last; what is not there any more gives way to the first view. */
  private Place remembered() {
    Optional<WindowState.Shown> last = window.shownProperty().get();
    return switch (last.orElse(null)) {
      case WindowState.ShownView(String name) -> new View(name);
      case WindowState.ShownFile(Path path) -> new File(path);
      case null -> new Start();
    };
  }

  /** Whether something must be explained before anything else is shown. */
  private boolean hasNews() {
    return state.hasInvalidPreferences()
        || !state.problems().isEmpty()
        || !state.content().problems().isEmpty();
  }

  private void showStatus() {
    WindowStatus.Workspace workspace =
        switch (state.phase()) {
          case Starting _, NoWorkspace _ -> new WindowStatus.NoWorkspace();
          case Loading(int read, int total) -> new WindowStatus.Loading(read, total);
          case Ready _ ->
              new WindowStatus.Loaded(
                  state.content().files().size(),
                  state.content().entryCount(),
                  state.content().diagnostics().size());
        };
    WindowStatus.Safety safety =
        state.hasInvalidPreferences() || state.content().hasReadOnlyFiles()
            ? WindowStatus.Safety.ATTENTION
            : state.preferences().safety().dryRun()
                ? WindowStatus.Safety.DRY_RUN
                : WindowStatus.Safety.NORMAL;
    int problems = state.preferenceProblems().size();
    WindowStatus.Settings settings =
        new WindowStatus.Settings(
            state.hasInvalidPreferences() ? problems : 0,
            state.hasInvalidPreferences() ? 0 : problems,
            built != null
                && !(built.ui().language().equals(state.preferences().ui().language())
                    && built.shortcuts().equals(state.preferences().shortcuts())));
    window.showStatus(new WindowStatus(workspace, safety, settings));
  }

  private void countSidebar() {
    SessionState counted = state;
    sidebarSlot.submit(
        () -> SidebarModel.of(counted, messages),
        model -> {
          sidebar.show(model);
          window.showSidebar(sidebar);
          sidebarReady = true;
          forgetLostFilters(model);
        },
        failure -> logFailure("The sidebar", failure));
  }

  /** A category or a tag that no entry has any more could not be taken off the filter. */
  private void forgetLostFilters(SidebarModel model) {
    Set<SidebarItem.Key> keys =
        model.sections().stream()
            .flatMap(section -> section.children().stream())
            .map(SidebarItem::key)
            .collect(Collectors.toSet());
    Filter known =
        new Filter(
            filter.category().filter(name -> keys.contains(new SidebarItem.Category(name))),
            filter.tags().stream()
                .filter(name -> keys.contains(new SidebarItem.Tag(name)))
                .toList());
    if (!known.equals(filter)) {
      filter = known;
      showPage();
    }
  }

  private void markMonth() {
    SessionState marked = state;
    List<LocalDate> range = month.range();
    monthSlot.submit(
        () -> DayView.daysWithEntries(marked, range.getFirst(), range.getLast()),
        month::setMarked,
        failure -> logFailure("The month", failure));
  }

  /** The message of an exception may contain a text of a file. */
  private void logFailure(String what, Throwable failure) {
    failures++;
    LOG.log(Level.ERROR, "{0} could not be made: {1}", what, failure.getClass().getName());
  }

  // --- What the user asks for ------------------------------------------------

  private void chooseFolder() {
    chooser.choose(
        window.stage(),
        messages.text("empty.workspace.title"),
        state.content().roots().stream().findFirst(),
        folder -> session.open(List.of(folder)));
  }

  private void choose(SidebarItem.Key key) {
    switch (key) {
      case SidebarItem.View(String name) -> go(new View(name));
      case SidebarItem.OrgFile(Path path, _) -> go(new File(path));
      case SidebarItem.BadFolder _ -> go(new Problems());
      case SidebarItem.Category(String name) -> narrow(filter.toggleCategory(name));
      case SidebarItem.Tag(String name) -> narrow(filter.toggleTag(name));
      // Groups open and close by themselves.
      case SidebarItem.Section _, SidebarItem.Area _, SidebarItem.Directory _ -> {}
    }
  }

  private void narrow(Filter value) {
    filter = value;
    go(lastList);
  }

  private void go(Place wanted) {
    if (!(state.phase() instanceof Ready)) {
      return;
    }
    place = wanted;
    showPage();
  }

  // --- The content -----------------------------------------------------------

  private void showPage() {
    pageSlot.cancel();
    switch (state.phase()) {
      case Starting _ -> {}
      case NoWorkspace _ ->
          show(
              "",
              null,
              state.hasInvalidPreferences() || !state.problems().isEmpty()
                  ? pages.problems(state, session::retry, null)
                  : pages.welcome());
      case Loading progress -> {
        loading.show(progress);
        show("", null, loading.node());
      }
      case Ready _ -> showReady();
    }
    mark();
  }

  private void showReady() {
    if (state.content().files().isEmpty()) {
      show("", null, hasNews() ? pages.problems(state, session::retry, null) : pages.noFile(state));
      return;
    }
    if (place instanceof Problems && !hasNews() && state.preferenceProblems().isEmpty()) {
      place = afterProblems();
    }
    switch (place) {
      case Start _ -> showView(views().getFirst());
      case View(String name) ->
          showView(
              views().stream()
                  .filter(view -> view.name().equals(name))
                  .findFirst()
                  .orElse(views().getFirst()));
      case Day(LocalDate day) -> {
        lastList = place;
        list.show(DayView.request(day, filter, state));
        show(filtered(new DateWords(messages, state.today()).title(day)), list.node());
      }
      case File(Path path) -> showFile(path);
      case Found _ -> {
        SessionState looked = state;
        pageSlot.submit(
            () -> FirstLook.of(looked),
            look -> show("", null, pages.firstLook(look, looked, () -> go(new Start()))),
            failure -> logFailure("The first look", failure));
      }
      case Problems _ ->
          show("", null, pages.problems(state, session::retry, () -> go(afterProblems())));
    }
  }

  private Place afterProblems() {
    return state.firstLaunch() ? new Found() : lastList;
  }

  private List<ViewPreferences> views() {
    return Views.of(state.preferences());
  }

  private void showView(ViewPreferences view) {
    place = new View(view.name());
    lastList = place;
    window.shownProperty().set(Optional.of(new WindowState.ShownView(view.name())));
    list.show(ListPage.Request.of(view, filter, state));
    show(filtered(ViewNames.of(view, state.preferences(), messages)), list.node());
  }

  private String filtered(String title) {
    return Stream.concat(Stream.of(title), filter.names().stream())
        .collect(Collectors.joining(" · "));
  }

  private void showFile(Path path) {
    FileSnapshot file = state.content().files().get(path);
    if (file == null) {
      go(lastList);
      return;
    }
    window.shownProperty().set(Optional.of(new WindowState.ShownFile(path)));
    outline.show(state, file);
    show(OutlinePage.title(state, path), null, outline.node());
  }

  private void show(String title, Node node) {
    show(title, CommandId.SHOW_LIST, node);
  }

  private void show(String title, CommandId kind, Node node) {
    window.showTitle(title, kind);
    // A node that is put back would lose the focus and be styled again.
    if (node != shown) {
      shown = node;
      window.showContent(title, kind, node);
    }
    outlined.set(node == outline.node() && outline.outline().isVisible());
    updateSelected();
  }

  private void mark() {
    Set<SidebarItem.Key> keys = new HashSet<>();
    LocalDate day = null;
    if (state.phase() instanceof Ready) {
      switch (place) {
        case View(String name) -> keys.add(new SidebarItem.View(name));
        case Day(LocalDate chosen) -> day = chosen;
        case File(Path path) -> {
          for (boolean writable : new boolean[] {true, false}) {
            keys.add(new SidebarItem.OrgFile(path, writable));
          }
        }
        case Problems _ ->
            state
                .content()
                .problems()
                .forEach(problem -> keys.add(new SidebarItem.BadFolder(problem.path())));
        case Start _, Found _ -> {}
      }
      filter.category().map(SidebarItem.Category::new).ifPresent(keys::add);
      filter.tags().stream().map(SidebarItem.Tag::new).forEach(keys::add);
    }
    sidebar.mark(keys);
    month.setCurrent(day);
  }
}
