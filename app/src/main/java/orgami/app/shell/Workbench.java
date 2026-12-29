package orgami.app.shell;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.MessagePane;
import orgami.app.controls.MiniMonth;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.FirstLook;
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
import orgami.app.views.InspectorPane;
import orgami.app.views.ListPage;
import orgami.app.views.LoadingPage;
import orgami.app.views.Pages;
import orgami.app.work.Background;
import orgami.app.write.SelectedEntry;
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
  private final MiniMonth month;
  private final SidebarView sidebar;
  private final Background.Slot sidebarSlot;
  private final Background.Slot monthSlot;
  private final Background.Slot pageSlot;
  private final BooleanProperty ready = new SimpleBooleanProperty();
  private final EntryActions actions;
  private final ObjectProperty<List<SelectedEntry>> selection =
      new SimpleObjectProperty<>(this, "selection", List.of());

  private SessionState state;
  private Place place = new Start();

  /** The view or the day that the filters apply to, to come back to it. */
  private Place lastList = new Start();

  private Filter filter = Filter.NONE;
  private Node shown;

  /** Puts the session in the window, and makes the changes that the user asks for. */
  public Workbench(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      FolderChooser chooser) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.chooser = chooser;
    this.state = session.stateProperty().get();
    this.pages = new Pages(window.commands(), messages);
    this.loading = new LoadingPage(messages);
    this.actions = new EntryActions(window, session.writer(), background, messages);
    this.list = new ListPage(background, messages, intent -> actions.handle(intent, list()));
    this.month = new MiniMonth(messages, state.today());
    this.sidebar = new SidebarView(messages, month, window.sidebarGroupsProperty().get());
    this.sidebarSlot = background.slot();
    this.monthSlot = background.slot();
    this.pageSlot = background.slot();

    window.sidebarGroupsProperty().bind(sidebar.toggledProperty());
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
    window
        .stage()
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (focused) {
            session.refresh();
          }
        });

    list.list().selectionProperty().addListener((_, _, _) -> followList());
    selection.addListener((_, _, entries) -> actions.inspect(entries, state));
    commands.on(
        CommandId.MARK_DONE,
        list.list()::toggleSelectedDone,
        actions
            .available()
            .and(
                Bindings.createBooleanBinding(
                    () -> selection.get().stream().anyMatch(SelectedEntry::isTask), selection)));

    session.stateProperty().addListener((_, before, after) -> follow(before, after));
    follow(null, state);
  }

  /** The list of the views, with the rows that the user has selected in it. */
  public ListPage list() {
    return list;
  }

  public SidebarView sidebar() {
    return sidebar;
  }

  public InspectorPane inspector() {
    return actions.inspector();
  }

  /**
   * The entries that the inspector shows. A page sets it while it is in sight, as the list does; it
   * is empty otherwise.
   */
  public ObjectProperty<List<SelectedEntry>> selectionProperty() {
    return selection;
  }

  /** The selection of the list is that of the window as long as the list is in sight. */
  private void followList() {
    if (shown == list.node()) {
      selection.set(
          list.list().selectedRows().stream().map(row -> new SelectedEntry(row.entry())).toList());
    }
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
            && before.problems().equals(after.problems());
    showStatus();
    if (after.phase() instanceof Ready) {
      if (same) {
        return;
      }
      month.setToday(after.today(), after.preferences().agenda().weekStart());
      if (opening) {
        place = after.firstLaunch() ? new Found() : new Start();
        lastList = new Start();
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
    if (before == null || !before.problems().equals(after.problems())) {
      actions.tellProblems(after, opening, () -> go(new Problems()));
    }
    showPage();
    actions.inspect(selection.get(), after);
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
    window.showStatus(new WindowStatus(workspace, safety));
  }

  private void countSidebar() {
    SessionState counted = state;
    sidebarSlot.submit(
        () -> SidebarModel.of(counted, messages),
        model -> {
          sidebar.show(model);
          window.showSidebar(sidebar);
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
  private static void logFailure(String what, Throwable failure) {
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
    if (place instanceof Problems && !hasNews()) {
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
    SessionState read = state;
    pageSlot.submit(
        () -> Pages.FileSummary.of(read, file),
        summary -> show(summary.title(), null, pages.file(summary)),
        failure -> logFailure("The page of a file", failure));
  }

  private void show(String title, Node node) {
    show(title, CommandId.SHOW_LIST, node);
  }

  private void show(String title, CommandId kind, Node node) {
    window.showTitle(title, kind);
    // A node that is put back would lose the focus and be styled again.
    if (node != shown) {
      shown = node;
      selection.set(List.of());
      window.showContent(title, kind, node);
      followList();
    }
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
