package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.calendar.DayMarker;
import orgami.app.calendar.HoursView;
import orgami.app.calendar.Period;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.CalendarCheckPane;
import orgami.app.controls.FilterLine;
import orgami.app.controls.MessagePane;
import orgami.app.controls.MiniMonth;
import orgami.app.controls.MonthPopover;
import orgami.app.controls.QueryBox;
import orgami.app.controls.SideColumn;
import orgami.app.controls.SidebarView;
import orgami.app.editor.org.LinkText;
import orgami.app.editor.text.TextPoint;
import orgami.app.history.Against;
import orgami.app.history.ChangeMarks;
import orgami.app.history.PastFolder;
import orgami.app.history.PastResults;
import orgami.app.history.PastTarget;
import orgami.app.history.Received;
import orgami.app.history.Sight;
import orgami.app.history.SinceSource;
import orgami.app.history.TimelineSource;
import orgami.app.history.VersionSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.journal.AgendaPage;
import orgami.app.journal.DayBand;
import orgami.app.journal.DayHours;
import orgami.app.journal.DayStream;
import orgami.app.journal.FoundPage;
import orgami.app.journal.FoundRow;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalNote;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PageContent;
import orgami.app.journal.PagePane;
import orgami.app.journal.PageRequest;
import orgami.app.journal.PageRow;
import orgami.app.journal.PageSubject;
import orgami.app.journal.PageView;
import orgami.app.journal.PaneHost;
import orgami.app.journal.PeriodWords;
import orgami.app.journal.SearchKind;
import orgami.app.journal.UnderNote;
import orgami.app.journal.WikiPage;
import orgami.app.links.LinkedFrom;
import orgami.app.links.PlaceNames;
import orgami.app.model.Banner;
import orgami.app.model.CalendarCheckWords;
import orgami.app.model.CalendarLines;
import orgami.app.model.CapturePlace;
import orgami.app.model.DateWords;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.Findings;
import orgami.app.model.FirstLook;
import orgami.app.model.KeptPlaces;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RecentEntries;
import orgami.app.model.RowIntent;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel;
import orgami.app.model.SubscriptionWords;
import orgami.app.model.TagFilter;
import orgami.app.model.ViewNames;
import orgami.app.model.WorkspaceNames;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.FileCalendar;
import orgami.app.platform.FileOpener;
import orgami.app.platform.FileRevealer;
import orgami.app.platform.FileSaver;
import orgami.app.platform.FolderChooser;
import orgami.app.platform.LinkOpener;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemNotifications;
import orgami.app.platform.SystemPresence;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminders;
import orgami.app.platform.SystemVersions;
import orgami.app.session.FolderOutcome;
import orgami.app.session.HistoryAccess;
import orgami.app.session.Keeper;
import orgami.app.session.Session;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Loading;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.SessionState.Starting;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.CalendarPage;
import orgami.app.views.DayNotePage;
import orgami.app.views.DayNotePane;
import orgami.app.views.DayView;
import orgami.app.views.DiagnosticsPage;
import orgami.app.views.EntriesColumn;
import orgami.app.views.InspectorPane;
import orgami.app.views.LinkMapPage;
import orgami.app.views.ListPage;
import orgami.app.views.LoadingPage;
import orgami.app.views.OutlinePage;
import orgami.app.views.Pages;
import orgami.app.views.PeriodNotes;
import orgami.app.views.SearchPage;
import orgami.app.views.SystemRemindersPage;
import orgami.app.views.WriterChanges;
import orgami.app.views.preferences.CalendarSources;
import orgami.app.views.preferences.PreferencesWindow;
import orgami.app.work.Background;
import orgami.app.write.CaptureForm;
import orgami.app.write.Concern;
import orgami.app.write.DateEditor;
import orgami.app.write.DatePicker;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.git.GitException;
import orgami.engine.history.Timeline;
import orgami.engine.history.VersionId;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.links.Backlinks;
import orgami.engine.links.FileMove;
import orgami.engine.links.Resolution;
import orgami.engine.notes.JournalNotes;
import orgami.engine.notes.Notes;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.ReplaceBody;
import orgami.engine.operations.When;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.ListPreferences.OpenIn;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.SidebarPreferences.MonthMark;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.view.Views;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Puts what a {@link Session} has open in a {@link MainWindow}: the sidebar, the page that the user
 * has chosen and the status. It keeps where the user is; a new state of the files changes what the
 * page shows and not which page it is. Used on the JavaFX Application Thread.
 */
public final class Workbench {
  private static final Log LOG = Log.of(Workbench.class);

  /** The part of the page that the entries beside the calendar take by themselves. */
  private static final double LARGEST_COLUMN = 1.0 / 3;

  private static final PreferencePath DEFAULT_VIEW = PreferencePath.of("calendar", "default_view");
  private static final PreferencePath SYSTEM_REMINDERS =
      PreferencePath.of("calendar", "system_reminders");
  private static final PreferencePath SPAN = PreferencePath.of("agenda", "default_span");

  /** What is made in the background, for the log. */
  private enum Part {
    SIDEBAR,
    MONTH,
    FIRST_LOOK
  }

  /** Where the user is. */
  private sealed interface Place {}

  /** The first view, whichever it is. */
  private record Start() implements Place {}

  private record View(String name) implements Place {}

  /** The list of a day. */
  private record Day(LocalDate day) implements Place {}

  /** The page of the note of a day. */
  private record DayNote(LocalDate day) implements Place {}

  /** The page of a {@link PaneHost}. What the switches on places ask of one is here. */
  private non-sealed interface PanePlace extends Place {
    PaneHost host(Workbench window);

    /**
     * @param editor what is in the place of the pane while its text is edited
     */
    void show(Workbench window, Optional<Node> editor);

    /** Returns the page of a layout without tabs that is shown instead. */
    Place withoutTabs(Workbench window);

    /** The day that it is on; a page without days has no Previous, Next and Go to Today. */
    default Optional<LocalDate> date(Workbench window) {
      return Optional.empty();
    }

    /** Goes to the previous or the next part of time. */
    default void step(Workbench window, int periods) {}

    /** The same page once a file has another path. */
    default Place moved(FileMove move) {
      return this;
    }
  }

  /** The page of the tab Journal, on a day: it has the list and the note of the day. */
  private record Journal(LocalDate day) implements PanePlace {
    @Override
    public PaneHost host(Workbench window) {
      return window.journalPage;
    }

    @Override
    public void show(Workbench window, Optional<Node> editor) {
      window.showJournal(day, editor);
    }

    @Override
    public Place withoutTabs(Workbench window) {
      return window.notebook.dailyProperty().get() ? new DayNote(day) : new Day(day);
    }

    @Override
    public Optional<LocalDate> date(Workbench window) {
      return Optional.of(
          window.isAmongDays() ? window.journalPage.stream().dayProperty().get().orElse(day) : day);
    }

    @Override
    public void step(Workbench window, int periods) {
      if (window.isAmongDays()) {
        window.journalPage.stepMonths(periods);
      } else {
        window.goToDay(window.journalPage.level().step(day, periods));
      }
    }
  }

  /** The page of the tab Wiki, on a note; without one, the notes to choose from. */
  private record Wiki(Optional<Path> note) implements PanePlace {
    @Override
    public PaneHost host(Workbench window) {
      return window.wikiPage;
    }

    @Override
    public void show(Workbench window, Optional<Node> editor) {
      window.showWiki(note, editor);
    }

    @Override
    public Place withoutTabs(Workbench window) {
      return note.<Place>map(File::new).orElseGet(Links::new);
    }

    @Override
    public void step(Workbench window, int pages) {
      window.stepInWiki(pages);
    }

    @Override
    public Place moved(FileMove move) {
      return new Wiki(note.map(move::follow));
    }
  }

  /**
   * The calendar, which keeps how much it shows and the date. It has a pane in the tab Agenda only,
   * and is the same place in the other layouts.
   */
  private record Calendar() implements PanePlace {
    @Override
    public PaneHost host(Workbench window) {
      return window.agendaPage;
    }

    @Override
    public void show(Workbench window, Optional<Node> editor) {
      window.showAgenda(editor);
    }

    @Override
    public Place withoutTabs(Workbench window) {
      return this;
    }

    @Override
    public Optional<LocalDate> date(Workbench window) {
      return Optional.of(window.calendar.date());
    }

    @Override
    public void step(Workbench window, int periods) {
      window.leaveNote(() -> {
        window.calendar.step(periods);
        window.go(new Calendar());
      });
    }
  }

  private record File(Path path) implements Place {}

  /** What a query finds. */
  private record Search(String text) implements Place {
    /** The text may come from the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Search[length=" + text.length() + "]";
    }
  }

  /** Where the user was before a search, to come back to it. */
  private record Left(Place place, Place lastList, Place lastPage, Filter filter) {}

  /** What was found in the files when the first folder was chosen. */
  private record Found() implements Place {}

  private record Problems() implements Place {}

  /** The note editor. */
  private record Editing(Place before) implements Place {}

  /** The list of everything worth knowing about the files. */
  private record Diagnostics() implements Place {}

  /** The files and the links between them. */
  private record Links() implements Place {}

  /** The reminders of the system that are to do. */
  private record Reminders() implements Place {}

  /** What changed during a period. */
  private record Changes() implements Place {}

  private final MainWindow window;
  private final Session session;
  private final Background background;
  private final Messages messages;
  private final FolderChooser chooser;
  private final Pages pages;
  private final LoadingPage loading;
  private final ListPage list;
  private final OutlinePage outline;
  private final SearchPage search;

  /** The search of the journal layout. */
  private final FoundPage foundPage;

  private final PastResults pastResults;

  private final DiagnosticsPage diagnostics;
  private final LinkMapPage linkMap;
  private final CalendarPage calendar;
  private final QueryBox searchBox;
  private final MiniMonth month;
  private final SidebarView sidebar;
  private final SidebarActions sidebarActions;
  private final DayMarker monthMarker;
  private final DayPicker dayPicker;
  private final Background.Slot pageSlot;
  private final Background.Slot looking;
  private final PaletteNames paletteNames;
  private final RecentEntries recentEntries = new RecentEntries();
  private final EntryHistoryActions entryHistory;
  private final BooleanProperty ready = new SimpleBooleanProperty();
  private final BooleanProperty listed = new SimpleBooleanProperty();
  private final BooleanProperty outlined = new SimpleBooleanProperty();
  private final BooleanProperty searching = new SimpleBooleanProperty();

  /** Whether the search page of the journal layout is shown. */
  private final BooleanProperty onFoundPage = new SimpleBooleanProperty();

  private final BooleanBinding tabbed;

  /** Whether the user is in the text of a note: beside the note of a day there is a list too. */
  private final BooleanProperty editing = new SimpleBooleanProperty();

  /** Whether the calendar is shown. */
  private final BooleanProperty inCalendar = new SimpleBooleanProperty();

  /** Whether the page has a period before and after. */
  private final BooleanProperty dated = new SimpleBooleanProperty();

  /** Whether the page of the tab Wiki is in sight, whose steps are those between its pages. */
  private final BooleanProperty inWiki = new SimpleBooleanProperty();

  /** Whether the page of the tab Journal is in sight. */
  private final BooleanProperty inJournal = new SimpleBooleanProperty();

  private final ReadOnlyObjectWrapper<List<EntryInfo>> selected =
      new ReadOnlyObjectWrapper<>(this, "selected", List.of());

  /** The file that is shown, or that the selected entries are in; empty if it is not one. */
  private final ObjectProperty<Optional<Path>> file =
      new SimpleObjectProperty<>(this, "file", Optional.empty());

  private final EntryActions actions;
  private final FileActions filing;
  private final CaptureActions captures;
  private final NoteActions notes;
  private final ReportActions reports;
  private final SettingsFileActions settingsFile;
  private final LinkActions links;
  private final BacklinkActions backlinks;
  private final ChangesActions changes;
  private final NotebookActions notebook;
  private final DayNotePane dayNote;
  private final OtherCalendars otherCalendars;
  private final SystemReminderActions systemReminders;

  /** Which of them are shown. */
  private final CalendarsPanel calendarsPanel;

  private final CalendarCheckRunner calendarCheck;
  private final JournalPage journalPage;
  private final JournalNote journalNote;
  private final WikiPage wikiPage;
  private final PageActions pageActions;
  private final JournalLines journalLines;
  private final EarlierActions earlier;

  /**
   * The pages of the journal layout that have a pane. A page is added here, with a {@link
   * PanePlace} and a block in the section "The tabs of the journal layout", which has the steps.
   */
  private final List<PaneHost> hosts;

  /** Whether the text that is edited is in the pane of the page that it was opened from. */
  private boolean inPane;

  /** Whether a pane shows the page of a note while no entry is selected. */
  private final BooleanProperty onNotePage = new SimpleBooleanProperty();

  /** The list, below the note of the day when it is that of a day. */
  private final VBox listPage;

  private final DayNotePane calendarNote;

  /** The entries beside the calendar, to be dragged onto it. */
  private final EntriesColumn column;

  private final SideColumn calendarAndColumn;

  /** Whether the user is in that column, and not in the calendar. */
  private boolean inColumn;

  /** Whether the view of the calendar can have the column beside it. */
  private final BooleanProperty besideColumn = new SimpleBooleanProperty();

  /** Whether the layout has the column there whatever the user has chosen. */
  private final BooleanBinding columnAlways;

  /** Whether the column is in sight and cannot be taken away. */
  private final BooleanBinding columnStays;

  /** The calendar, with the note of the day that the user is on. */
  private final AgendaPage agendaPage;

  /** The node of that page. */
  private final Region calendarPage;

  /** The day of the month that is open in place, or null. */
  private DayBand band;

  /** The first day of the month that it was opened in. */
  private LocalDate bandMonth;

  /** Whether the calendar shows hours, which can be zoomed. */
  private final BooleanProperty hasHours = new SimpleBooleanProperty();

  /**
   * Whether the keyboard has been in the editor since it was opened, or since it was asked to go.
   */
  private boolean wasInEditor;

  private final DayNotePage dayPage;

  /** What the page of a day was opened with, while the note editor has its note; null otherwise. */
  private Opened opened;

  /** Whether the user is in the note of that page, and not in the agenda beside it. */
  private boolean inDayNote = true;

  private SessionState state;
  private Place place = new Start();

  /** What the banners offer that tell of a case at once, while the page has it. */
  private final Map<UUID, Banner.Action> leading = new HashMap<>();

  /** The list that was shown last, to come back to it. */
  private Place lastList = new Start();

  /** The list or the calendar that the filters apply to, to come back to it. */
  private Place lastPage = new Start();

  private final TagFilterActions tagFilter;

  /** Above what the filters apply to. */
  private final FilterLine filterLine;

  /** Whether the calendar has been shown, so that the tab of the agenda goes back to it. */
  private boolean calendarSeen;

  private Filter filter = Filter.NONE;

  /** What the dots of the month were last asked for; null before that. */
  private Marks marks;

  private Node shown;

  /** Null if no search was started. */
  private Left left;

  /** The view that was saved and is not in the preferences of the state yet, or null. */
  private String saved;

  /** The preferences that the window was built with; null as long as none are read. */
  private Preferences built;

  /** Made when it is first asked for. */
  private PreferencesWindow preferences;

  /**
   * Whether the files are being read, or were when the state came: no place is chosen for them yet.
   */
  private boolean reading = true;

  /** Whether the window has chosen what to show first. */
  private boolean begun;

  private Optional<Keeper> keeper = Optional.empty();

  private boolean quitting;
  private final ClockActions clocks;

  /** Null on a system that has no place for it. */
  private PresenceActions presence;

  /** Null on a system that has none. */
  private NotificationActions notifications;

  /** What could not be made, for the check of the start. */
  private int failures;

  private boolean sidebarReady;

  /**
   * @param notes say which file the note is
   */
  private record Opened(LocalDate day, NotePreferences notes) {}

  /**
   * What the dots of the month follow.
   *
   * @param closed whether the entries closed on a day are there
   */
  private record Marks(Filter filter, boolean closed) {}

  /** Puts the session in the window, and makes the changes that the user asks for. */
  public Workbench(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      FolderChooser chooser) {
    this(window, session, background, messages, chooser, SystemCalendar.NONE, Optional.empty());
  }

  /** Puts the session in the window, with the calendar of the system and without its reminders. */
  public Workbench(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      FolderChooser chooser,
      SystemCalendar systemCalendar,
      Optional<NativeTrials> trials) {
    this(
        window,
        session,
        background,
        messages,
        chooser,
        systemCalendar,
        SystemReminders.NONE,
        trials);
  }

  /**
   * Puts the session in the window, with the calendar and the reminders of the system. No address
   * is ever reached: the calendars of those of the preferences are those of an earlier run.
   */
  public Workbench(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      FolderChooser chooser,
      SystemCalendar systemCalendar,
      SystemReminders systemReminders,
      Optional<NativeTrials> trials) {
    this(
        window,
        session,
        background,
        messages,
        chooser,
        systemCalendar,
        systemReminders,
        AddressCalendar.withoutNetwork(session.dataDirectory(), ZoneId::systemDefault),
        trials);
  }

  /**
   * Puts the session in the window, with every other calendar that there can be.
   *
   * @param systemCalendar read only if the preferences ask for its events
   * @param systemReminders read only if the preferences ask for them
   * @param addresses read only if the preferences name any, and closed with the window
   * @param trials those of the native code that the two of the system call; empty if they call none
   */
  public Workbench(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      FolderChooser chooser,
      SystemCalendar systemCalendar,
      SystemReminders systemReminders,
      AddressCalendar addresses,
      Optional<NativeTrials> trials) {
    this.window = window;
    this.session = session;
    this.background = background;
    this.messages = messages;
    this.chooser = chooser;
    this.state = session.stateProperty().get();
    messages.setDates(state.preferences().dates());
    this.pages = new Pages(window.commands(), messages);
    this.loading = new LoadingPage(messages);
    this.actions = new EntryActions(window, session.writer(), background, messages, state);
    this.captures =
        new CaptureActions(window, session.writer(), background, messages, surroundings());
    captures.setDatePicker(actions.datePicker());
    this.notes =
        new NoteActions(
            window,
            session.writer(),
            session.syncProperty(),
            messages,
            actions,
            state,
            session.clock(),
            background,
            session.home(),
            this::versions,
            new MarkHost(),
            session::history,
            this::editWhole,
            this::closeNote);
    this.links = new LinkActions(window, session, background, messages, actions, this::follow);
    notes.editor().setLinks(links);
    notes.past().reader().setLinks(links.onlyFollowing());
    MentionActions mentions =
        new MentionActions(window, session, background, messages, actions, links, notes);
    this.backlinks =
        new BacklinkActions(
            background, messages, links.workspace(), this::names, this::goToPlace, mentions::link);
    actions.inspector().setBacklinks(backlinks.ofEntry(), backlinks.ofFile());
    this.notebook =
        new NotebookActions(
            window, session, background, messages, actions, links, ready, noteOpener());
    // What is offered after two brackets. Another kind of place is another source here.
    LinkSuggestions suggestions =
        new LinkSuggestions(messages, () -> session.stateProperty().get(), links);
    notes
        .editor()
        .setCompletion(
            window.overlay(),
            background,
            List.of(
                suggestions.days(),
                suggestions.notes(),
                suggestions.begunDays(),
                suggestions.headings()));
    PeriodNotes periodNotes = new PeriodNotes(messages, this::openPeriodNote);
    periodNotes.setInJournal(() -> window.hasTabs().get());
    this.dayNote =
        new DayNotePane(background, messages, notebook::openDay, notebook::addToDay, periodNotes);
    RowIntent.Handler handler = this::handle;
    this.list = new ListPage(background, messages, handler);
    this.listPage = new VBox(dayNote, list.node());
    VBox.setVgrow(list.node(), Priority.ALWAYS);
    this.outline = new OutlinePage(background, messages, pages, handler);
    this.search = new SearchPage(background, messages, handler);
    this.tabbed = window.hasTabs();
    this.pastResults = new PastResults(background, messages, session.clock(), this::pastFolder);
    this.foundPage =
        new FoundPage(background, window.commands(), window.overlay(), pastResults, messages);
    this.diagnostics = new DiagnosticsPage(background, messages, this::follow);
    WriterChanges changes = new WriterChanges(session.writer(), () -> state, messages);
    this.linkMap =
        new LinkMapPage(
            background,
            messages,
            this::updateSelected,
            path -> goAndFocus(pageOf(path)),
            this::names);
    backlinks.setOnFound(() -> {
      if (place instanceof Links) {
        showLinks();
      } else {
        shownHost().ifPresent(PaneHost::showLinks);
      }
      foundPage.linksFound();
      if (band != null) {
        band.listLinks();
      }
    });
    this.calendar =
        new CalendarPage(
            background,
            messages,
            state.today(),
            () -> LocalDateTime.now(session.clock()),
            changes,
            handler);
    this.column = new EntriesColumn(background, messages, handler);
    this.calendarAndColumn =
        new SideColumn(
            calendar.node(), column.node(), messages.text("calendar.column.width"), LARGEST_COLUMN);
    calendarAndColumn.chosenWidthProperty().bindBidirectional(window.entriesWidthProperty());
    calendarAndColumn.setColumnShown(false);
    this.columnAlways =
        Bindings.createBooleanBinding(
            () -> window.arrangementProperty().get().column() == Arrangement.EntriesColumn.ALWAYS,
            window.arrangementProperty());
    this.columnStays = columnAlways.and(besideColumn);
    this.calendarNote =
        DayNotePane.inOneLine(
            background, messages, notebook::openDay, notebook::addToDay, periodNotes);
    this.dayPage = new DayNotePage(background, messages, periodNotes, handler);
    dayPage.agendaWidthProperty().bindBidirectional(window.dayListWidthProperty());
    this.otherCalendars =
        new OtherCalendars(
            window,
            messages,
            systemCalendar,
            systemReminders,
            trials,
            new FileCalendar(session.poll(), ZoneId::systemDefault),
            session::calendarFiles,
            addresses,
            this::namesNoAddress,
            session.clock(),
            ready,
            this::showEvents);
    this.calendarsPanel =
        new CalendarsPanel(
            window, session, messages, otherCalendars, ready, this::showCalendarPreferences);
    this.calendarCheck =
        new CalendarCheckRunner(
            otherCalendars,
            session.clock(),
            !SystemVersions.current().application().equals(SystemVersions.NOT_PACKAGED),
            System::nanoTime,
            CalendarCheckRunner.Limits.DEFAULT);
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            calendarCheck.close();
          }
        });
    list.setEvents(otherCalendars);
    calendar.setEvents(otherCalendars);
    column.setEvents(otherCalendars);
    dayPage.setEvents(otherCalendars);
    this.systemReminders =
        new SystemReminderActions(
            window,
            background,
            messages,
            otherCalendars,
            ready,
            () -> goAndFocus(new Reminders()),
            () -> {
              showPreferences();
              preferences.show(SYSTEM_REMINDERS);
            });
    this.pageActions =
        new PageActions(
            session.writer(), actions, links, window.banners(), () -> state, this::read);
    this.journalPage =
        new JournalPage(
            background,
            messages,
            window.commands(),
            () -> LocalDateTime.now(session.clock()),
            window.journalPartsProperty().get(),
            paneOwner(),
            journalOwner());
    notes.editor().setOnMark(this::toggleLine);
    this.journalNote =
        new JournalNote(messages, journalPage, window.commands(), journalNoteOwner());
    journalNote.setOnPeriod(this::showPeriod);
    window.journalPartsProperty().bind(journalPage.foldsProperty());
    journalPage.under().setFolded(window.journalUnderProperty().get());
    window.journalUnderProperty().bind(journalPage.under().foldedProperty());
    JournalLevel.of(window.journalLevelProperty().get()).ifPresent(journalPage::setLevel);
    journalPage.setEvents(otherCalendars);
    this.agendaPage =
        new AgendaPage(
            background,
            messages,
            calendarNote,
            calendarAndColumn,
            calendar,
            links.workspace(),
            () -> LocalDateTime.now(session.clock()),
            journalPage,
            paneOwner(),
            agendaOwner());
    this.calendarPage = agendaPage.node();
    journalPage.setChanges(
        new DayChangeActions(window, session, background, messages, links, notes, () -> state)
            .part());
    this.wikiPage =
        new WikiPage(
            background, messages, window.commands(), paneOwner(), this::goToPlace, mentions::link);
    wikiPage.setOnChoose(this::chooseInWiki);
    backlinks.setOnMentions(wikiPage::showMentions);
    this.hosts =
        List.of(
            agendaPage,
            // The page of the tab Wiki (M12-T09).
            wikiPage,
            // The page of the tab Journal.
            journalPage);
    hosts.forEach(host -> host.pane().setWriter(notes.editor(), window.commands()));
    this.searchBox = new QueryBox(window.searchField(), window.overlay(), messages);
    this.month = new MiniMonth(messages, state.today());
    this.sidebar = new SidebarView(messages, month, window.sidebarGroupsProperty().get());
    this.sidebarActions =
        new SidebarActions(
            window,
            background,
            messages,
            sidebar,
            this::names,
            model -> {
              window.showSidebar(sidebar);
              sidebarReady = true;
              forgetLostFilters(model);
            },
            failure -> logFailure(Part.SIDEBAR, failure));
    sidebarActions.setNotes(wikiPage.lines(), wikiPage::showNotes);
    this.changes =
        new ChangesActions(
            window,
            session,
            background,
            messages,
            List.of(sidebar, wikiPage.lines()),
            ready,
            new ChangesActions.Host() {
              @Override
              public void show() {
                goAndFocus(new Changes());
              }

              @Override
              public String name(Path note) {
                return names(state.content()).name(note, Optional.empty());
              }

              @Override
              public void open(Path note, VersionId version, Against from) {
                notes.past().open(note, version, new Sight.Nothing(), from);
              }

              @Override
              public void openNow(Path note, ChangeMarks.Since since) {
                notes.marks().showSince(note, since);
              }

              @Override
              public OrgEditor reader() {
                OrgEditor reader = OrgEditor.reader(messages);
                reader.setImages(background, session.home());
                reader.setLinks(links.onlyFollowing());
                return reader;
              }

              @Override
              public void showDeleted(Path note) {
                openPast(new PastTarget.Gone(note));
              }

              @Override
              public void refuse(String text) {
                Workbench.this.refuse(text);
              }
            });
    this.monthMarker =
        new DayMarker(background, month::setMarks, failure -> logFailure(Part.MONTH, failure));
    this.dayPicker =
        new DayPicker(window, background, messages, () -> markedBy(DayMarker.ALL), this::goToDay);
    this.pageSlot = background.slot();
    this.looking = background.slot();

    this.tagFilter =
        new TagFilterActions(
            window.commands(),
            messages,
            sidebar,
            () -> filter.tags(),
            value -> narrow(filter.with(value)));
    this.filterLine =
        new FilterLine(
            messages,
            () -> {
              narrow(filter.with(filter.tags().cleared()));
              focusContent();
            });
    window.setAboveContent(filterLine);
    window.sidebarGroupsProperty().bind(sidebar.toggledProperty());
    window.setOnDiagnostics(this::showDiagnostics);
    window.banners().setOnMore(this::showDiagnostics);
    diagnostics.panel().setOnPerform(window.banners()::perform);
    actions.setSurroundings(this::listInSight, this::showDiagnostics);
    window
        .banners()
        .keptProperty()
        .addListener((_, _, _) -> {
          showStatus();
          if (place instanceof Diagnostics) {
            diagnostics.show(state, window.banners().keptProperty().get());
          }
        });
    window.setOnSettingsNotice(() -> go(new Problems()));
    window.setProblemActions(this::toProblem);
    sidebar.setOnChoose(this::choose);
    month.setOnDay(this::chooseDay);
    window.setOnFocusContent(this::focusContent);
    new LayoutActions(window, session, messages);
    window.arrangementProperty().addListener((_, before, now) -> arranged(before, now));
    fitPages(window.arrangementProperty().get());
    month.monthProperty().addListener((_, _, _) -> markMonth());

    Commands commands = window.commands();
    commands.on(CommandId.CHOOSE_WORKSPACE, this::chooseFolder);
    commands.on(
        CommandId.PREFERENCES,
        this::showPreferences,
        window.sheets().openProperty().not(),
        messages.text("palette.reason.sheet"));
    commands.on(
        CommandId.CHECK_CALENDARS,
        this::checkCalendars,
        window.sheets().openProperty().not(),
        messages.text("palette.reason.sheet"));
    commands.on(CommandId.QUIT, () -> quit(Platform::exit));
    String noFolder = messages.text("palette.reason.no-folder");
    this.paletteNames =
        paletteNames(background, session, new WorkspaceNames(), file -> goAndFocus(pageOf(file)));
    window.setPlaces(
        this::viewItems,
        paletteNames,
        paletteNames(background, session, paletteNames.names(), this::openText),
        ready);
    commands.on(CommandId.SHOW_LAST_LIST, () -> goAndFocus(lastList), ready, noFolder);
    commands.on(CommandId.GO_TODAY, () -> goToDay(state.today()), ready, noFolder);
    implementDayPicker(commands);
    implementLevels(commands);
    implementCalendar(commands);
    implementDayNote(commands);
    implementTabs(commands);
    implementAgenda(commands);
    String noOutline = messages.text("palette.reason.no-outline");
    commands.on(CommandId.BODY_PREVIEW, outline::toggleBodies, outlined, noOutline);
    commands.on(CommandId.FOLD_ALL, outline.outline()::foldAll, outlined, noOutline);
    commands.on(CommandId.UNFOLD_ALL, outline.outline()::unfoldAll, outlined, noOutline);
    commands.on(CommandId.FILTER_OUTLINE, outline::filter, outlined, noOutline);
    commands.on(CommandId.FILTER_BY_KEYWORD, () -> outline.filter("todo:"), outlined, noOutline);
    commands.on(CommandId.FILTER_BY_TAG, () -> outline.filter("tag:"), outlined, noOutline);
    commands.on(CommandId.FILTER_BY_TEXT, () -> outline.filter(""), outlined, noOutline);
    commands.on(
        CommandId.SHOW_LINK_MAP,
        () -> {
          Optional<Path> from = file.get();
          leaveNote(() -> {
            linkMap.open(from);
            goAndFocus(new Links());
          });
        },
        ready,
        noFolder);
    commands.on(CommandId.SHOW_DIAGNOSTICS, this::showDiagnostics, ready, noFolder);
    implementSearch(commands);
    for (AgendaListView view :
        List.of(
            list.list(),
            outline.outline().list(),
            search.list(),
            dayPage.agenda().list(),
            column.page().list())) {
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
            sidebarActions.lookAgain();
          }
        });

    selected.addListener((_, _, _) -> actions.inspect(selectedEntries(), state));
    selected.addListener((_, _, _) -> listLinks());
    file.addListener((_, _, _) -> listLinks());
    commands.on(
        CommandId.MARK_DONE,
        this::toggleDone,
        actions
            .available()
            .and(
                Bindings.createBooleanBinding(
                    () -> selected.get().stream().anyMatch(entry -> entry.keyword().isPresent()),
                    selected)),
        messages.text("palette.reason.no-task"));
    commands.on(
        CommandId.MARK_DONE_STOP_REPEATING,
        () -> actions.finishForGood(selected.get().getFirst()),
        actions
            .available()
            .and(
                Bindings.createBooleanBinding(
                    () ->
                        selected.get().size() == 1
                            && EntryActions.repeats(selected.get().getFirst()),
                    selected)),
        messages.text("palette.reason.no-repeater"));
    commands.on(
        CommandId.ADD_NOTE,
        () -> actions.addNote(selected.get().getFirst()),
        actions
            .available()
            .and(Bindings.createBooleanBinding(() -> selected.get().size() == 1, selected)),
        messages.text("palette.reason.no-entry"));
    implementDates(commands);
    implementEditor(commands);

    commands.on(
        CommandId.CAPTURE, () -> captures.start(false), actions.available().and(ready), noFolder);
    commands.on(
        CommandId.CAPTURE_HERE,
        () -> captures.start(true),
        actions
            .available()
            .and(ready)
            .and(Bindings.createBooleanBinding(() -> selected.get().size() == 1, selected)),
        messages.text("palette.reason.no-entry"));

    new DiagnosticActions(window, session, background, messages, otherCalendars::files);
    new CalendarActions(window, session, messages, ready);
    this.reports = new ReportActions(window, session, messages, list, listed);
    this.settingsFile =
        new SettingsFileActions(window, session, messages, chooser, this::keeper, this::place);
    new SyncActions(window, session, background, messages, ready);
    new NamedVersionActions(
        window,
        session,
        background,
        messages,
        ready,
        notes,
        this::namedVersions,
        file,
        note -> names(state.content()).name(note, Optional.empty()));
    new ConnectionActions(window, session, messages, ready, this::checkConnection);
    new ReminderActions(window, session, messages, ready, this::goTo);
    this.clocks =
        new ClockActions(
            window,
            session,
            background,
            messages,
            actions,
            selected.getReadOnlyProperty(),
            this::goTo);
    StructureActions structure =
        new StructureActions(
            window,
            session,
            background,
            messages,
            actions,
            selected.getReadOnlyProperty(),
            editing.not(),
            this::listInSight,
            this::follow);
    this.entryHistory =
        new EntryHistoryActions(
            window,
            session,
            background,
            messages,
            actions,
            notes,
            links,
            () -> state,
            ready,
            selected.getReadOnlyProperty(),
            editing,
            this::focusContent);
    OverdueActions overdue =
        new OverdueActions(window, session, messages, actions, editing, this::listInSight);
    TagActions tags =
        new TagActions(window, session, background, messages, actions, structure, editing);
    new KeywordActions(window, session, background, messages, actions, structure, editing);
    this.filing =
        new FileActions(
            window,
            session,
            background,
            messages,
            actions,
            links.workspace(),
            List.of(sidebar, wikiPage.lines()),
            notebook,
            notes.editor().modifiedProperty(),
            file,
            new FileActions.Surroundings() {
              @Override
              public void looksAgain() {
                sidebarActions.lookAgain();
              }

              @Override
              public void moved(FileMove move) {
                sidebarActions.moved(move.from(), move.to());
              }

              @Override
              public void trashed(Path gone) {
                closeTrashed(gone);
              }
            });
    tags.setOnRenaming(tagFilter::expect);
    tags.setOnChanged((tag, name) -> {
      Filter followed = filter.with(tagFilter.follow(tag, name));
      if (!followed.equals(filter)) {
        filter = followed;
        showPage();
      }
    });
    sidebarActions.setTagChoice(tagFilter::choice);
    sidebarActions.setCalendarMenu(calendarsPanel::menu);
    calendarsPanel.linesProperty().subscribe(sidebarActions::setCalendars);
    sidebarActions.setMoreMenus(key ->
        key instanceof SidebarItem.Tag(String name, _)
            ? Stream.of(
                    tagFilter.menu(name),
                    List.<MenuItem>of(new SeparatorMenuItem()),
                    tags.menu(name))
                .flatMap(List::stream)
                .toList()
            : filing.menu(key));
    SidebarDrags drags =
        new SidebarDrags(
            messages, sidebar, sidebarActions, filing, structure, changes, () -> state);
    sidebar.setLineDrag(drags::ofLine);
    for (AgendaListView view :
        List.of(list.list(), outline.outline().list(), search.list(), dayPage.agenda().list())) {
      view.setRowDrag(drags.ofEntries());
    }
    column
        .page()
        .list()
        .setRowDrag(
            new RowDrags(
                List.of(new TimeBlocks(calendar, changes, actions, messages), drags.ofEntries())));

    this.earlier =
        new EarlierActions(
            window,
            session,
            background,
            messages,
            actions,
            structure,
            notebook,
            ready,
            this::leavePane);
    journalPage.setEarlier(earlier::listed);
    this.journalLines =
        new JournalLines(
            journalPage,
            background,
            messages,
            commands,
            new JournalLines.Actions(
                actions, pageActions, notebook, clocks, overdue, earlier, changes),
            () -> state,
            new JournalLines.Surroundings(
                this::leavePane, inJournal, ready, selected.getReadOnlyProperty()));
    JournalHours journalHours =
        new JournalHours(
            journalPage,
            messages,
            commands,
            new JournalHours.Kept(window.journalHoursProperty(), window.hoursZoomProperty()),
            changes,
            inJournal,
            this::captureAt);
    journalLines.addPlace(journalHours.place(changes, actions));
    window.journalHoursProperty().subscribe(this::showHasHours);
    journalPage.hasScheduleProperty().subscribe(this::showHasHours);
    new JournalProperties(
        journalPage,
        journalNote,
        background,
        messages,
        commands,
        notebook,
        session,
        new JournalProperties.Surroundings(
            this::leavePane, notes::saveBefore, inJournal, ready, window.journalLevelProperty()));

    commands.on(
        CommandId.SHOW_LAST_CHANGE,
        actions::showLast,
        actions.lastAvailable(),
        messages.text("palette.reason.no-change"));
    commands.on(
        CommandId.SHOW_BACKUPS,
        () -> actions.showBackups(file.get().orElseThrow()),
        actions.available().and(Bindings.createBooleanBinding(() -> file.get().isPresent(), file)),
        messages.text("palette.reason.no-file"));

    sidebarActions.implement(commands, file);

    session.stateProperty().addListener((_, before, after) -> follow(before, after));
    follow(null, state);
  }

  /** Shows the outline of a file. */
  void openFile(Path file) {
    go(new File(file));
  }

  private void implementCalendar(Commands commands) {
    String noFolder = messages.text("palette.reason.no-folder");
    String inStrip = messages.text("palette.reason.strip");
    for (Period.Kind kind : Period.Kind.values()) {
      commands.on(
          command(kind),
          () ->
              leaveNote(() ->
                  showCalendar(kind, place instanceof Day(LocalDate day) ? day : calendar.date())),
          ready,
          noFolder);
      if (!fitsInStrip(kind)) {
        commands.refuseWhile(command(kind), window.isStrip(), inStrip);
      }
    }
    commands.refuseWhile(CommandId.TOGGLE_ENTRIES_COLUMN, window.isStrip(), inStrip);
    commands.on(
        CommandId.GO_BACK,
        () -> step(-1),
        stepping(wikiPage.canGoBackProperty(), "palette.reason.no-page-before"));
    commands.on(
        CommandId.GO_FORWARD,
        () -> step(1),
        stepping(wikiPage.canGoForwardProperty(), "palette.reason.no-page-after"));
    implementPlaces(commands);
    BooleanProperty closed = window.closedEntriesProperty();
    commands.on(
        CommandId.TOGGLE_CLOSED_ENTRIES,
        () -> {
          closed.set(!closed.get());
          showPage();
        },
        inCalendar,
        messages.text("palette.reason.no-calendar"));
    commands.checkedWhile(CommandId.TOGGLE_CLOSED_ENTRIES, closed);
    implementColumn(commands);
    calendar.setOnSelection(this::followAgenda);
    calendar.setOnDate(() -> {
      if (place instanceof Calendar) {
        followCalendar();
        titleCalendar();
      }
    });
    calendar.setOnPeriod(this::showPage);
    calendar.setOnCreate(this::captureAt);
    calendar.setOnDay(day -> {
      calendar.go(
          switch (state.preferences().calendar().year().clickOpens()) {
            case DAY -> Period.Kind.DAY;
            case WEEK -> Period.Kind.WEEK;
            case MONTH -> Period.Kind.MONTH;
          },
          day);
      goAndFocus(new Calendar());
    });
  }

  /** A new entry is asked for at an empty place of the hours. */
  private void captureAt(When when) {
    if (!window.commands().get(CommandId.CAPTURE).disabled().get()) {
      captures.start(PlannedDate.of(when));
    }
  }

  /**
   * Says what stands in the way of a step: in the Wiki the steps are those between its pages, and
   * elsewhere those of time.
   */
  private ObjectBinding<Optional<String>> stepping(ObservableBooleanValue page, String noPage) {
    return Bindings.createObjectBinding(
        () ->
            inWiki.get()
                ? page.get() ? Optional.empty() : Optional.of(messages.text(noPage))
                : dated.get()
                    ? Optional.empty()
                    : Optional.of(messages.text("palette.reason.no-period")),
        inWiki,
        page,
        dated);
  }

  /** Back and Forward, between the places that were shown in the Journal or in the Wiki. */
  private void implementPlaces(Commands commands) {
    commands.on(
        CommandId.PLACE_BACK,
        () -> stepInPlaces(-1),
        placeThere(
            journalPage.canGoBackProperty(),
            wikiPage.canGoBackProperty(),
            "palette.reason.no-page-before"));
    commands.on(
        CommandId.PLACE_FORWARD,
        () -> stepInPlaces(1),
        placeThere(
            journalPage.canGoForwardProperty(),
            wikiPage.canGoForwardProperty(),
            "palette.reason.no-page-after"));
  }

  private ObjectBinding<Optional<String>> placeThere(
      ObservableBooleanValue ofJournal, ObservableBooleanValue ofWiki, String none) {
    return Bindings.createObjectBinding(
        () -> {
          if (!inJournal.get() && !inWiki.get()) {
            return Optional.of(messages.text("palette.reason.no-places"));
          }
          boolean isThere = (inWiki.get() ? ofWiki : ofJournal).get();
          return isThere ? Optional.empty() : Optional.of(messages.text(none));
        },
        inJournal,
        inWiki,
        ofJournal,
        ofWiki);
  }

  private void stepInPlaces(int direction) {
    if (inWiki.get()) {
      stepInWiki(direction);
      return;
    }
    // What had the keyboard may be of the day that is left.
    boolean inPage = journalPage.pane().isFocusWithin();
    boolean inJournalPage = journalPage.isFocusWithin();
    leaveNote(() ->
        journalPage
            .step(direction)
            .ifPresent(to -> {
              setLevel(to.level());
              go(new Journal(to.date()));
              if (inPage && journalPage.hasPane()) {
                journalPage.pane().focusPage();
              } else if (inJournalPage && !journalPage.isFocusInSight()) {
                // It was in what the other level has shown.
                journalPage.focusContent();
              }
            }));
  }

  // --- The tabs of the journal layout ----------------------------------------
  //
  // Each tab has one page, and each page two methods below: one goes to it, one says whether a
  // place is it. Nothing else in this class knows which page a tab has.
  //
  // A page with a pane, whose pencil puts the note editor there, is added in three steps:
  // (a) the page implements PaneHost, with a PagePane made with paneOwner();
  // (b) it is put in the list "hosts" in the constructor;
  // (c) its block below has the two methods, what shows it and its owner; its record among the
  //     places implements PanePlace. The switches on places and on what is shown ask these two.

  private void implementTabs(Commands commands) {
    BooleanBinding noTabs = window.hasTabs().not();
    String noFolder = messages.text("palette.reason.no-folder");
    String otherLayout = messages.text("palette.reason.journal-only");
    for (Tab tab : Tab.values()) {
      Runnable page =
          switch (tab) {
            case JOURNAL -> this::openJournal;
            case AGENDA -> this::openAgenda;
            case WIKI -> this::openWiki;
          };
      commands.on(tab.command(), page, ready, noFolder);
      commands.refuseWhile(tab.command(), noTabs, otherLayout);
    }
    notes.textProperty().addListener((_, _, _) -> showLine());
  }

  /** Returns the tab whose page is shown; none for the search, the problems and the like. */
  private Optional<Tab> tab() {
    if (!(state.phase() instanceof Ready)) {
      return Optional.empty();
    }
    if (place instanceof Editing(Place before)) {
      return panePlace().isEmpty() && notes.file().filter(this::isNote).isPresent()
          ? Optional.of(Tab.WIKI)
          : tabOf(before);
    }
    return tabOf(place);
  }

  private Optional<Tab> tabOf(Place page) {
    return isJournal(page)
        ? Optional.of(Tab.JOURNAL)
        : isAgenda(page)
            ? Optional.of(Tab.AGENDA)
            : isWiki(page) ? Optional.of(Tab.WIKI) : Optional.empty();
  }

  /** Marks the tab of the page, and names its file in the line under it. */
  private void showLine() {
    window.showTab(tab());
    boolean text = shown == notes.node() || shown == dayPage.node();
    window.showFile(shownFile());
    window.showText(
        text || isEditorInPane()
            ? notes.textProperty().get()
            // A page is read from its file.
            : shownHost().flatMap(PaneHost::file).or(this::fileOfBand).isPresent()
                ? TextState.SAVED
                : TextState.NONE);
  }

  // The pages with a pane, whichever is shown.

  /** The page with a pane that is in sight, with or without the editor in it. */
  private Optional<PaneHost> shownHost() {
    return shown == null
        ? Optional.empty()
        : hosts.stream().filter(host -> host.node() == shown && host.hasPane()).findFirst();
  }

  /** Whether the page of the Journal is in sight without a pane. */
  private boolean isDaysPage() {
    return shown == journalPage && !journalPage.hasPane();
  }

  /** The place that has a pane, where the editor may be in it. */
  private Optional<PanePlace> panePlace() {
    Place page = inPane && place instanceof Editing(Place before) ? before : place;
    return page instanceof PanePlace pane ? Optional.of(pane) : Optional.empty();
  }

  /** Whether the editor is in the pane of the page in sight. */
  private boolean isEditorInPane() {
    return place instanceof Editing && shownHost().isPresent();
  }

  /** Runs something once the text that is edited may be left, and shows the page again. */
  private void leavePane(Runnable then) {
    leaveNote(() -> {
      then.run();
      showPage();
    });
  }

  /** Something else is selected on a page with a pane, which may not be in sight. */
  private void followHost(PaneHost host) {
    if (shown == host.node()) {
      updateSelected();
      showLine();
    }
  }

  /** What the pane of any page asks. */
  private PagePane.Owner paneOwner() {
    return new PagePane.Owner() {
      @Override
      public void request(PageRequest request) {
        Optional<Path> of = shownHost().flatMap(PaneHost::file);
        switch (request) {
          case PageRequest.Toggle(var box) -> of.ifPresent(path -> pageActions.toggle(path, box));
          case PageRequest.Mark(EntryInfo entry) -> leavePane(() -> toggleLine(entry));
          case PageRequest.Follow link -> of.ifPresent(path -> pageActions.follow(path, link));
          case PageRequest.GoToDay(LocalDate day) -> openDayPage(day);
          case PageRequest.Edit(int offset) -> editPage(OptionalInt.of(offset));
          case PageRequest.Write _ -> {
            if (isEditorInPane()) {
              closeNote();
            } else {
              editPage(OptionalInt.empty());
            }
          }
          case PageRequest.Fold _ -> {}
        }
      }

      @Override
      public void open(Path path, Optional<EntryInfo> entry) {
        Workbench.this.goTo(path, entry);
      }

      @Override
      public void openLinked(Path path, Optional<EntryInfo> entry) {
        goToPlace(path, entry);
      }

      @Override
      public Optional<Backlinks> backlinks(WorkspaceContent content) {
        return backlinks.found(content);
      }
    };
  }

  /** Goes where a link of a page leads, to read it there. */
  private void read(Resolution.Found target, String said) {
    leaveNote(() -> {
      if (hasPageInWiki(target.file())) {
        openNote(target.file(), target.offset());
      } else {
        goTo(target.file(), target.entry());
      }
      pageActions.tell(said);
    });
  }

  /**
   * Has the page in sight written in its place. Its lines stay where they are, and its sections
   * folded.
   *
   * @param at the place in the text of the file where the cursor goes; without one it goes to the
   *     end
   */
  private void editPage(OptionalInt at) {
    if (!actions.available().get()) {
      return;
    }
    if (shownHost().isEmpty()) {
      return;
    }
    if (shownHost().get().pane().isDraft()) {
      writeDraft();
      return;
    }
    PageView read = shownHost().get().pane().page();
    OptionalDouble y = at.isPresent() ? read.lineAt(at.getAsInt()) : OptionalDouble.empty();
    Set<Integer> folded = read.foldedInFile();
    switch (shownHost().get().pane().asked().orElse(null)) {
      case null -> {}
      case PageSubject.OfFile(Path path) ->
          state
              .content()
              .outline(path)
              .map(Passage::wholeFile)
              .ifPresent(passage -> {
                edit(passage, true);
                startOnPage(passage, 0, at, y, folded);
              });
      case PageSubject.OfEntry(EntryInfo page) ->
          actions.whenSettled(
              page,
              entry ->
                  CaptureForm.follow(entry, state.content())
                      .ifPresent(now -> {
                        recentEntries.opened(now.info());
                        Passage passage = Passage.subtree(now);
                        edit(passage, true);
                        // The entry may have moved in its file since the page was read.
                        int moved = start(now.info()) - start(page);
                        startOnPage(passage, moved, at, y, folded);
                      }));
    }
  }

  /**
   * @param moved how far the passage is from where it was in its file when the page was read
   * @param y where the line was on the page
   * @param folded the titles of the folded sections, by their places in the text of the file then
   */
  private void startOnPage(
      Passage passage, int moved, OptionalInt at, OptionalDouble y, Set<Integer> folded) {
    OrgEditor editor = notes.editor();
    editor.foldAt(
        folded.stream()
            .map(offset -> offset + moved)
            // The title of the page itself is not in its text.
            .filter(offset -> passage.offsetInFile(passage.offsetOf(offset)) == offset)
            .map(passage::offsetOf)
            .toList());
    at.ifPresentOrElse(
        offset -> editor.moveTo(passage.offsetOf(offset + moved)), editor::moveToEnd);
    y.ifPresent(editor::showCaretAt);
  }

  /** Has the note in sight written before there is one: what is typed creates it. */
  private void writeDraft() {
    if (!(place instanceof Journal(LocalDate day))) {
      return;
    }
    Optional<JournalPeriod> period =
        journalPage
            .level()
            .period()
            .map(kind -> JournalPeriod.of(kind, day, state.preferences().agenda().weekStart()));
    if (!(period
            .flatMap(of -> notebook.ofPeriod(of.kind(), of.dayOfNote(), state))
            .or(() -> period.isPresent() ? Optional.empty() : notebook.ofDay(day, state))
            .orElse(null)
        instanceof NotebookActions.OfDay.Missing(Path missing))) {
      return;
    }
    inPane = true;
    wasInEditor = false;
    saved = null;
    searchBox.stop();
    journalPage.pane().prepareWriter();
    period.ifPresentOrElse(
        of -> openMissingPeriod(of, missing), () -> openMissingDay(day, missing));
    place = new Editing(place);
    showPage();
    notes.editor().requestFocus();
  }

  /** Whether the pane of the page in sight is that of a text. */
  private boolean isOnPage(Passage passage) {
    return place instanceof PanePlace
        && shownHost()
            .flatMap(host -> host.pane().asked())
            .filter(page -> page.file().equals(passage.path()))
            .filter(page ->
                page.ofEntry()
                    .flatMap(one -> CaptureForm.follow(new SelectedEntry(one), state.content()))
                    .map(one -> start(one.info()))
                    .equals(passage.entry().map(Workbench::start)))
            .isPresent();
  }

  // The tab Journal.

  private void openJournal() {
    Place today = journal();
    if (place.equals(today)) {
      focusContent();
    } else {
      goAndFocus(today);
    }
  }

  /** Returns the page that a window with tabs starts with. */
  private Place journal() {
    return new Journal(state.today());
  }

  private static boolean isJournal(Place page) {
    return page instanceof Journal;
  }

  /** The list and the note of a day are one page in a window with tabs, and two in the others. */
  private Place fitted(Place page) {
    boolean tabs = window.hasTabs().get();
    return switch (page) {
      case Day(LocalDate day) when tabs -> new Journal(day);
      case DayNote(LocalDate day) when tabs -> new Journal(day);
      case PanePlace pane when !tabs -> pane.withoutTabs(this);
      case Editing(Place before) -> new Editing(fitted(before));
      default -> page;
    };
  }

  /** Has the place fit the layout, which may be another one since. */
  private void fitPlace() {
    if (!window.hasTabs().get()) {
      // No page has a pane there: the editor has the page for itself.
      inPane = false;
    }
    Place fitting = fitted(place);
    if (place instanceof DayNote && fitting instanceof Journal && notes.isOpen()) {
      if (notes.isUnsaved()) {
        // What is typed stays, in the place of the page.
        inPane = true;
        fitting = new Editing(fitting);
      } else {
        notes.close();
      }
    }
    place = fitting;
  }

  /**
   * @param editor what is in the place of the page
   */
  private void showJournal(LocalDate day, Optional<Node> editor) {
    lastPage = new Journal(day);
    calendar.go(calendar.kind(), day);
    month.goTo(day);
    if (startsWithLast()) {
      window.shownProperty().set(Optional.of(new WindowState.ShownNote(day, state.today())));
    } else if (calendarSeen) {
      window
          .shownProperty()
          .set(Optional.of(new WindowState.ShownCalendar(calendar.kind(), day, state.today())));
    }
    journalPage.show(day, filter, state, editor);
    show("", null, journalPage);
  }

  /** Whether the days of the journal are in sight one under another, without the page of one. */
  private boolean isAmongDays() {
    return isJournal(place) && !journalPage.hasPane();
  }

  private void implementLevels(Commands commands) {
    for (JournalLevel level : JournalLevel.values()) {
      CommandId id =
          switch (level) {
            case DAY -> CommandId.SHOW_JOURNAL_DAY;
            case WEEK -> CommandId.SHOW_JOURNAL_WEEK;
            case MONTH -> CommandId.SHOW_JOURNAL_MONTH;
            case YEAR -> CommandId.SHOW_JOURNAL_YEAR;
            case ALL -> CommandId.SHOW_JOURNAL_ALL;
          };
      commands.on(id, () -> showLevel(level), ready, messages.text("palette.reason.no-folder"));
      commands.refuseWhile(
          id, window.hasTabs().not(), messages.text("palette.reason.journal-only"));
    }
  }

  /** Goes to the Journal at a level: on the day in sight if it is the page, else on today. */
  private void showLevel(JournalLevel level) {
    if (isJournal(place) && journalPage.level() == level) {
      focusContent();
      return;
    }
    showLevel(
        level,
        () ->
            panePlace()
                .filter(Workbench::isJournal)
                .flatMap(pane -> pane.date(this))
                .orElse(state.today()));
  }

  /**
   * Goes to the Journal on the week, the month or the year of a day, with its figures and its note.
   */
  public void showPeriod(NotePeriod kind, LocalDate day) {
    showLevel(JournalLevel.of(kind), () -> day);
  }

  /**
   * Opens the note of the period that a day is in: at its level of the Journal, where it is pale as
   * long as there is none, or by itself in the other layouts, where it is created first.
   */
  private void openPeriodNote(NotePeriod kind, LocalDate day) {
    if (!tabbed.get()) {
      notebook.openPeriod(kind, day);
      return;
    }
    LocalDate start = kind.start(day);
    LocalDate noted =
        JournalPeriod.of(kind, day, state.preferences().agenda().weekStart()).dayOfNote();
    // Where weeks do not start on Monday, the week of the day may have the note of another one.
    LocalDate in = kind.start(noted).equals(start) ? day : start.plusDays(3);
    showLevel(JournalLevel.of(kind), () -> in, () -> journalPage.pane().focusPage());
  }

  private void showLevel(JournalLevel level, Supplier<LocalDate> on) {
    showLevel(level, on, this::focusContent);
  }

  private void showLevel(JournalLevel level, Supplier<LocalDate> on, Runnable focus) {
    leaveNote(() -> {
      LocalDate day = on.get();
      journalPage.selectNone();
      setLevel(level);
      go(new Journal(day));
      focus.run();
    });
  }

  /** The next window has the same level. */
  private void setLevel(JournalLevel level) {
    if (journalPage.level() != level) {
      journalPage.setLevel(level);
      window.journalLevelProperty().set(level.word());
    }
  }

  /** What the days one under another ask: a text is written on the page of its day. */
  private DayStream.Owner streamOwner() {
    return new DayStream.Owner() {
      @Override
      public void open(LocalDate day) {
        openDayPage(day);
      }

      @Override
      public void request(LocalDate day, Path file, PageRequest request) {
        switch (request) {
          case PageRequest.Toggle(var box) -> pageActions.toggle(file, box);
          case PageRequest.Follow link -> pageActions.follow(file, link);
          case PageRequest.GoToDay(LocalDate named) -> openDayPage(named);
          case PageRequest.Edit(int offset) -> editNoteOf(day, OptionalInt.of(offset));
          case PageRequest.Write _ -> editNoteOf(day, OptionalInt.empty());
          case PageRequest.Mark _, PageRequest.Fold _ -> {}
        }
      }
    };
  }

  private JournalPage.Periods periodOwner() {
    return new JournalPage.Periods() {
      @Override
      public JournalPage.Note note(NotePeriod kind, LocalDate day, SessionState now) {
        return notebook
            .ofPeriod(kind, day, now)
            .map(of -> noteOf(of, now))
            .orElseGet(JournalPage.Note.None::new);
      }

      @Override
      public Optional<PageContent> draft(NotePeriod kind, LocalDate day, SessionState now) {
        return notebook.draft(kind, day, now);
      }

      @Override
      public void open(JournalLevel level, LocalDate day) {
        showLevel(level, () -> day);
      }

      @Override
      public void showSetting(NotePeriod kind) {
        showPreferences();
        preferences.show(PreferencePath.of("notes", kind.word(), "mode"));
      }
    };
  }

  private JournalPage.Owner journalOwner() {
    return new JournalPage.Owner() {
      @Override
      public void goTo(LocalDate day) {
        goToDay(day);
      }

      @Override
      public void leave(Runnable then) {
        leavePane(then);
      }

      @Override
      public void selected() {
        followHost(journalPage);
      }

      @Override
      public void toggle(EntryInfo entry) {
        toggleLine(entry);
      }

      @Override
      public void showMenu(EntryInfo entry, Node beside) {
        actions.showMenu(entry, beside);
      }

      @Override
      public void showEvent(SystemEvent event, Node beside) {
        otherCalendars.show(event, beside);
      }

      @Override
      public void showReminder(SystemReminder reminder, Node beside) {
        otherCalendars.show(reminder, beside);
      }

      @Override
      public JournalPage.Note note(LocalDate day, SessionState now) {
        return noteOf(day, now);
      }

      @Override
      public boolean countsClosed() {
        return window.closedEntriesProperty().get();
      }

      @Override
      public void choose(JournalLevel level) {
        showLevel(level);
      }

      @Override
      public DayStream.Owner days() {
        return streamOwner();
      }

      @Override
      public JournalPage.Periods periods() {
        return periodOwner();
      }

      @Override
      public void open(UnderNote.Target target) {
        switch (target) {
          case UnderNote.Target.ToDay(LocalDate day, OptionalInt offset) ->
              leaveNote(() -> {
                openDayPage(day);
                if (place.equals(new Journal(day))) {
                  offset.ifPresent(journalPage.pane()::reveal);
                }
              });
          case UnderNote.Target.ToEntry(EntryInfo entry, LocalDate day) ->
              leaveNote(() ->
                  CaptureForm.follow(new SelectedEntry(entry), state.content())
                      .ifPresentOrElse(
                          now -> showOnDay(now.info(), day), Workbench.this::showPage));
          case UnderNote.Target.ToPlace(Path file, Optional<EntryInfo> entry, int offset) -> {
            if (entry.isEmpty() && hasPageInWiki(file)) {
              leaveNote(() -> openNote(file, offset));
            } else {
              Workbench.this.goTo(file, entry);
            }
          }
        }
      }
    };
  }

  /** Marks the task of a line of a day done, or opens it again. */
  private void toggleLine(EntryInfo entry) {
    // The files may have been read again since the line was made.
    EntryInfo now = SelectedEntry.now(entry, state.content());
    // One that has changed its state meanwhile is not changed back.
    if (now.keyword().equals(entry.keyword())) {
      actions.toggle(List.of(now));
    }
  }

  private JournalNote.Owner journalNoteOwner() {
    return new JournalNote.Owner() {
      @Override
      public void leave(Runnable then) {
        leavePane(then);
      }

      @Override
      public Optional<PageContent> draft(LocalDate day, SessionState now) {
        return notebook.draft(day, now);
      }

      @Override
      public void add(LocalDate day, String text, Consumer<Boolean> done) {
        notebook.addLine(day, text, done);
      }

      @Override
      public void askAgain(LocalDate day, String text) {
        notebook.askLine(day, text);
      }

      @Override
      public void openInWiki(PageSubject note) {
        leaveNote(() -> {
          if (hasPageInWiki(note.file())) {
            openNote(note.file(), note.ofEntry().map(Workbench::start).orElse(0));
          } else {
            Workbench.this.goTo(note.file(), note.ofEntry());
          }
        });
      }

      @Override
      public void showSource(PageSubject note) {
        leaveNote(() ->
            state
                .content()
                .outline(note.file())
                .ifPresent(file ->
                    edit(
                        note.ofEntry()
                            .map(entry ->
                                Passage.subtree(new SelectedEntry(entry).among(file.entries())))
                            .orElseGet(() -> Passage.wholeFile(file)),
                        false)));
      }

      @Override
      public void carryOver() {
        carryOverToShownDay();
      }

      @Override
      public void showSetting(PreferencePath key) {
        showPreferences();
        preferences.show(key);
      }
    };
  }

  /** Goes to the Journal on a day from a line of it in the Agenda. */
  private void goToLine(EntryInfo entry, LocalDate day) {
    CaptureForm.follow(new SelectedEntry(entry), state.content())
        .ifPresent(now -> showOnDay(now.info(), day));
  }

  /** What a page with a pane shows for the note of a day. */
  private JournalPage.Note noteOf(LocalDate day, SessionState now) {
    if (!notebook.dailyProperty().get()) {
      return new JournalPage.Note.None();
    }
    return noteOf(notebook.ofDay(day, now).orElseThrow(), now);
  }

  private static JournalPage.Note noteOf(NotebookActions.OfDay of, SessionState now) {
    return switch (of) {
      case NotebookActions.OfDay.There there ->
          new JournalPage.Note.There(
              there
                  .passage()
                  .entry()
                  // As the files have it: the same one each time.
                  .flatMap(entry ->
                      now.content().outline(entry.file().path()).stream()
                          .flatMap(file -> file.entries().stream())
                          .filter(one -> one.entry() == entry.entry())
                          .findFirst())
                  .<PageSubject>map(PageSubject.OfEntry::new)
                  .orElseGet(() -> new PageSubject.OfFile(there.passage().path())));
      case NotebookActions.OfDay.Missing _ -> new JournalPage.Note.Missing();
      case NotebookActions.OfDay.Refused(String reason) -> new JournalPage.Note.Refused(reason);
    };
  }

  PreferencesWindow preferencesWindow() {
    return preferences;
  }

  /** The page of the tab Journal. */
  JournalPage journalView() {
    return journalPage;
  }

  /**
   * Runs Carry Over Open Tasks for the day that the Journal shows, as the menu of its note does. It
   * is for the note of today: on another day this does nothing.
   */
  public void carryOverToShownDay() {
    if (place instanceof Journal(LocalDate day) && day.equals(state.today())
        || place instanceof Editing(Journal(LocalDate edited)) && edited.equals(state.today())) {
      window.commands().get(CommandId.CARRY_OVER_OPEN_TASKS).run();
    }
  }

  /** What can be done with the lines of that page. */
  JournalLines journalLines() {
    return journalLines;
  }

  // The tab Agenda: the calendar of every layout, which has a panel here for the week and the day,
  // and opens a day of the month in place.

  private void openAgenda() {
    if (place instanceof Calendar) {
      focusContent();
      return;
    }
    Period.Kind kind =
        calendarSeen
            ? calendar.kind()
            : Period.Kind.of(state.preferences().calendar().defaultView());
    leaveNote(
        () -> showCalendar(kind, place instanceof Day(LocalDate day) ? day : calendar.date()));
  }

  private static boolean isAgenda(Place page) {
    return page instanceof Calendar;
  }

  private void implementAgenda(Commands commands) {
    agendaPage.panelHeightProperty().bindBidirectional(window.panelHeightProperty());
    calendar.grid().zoomProperty().bindBidirectional(window.hoursZoomProperty());
    calendar.lines().zoomProperty().bindBidirectional(window.linesZoomProperty());
    calendar.grid().zoomProperty().subscribe(this::showZoom);
    calendar.lines().zoomProperty().subscribe(this::showZoom);
    String noHours = messages.text("palette.reason.no-hours");
    commands.on(
        CommandId.ZOOM_IN, () -> hoursInSight().ifPresent(HoursView::zoomIn), hasHours, noHours);
    commands.on(
        CommandId.ZOOM_OUT, () -> hoursInSight().ifPresent(HoursView::zoomOut), hasHours, noHours);
    commands.on(
        CommandId.RESET_ZOOM,
        () -> hoursInSight().ifPresent(HoursView::resetZoom),
        hasHours,
        noHours);
    calendar.month().setOnCloseDay(this::closeBand);
    calendarAndColumn
        .focusWithinProperty()
        .subscribe(focused -> {
          if (focused && shown == calendarPage && isEditorInPane() && wasInEditor) {
            // Once: a question about the text gives the keyboard back to where it was.
            wasInEditor = false;
            leavePane(() -> {});
          }
        });
  }

  /** The hours that the page shows: those of the calendar, or of the day of the Journal. */
  private Optional<HoursView> hoursInSight() {
    return inJournal.get()
        ? Optional.of(journalPage.hours())
            .filter(hours -> hours.onProperty().get() && journalPage.hasScheduleProperty().get())
            .map(DayHours::grid)
        : inCalendar.get() ? calendar.hours() : Optional.empty();
  }

  private void showHasHours() {
    hasHours.set(hoursInSight().isPresent());
    showZoom();
  }

  /** The zoom has its buttons in the line under the page, which only a window with tabs has. */
  private void showZoom() {
    window.showZoom(
        hasHours.get() && window.hasTabs().get()
            ? hoursInSight().stream().mapToDouble(view -> view.zoomProperty().get()).findFirst()
            : OptionalDouble.empty());
  }

  /**
   * Shows the calendar, as the layout has it.
   *
   * @param editor what is in the place of the text of the panel
   */
  private void showAgenda(Optional<Node> editor) {
    boolean tabs = window.hasTabs().get();
    lastPage = new Calendar();
    calendarSeen = true;
    keepCalendarInFrame();
    Period.Kind kind = calendar.kind();
    boolean panel = tabs && (kind == Period.Kind.DAY || kind == Period.Kind.WEEK);
    calendar.setByLines(
        switch (state.preferences().calendar().week().style()) {
          case LAYOUT -> tabs;
          case COLUMNS -> false;
          case LINES -> true;
        });
    // The title over a week names all of it, also if only one of its days is shown.
    boolean lone = state.preferences().calendar().hiddenInWeek().size() == 6;
    calendar.grid().dayNamedAboveProperty().set(tabs && !(kind == Period.Kind.WEEK && lone));
    calendar.month().daysJoinedProperty().set(tabs);
    calendar.month().setOnOpenDay(tabs ? this::openBand : null);
    calendar.show(filter, state, window.closedEntriesProperty().get());
    showColumn();
    followCalendar();
    if (panel) {
      agendaPage.showPanel(filter, state, editor);
    } else {
      agendaPage.hidePanel();
    }
    if (band != null) {
      if (tabs && kind == Period.Kind.MONTH && calendar.first().equals(bandMonth)) {
        showBand();
      } else {
        closeBand();
      }
    }
    show(filtered(calendar.title(state.today())), command(kind), calendarPage);
    shortenTitle();
  }

  private void shortenTitle() {
    LocalDate today = state.today();
    window.shortenTitle(
        calendar.shorterTitles(today).stream().map(this::filtered).toList(),
        calendar.kind() == Period.Kind.DAY && calendar.first().equals(today));
  }

  /** Something else is selected in the calendar, which may not be in sight. */
  private void followAgenda() {
    if (shown == calendarPage && state.phase() instanceof Ready) {
      agendaPage.follow();
      showLine();
    }
    updateSelected();
  }

  private AgendaPage.Owner agendaOwner() {
    return new AgendaPage.Owner() {
      @Override
      public JournalPage.Note note(LocalDate day, SessionState now) {
        return noteOf(day, now);
      }

      @Override
      public void createNote(LocalDate day) {
        notebook.createDay(
            day,
            () -> {
              if (place instanceof Calendar
                  && shownHost().isPresent()
                  && calendar.date().equals(day)
                  && calendar.selectedRows().isEmpty()) {
                agendaPage.follow();
                editPage(OptionalInt.empty());
              }
            });
      }

      @Override
      public void check(PageRow.BoxPlace box) {
        agendaPage.file().ifPresent(path -> pageActions.toggle(path, box));
      }

      @Override
      public void toggle(EntryInfo entry) {
        toggleLine(entry);
      }

      @Override
      public void goTo(EntryInfo entry, LocalDate day) {
        goToLine(entry, day);
      }

      @Override
      public void showEvent(SystemEvent event, Node beside) {
        otherCalendars.show(event, beside);
      }

      @Override
      public void showReminder(SystemReminder reminder, Node beside) {
        otherCalendars.show(reminder, beside);
      }

      @Override
      public void openWiki(List<LinkedFrom.Row> pages) {
        Optional<LinkedFrom.Row> note =
            pages.stream().filter(page -> isNote(page.file())).findFirst();
        leaveNote(() ->
            note.ifPresentOrElse(
                page -> openNote(page.file(), page.entry().map(Workbench::start).orElse(0)),
                () -> goAndFocus(new Wiki(agendaPage.file().filter(Workbench.this::isNote)))));
      }
    };
  }

  /** Opens a day of the month in place, in that of the one that is open. */
  private void openBand(LocalDate day) {
    if (band != null) {
      band.cancel();
    }
    DayBand[] made = new DayBand[1];
    band =
        new DayBand(
            day,
            background,
            messages,
            links.workspace(),
            () -> LocalDateTime.now(session.clock()),
            journalPage,
            bandPaneOwner(() -> made[0]),
            bandOwner());
    made[0] = band;
    bandMonth = calendar.first();
    showBand();
  }

  /** The day opens once its content is there, so that its height does not jump. */
  private void showBand() {
    DayBand wanted = band;
    band.show(
        filter,
        state,
        () -> {
          if (band == wanted) {
            calendar.month().openDay(wanted.day(), wanted.node());
            showLine();
          }
        });
  }

  private void closeBand() {
    if (band != null) {
      band.cancel();
      band = null;
    }
    calendar.month().closeDay();
    showLine();
  }

  /** The file of the note that is shown in the day of the month that is open. */
  private Optional<Path> fileOfBand() {
    return shown == calendarPage && band != null
        ? band.pane().shownProperty().get().map(PageSubject::file)
        : Optional.empty();
  }

  private DayBand.Owner bandOwner() {
    return new DayBand.Owner() {
      @Override
      public void close() {
        closeBand();
        calendar.requestFocus();
      }

      @Override
      public void goTo(EntryInfo entry, LocalDate day) {
        goToLine(entry, day);
      }

      @Override
      public void toggle(EntryInfo entry) {
        toggleLine(entry);
      }

      @Override
      public void showEvent(SystemEvent event, Node beside) {
        otherCalendars.show(event, beside);
      }

      @Override
      public void showReminder(SystemReminder reminder, Node beside) {
        otherCalendars.show(reminder, beside);
      }

      @Override
      public JournalPage.Note note(LocalDate day, SessionState now) {
        return noteOf(day, now);
      }

      @Override
      public void createNote(LocalDate day) {
        notebook.createDay(
            day,
            () -> {
              if (place instanceof Calendar && calendar.kind() == Period.Kind.MONTH) {
                editNoteOf(day, OptionalInt.empty());
              }
            });
      }
    };
  }

  /** What the note in the band of a day asks: boxes are checked there, the text is not edited. */
  private PagePane.Owner bandPaneOwner(Supplier<DayBand> of) {
    PagePane.Owner common = paneOwner();
    return new PagePane.Owner() {
      @Override
      public void request(PageRequest request) {
        DayBand asking = of.get();
        Optional<Path> path = asking.pane().asked().map(PageSubject::file);
        switch (request) {
          case PageRequest.Toggle(var box) -> path.ifPresent(at -> pageActions.toggle(at, box));
          case PageRequest.Follow link -> path.ifPresent(at -> pageActions.follow(at, link));
          case PageRequest.GoToDay(LocalDate day) -> openDayPage(day);
          case PageRequest.Edit(int offset) -> editNoteOf(asking.day(), OptionalInt.of(offset));
          case PageRequest.Write _ -> editNoteOf(asking.day(), OptionalInt.empty());
          // The marks of headings are those of the Journal.
          case PageRequest.Mark _, PageRequest.Fold _ -> {}
        }
      }

      @Override
      public void open(Path path, Optional<EntryInfo> entry) {
        common.open(path, entry);
      }

      @Override
      public void openLinked(Path path, Optional<EntryInfo> entry) {
        common.openLinked(path, entry);
      }

      @Override
      public Optional<Backlinks> backlinks(WorkspaceContent content) {
        return common.backlinks(content);
      }
    };
  }

  /** Goes to the Journal on a day, with its note in the editor. */
  private void editNoteOf(LocalDate day, OptionalInt at) {
    openDayPage(day);
    if (place.equals(new Journal(day))) {
      editPage(at);
    }
  }

  /** The page of the tab Agenda, which is that of the calendar in every layout. */
  AgendaPage agendaView() {
    return agendaPage;
  }

  /** The day of the month that is open in place. */
  Optional<DayBand> openedBand() {
    return Optional.ofNullable(band);
  }

  // The tab Wiki.

  private void openWiki() {
    if (panePlace().filter(Wiki.class::isInstance).isPresent()) {
      focusContent();
      return;
    }
    Optional<Path> outlineOf =
        place instanceof File(Path path) && isNote(path) ? Optional.of(path) : Optional.empty();
    leaveNote(() ->
        goAndFocus(
            new Wiki(
                outlineOf
                    .or(wikiPage::last)
                    .or(() ->
                        window.placesProperty().get().recent().stream()
                            .map(KeptPlaces.Place::file)
                            .filter(
                                path -> isNote(path) && state.content().files().containsKey(path))
                            .findFirst()))));
  }

  private boolean isWiki(Place page) {
    return page instanceof Wiki
        || page instanceof Links
        || page instanceof Changes
        || page instanceof File(Path path) && isNote(path);
  }

  /** Whether a file is read in the Wiki: a note, in a window with tabs. */
  private boolean hasPageInWiki(Path path) {
    return window.hasTabs().get() && isNote(path);
  }

  /** Returns the place where a file is read. */
  private Place pageOf(Path path) {
    return hasPageInWiki(path) ? new Wiki(Optional.of(path)) : new File(path);
  }

  /**
   * Shows the page of a note from a place in its text on. What is typed must have been left.
   *
   * @param offset where in the file
   */
  private void openNote(Path path, int offset) {
    Place page = new Wiki(Optional.of(path));
    go(page);
    if (place.equals(page)) {
      wikiPage.pane().reveal(offset);
    }
    focusContent();
  }

  /** Opens the text of a note on its page, which is there again when the text is closed. */
  private void editNote(Path path, OptionalInt offset) {
    leaveNote(() -> {
      Place page = new Wiki(Optional.of(path));
      go(page);
      if (place.equals(page)) {
        editPage(offset);
      }
    });
  }

  /** The keyboard stays in the column: the user may go on to the next note. */
  private void chooseInWiki(SidebarItem.Key key) {
    switch (key) {
      case SidebarItem.Note(Path path) -> go(new Wiki(Optional.of(filing.now(path))));
      case SidebarItem.Pinned(KeptPlaces.Place kept) ->
          go(new Wiki(Optional.of(filing.now(kept.file()))));
      case SidebarItem.Recent(KeptPlaces.Place kept) ->
          go(new Wiki(Optional.of(filing.now(kept.file()))));
      default -> choose(key);
    }
  }

  private void stepInWiki(int pages) {
    leaveNote(() ->
        wikiPage
            .step(pages)
            .ifPresent(path -> {
              go(new Wiki(Optional.of(path)));
              wikiPage.restore();
            }));
  }

  /**
   * @param editor what is in the place of the page
   */
  private void showWiki(Optional<Path> note, Optional<Node> editor) {
    Optional<Path> there = note.filter(state.content().files()::containsKey);
    if (editor.isEmpty() && !there.equals(note)) {
      place = new Wiki(Optional.empty());
      window.banners().show(refusal(messages.text("palette.gone.file")));
    }
    if (startsWithLast()) {
      there.ifPresent(
          path -> window.shownProperty().set(Optional.of(new WindowState.ShownFile(path))));
    }
    wikiPage.show(editor.isPresent() ? note : there, state, editor);
    show("", null, wikiPage);
  }

  /** The outline of a note becomes its page in a window that gets tabs. */
  private Place inWiki(Place page) {
    return switch (page) {
      case File(Path path) -> pageOf(path);
      case Editing(Place before) -> new Editing(inWiki(before));
      default -> page;
    };
  }

  /** The page of the tab Wiki. */
  WikiPage wikiView() {
    return wikiPage;
  }

  /** Whether a file is in one of the folders of the notes. */
  private boolean isNote(Path path) {
    return Notes.folders(state.content().roots(), state.preferences().notes()).stream()
        .anyMatch(path::startsWith);
  }

  // --- The entries beside the calendar ---------------------------------------

  private void implementColumn(Commands commands) {
    BooleanProperty wanted = window.entriesColumnProperty();
    Runnable toggle =
        () -> {
          wanted.set(!wanted.get());
          if (!wanted.get() && inColumn) {
            // Before it is hidden: the keyboard would be nowhere.
            calendar.requestFocus();
          }
          showPage();
          if (wanted.get()) {
            column.page().list().requestFocus();
          }
        };
    commands.on(
        CommandId.TOGGLE_ENTRIES_COLUMN,
        toggle,
        besideColumn,
        messages.text("palette.reason.no-column"));
    commands.refuseWhile(
        CommandId.TOGGLE_ENTRIES_COLUMN,
        columnStays,
        messages.text("palette.reason.column-always"));
    commands.checkedWhile(CommandId.TOGGLE_ENTRIES_COLUMN, wanted.or(columnAlways));
    column
        .node()
        .focusWithinProperty()
        .subscribe(focused -> {
          if (focused) {
            goInColumn(true);
          }
        });
    calendar
        .node()
        .focusWithinProperty()
        .subscribe(focused -> {
          if (focused) {
            goInColumn(false);
          }
        });
  }

  /** The user goes from the calendar to the column beside it, or back. */
  private void goInColumn(boolean value) {
    if (inColumn != value) {
      inColumn = value;
      updateSelected();
    }
  }

  /** Whether the column is wanted, by the user or by the layout, in a window that has room. */
  private boolean wantsColumn() {
    return window.arrangementProperty().get().frame() != Arrangement.Frame.STRIP
        && (columnAlways.get() || window.entriesColumnProperty().get());
  }

  /** Shows the column, or hides it, where the calendar has it; the year and the list do not. */
  private void showColumn() {
    boolean visible = wantsColumn() && hasPlacesForEntries();
    calendarAndColumn.setColumnShown(visible);
    if (visible) {
      column.show(filter, state);
    } else {
      goInColumn(false);
    }
  }

  /**
   * The window is arranged in another way. The page is shown again after that, with the rest of the
   * new preferences.
   */
  private void arranged(Arrangement before, Arrangement now) {
    fitPages(now);
    if (before.head() != now.head()) {
      place = inWiki(place);
      arrangeSearch();
      sidebarActions.namesChanged();
      backlinks.namesChanged();
      dayNote.namesChanged();
      calendarNote.namesChanged();
    }
    if (!wantsColumn() && column.node().isFocusWithin()) {
      // Before it is hidden, as when the user hides it: the keyboard would be nowhere.
      calendar.requestFocus();
    }
    if (now.opening() == Arrangement.Opening.TODAY_BY_DAY && before.opening() != now.opening()) {
      startPlanning();
    }
  }

  /** Goes to the calendar, on the date that is shown, unless entries can be dropped already. */
  private void startPlanning() {
    if (reading) {
      begun = false;
      return;
    }
    Place page = place instanceof Editing(Place under) ? under : place;
    boolean kept = page instanceof Calendar && hasPlacesForEntries();
    if (kept && page == place) {
      return;
    }
    Period.Kind kind = kept ? calendar.kind() : Period.Kind.DAY;
    LocalDate date =
        switch (page) {
          case Calendar _ -> calendar.date();
          case Day(LocalDate day) -> day;
          case DayNote(LocalDate day) -> day;
          case PanePlace pane -> pane.date(this).orElse(state.today());
          default -> state.today();
        };
    leaveNote(() -> showCalendar(kind, date));
  }

  /** With tabs the note of a day is named in words; the other layouts have its title. */
  private PlaceNames names(WorkspaceContent content) {
    return window.hasTabs().get()
        ? PlaceNames.ofDays(content, state.preferences().notes(), state.today(), messages)
        : PlaceNames.titles(content);
  }

  private void showCalendar(Period.Kind kind, LocalDate date) {
    calendar.go(kind, date);
    goAndFocus(new Calendar());
  }

  /** What the editor has side by side is one above the other in a strip. */
  private void fitPages(Arrangement arrangement) {
    for (OrgEditor editor : List.of(notes.editor(), notes.past().reader())) {
      editor.setNarrow(arrangement.frame() == Arrangement.Frame.STRIP);
      // With tabs it is in a pane, which may be narrow in a wide window.
      editor.setFitting(arrangement.head() == Arrangement.Head.TABS);
    }
  }

  /** A window that is too narrow for several days has the first one that matters: the same date. */
  private void keepCalendarInFrame() {
    if (window.arrangementProperty().get().frame() == Arrangement.Frame.STRIP
        && !fitsInStrip(calendar.kind())) {
      calendar.go(Period.Kind.DAY, calendar.date());
    }
  }

  private static boolean fitsInStrip(Period.Kind kind) {
    return switch (kind) {
      case DAY, LIST -> true;
      case THREE_DAYS, WEEK, MONTH, YEAR -> false;
    };
  }

  /** Whether entries can be dropped on what the calendar shows. */
  private boolean hasPlacesForEntries() {
    return switch (calendar.kind()) {
      case DAY, THREE_DAYS, WEEK, MONTH -> true;
      case YEAR, LIST -> false;
    };
  }

  /** Whether the commands are for what is selected in the calendar itself. */
  private boolean isOnCalendar() {
    return shown == calendarPage && !inColumn;
  }

  /** The note of the day that the user is on, and those of the periods that the view is about. */
  private DayNotePane.Wanted notesInCalendar() {
    LocalDate date = calendar.date();
    Optional<LocalDate> day = Optional.of(date);
    return switch (calendar.kind()) {
      case DAY -> new DayNotePane.Wanted(day, List.of(NotePeriod.values()), date);
      case THREE_DAYS, WEEK, LIST -> new DayNotePane.Wanted(day, List.of(NotePeriod.WEEK), date);
      // The user may be on one of the days around the month.
      case MONTH -> new DayNotePane.Wanted(day, List.of(NotePeriod.MONTH), calendar.first());
      // A year is for finding a day, not for being on it.
      case YEAR ->
          new DayNotePane.Wanted(Optional.empty(), List.of(NotePeriod.YEAR), calendar.first());
    };
  }

  private void implementDayNote(Commands commands) {
    commands.presentWhile(CommandId.SHOW_DAY_NOTE, notebook.dailyProperty());
    commands.on(
        CommandId.SHOW_DAY_NOTE,
        () -> {
          if (place instanceof DayNote) {
            focusContent();
          } else if (window.hasTabs().get()) {
            openDayPage(panePlace().flatMap(pane -> pane.date(this)).orElseGet(calendar::date));
          } else {
            leaveNote(() ->
                goAndFocus(
                    new DayNote(place instanceof Day(LocalDate day) ? day : calendar.date())));
          }
        },
        ready,
        messages.text("palette.reason.no-folder"));
    notes
        .editor()
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            wasInEditor = true;
            goInDayNote(true);
          }
        });
    // The bar and the versions of the past stand where the text does.
    notes
        .past()
        .node()
        .focusWithinProperty()
        .subscribe(focused -> {
          if (focused && notes.past().isShowing()) {
            goInDayNote(true);
          }
        });
    notes.past().pastProperty().subscribe(_ -> updateSelected());
    dayPage
        .agenda()
        .list()
        .focusWithinProperty()
        .subscribe(focused -> {
          if (focused) {
            goInDayNote(false);
          }
        });
  }

  /** The user goes from the note of a day to the agenda beside it, or back. */
  private void goInDayNote(boolean inNote) {
    if (shown != dayPage.node() || inNote == inDayNote) {
      return;
    }
    inDayNote = inNote;
    if (!inNote) {
      // The entries of the agenda may be in the note: a change of one must not meet unsaved text.
      notes.leaveWindow();
    }
    followSide();
  }

  private void followSide() {
    editing.set(isInText());
    updateSelected();
  }

  /** Whether the commands are for the text of a note, and not for a list. */
  private boolean isInText() {
    return shown == notes.node()
        || shown == dayPage.node() && inDayNote && notes.isOpen()
        || isEditorInPane();
  }

  /** Shows the page of the note of a day, which creates nothing by itself. */
  private void openDayPage(LocalDate day) {
    if (window.hasTabs().get()) {
      leaveNote(() -> {
        journalPage.selectNone();
        setLevel(JournalLevel.DAY);
        go(new Journal(day));
        journalPage.pane().focusPage();
      });
    } else if (place.equals(new DayNote(day))) {
      focusContent();
    } else {
      goAndFocus(new DayNote(day));
    }
  }

  /** The command for some days says how many they are. */
  private void nameDays(int count) {
    window
        .commands()
        .rename(
            CommandId.SHOW_THREE_DAYS,
            count == CalendarPreferences.DEFAULTS.daysCount()
                ? messages.text("command.show-three-days")
                : messages.text("calendar.show-days", count));
  }

  private static CommandId command(Period.Kind kind) {
    return switch (kind) {
      case DAY -> CommandId.SHOW_DAY;
      case THREE_DAYS -> CommandId.SHOW_THREE_DAYS;
      case WEEK -> CommandId.SHOW_WEEK;
      case MONTH -> CommandId.SHOW_MONTH;
      case YEAR -> CommandId.SHOW_YEAR;
      case LIST -> CommandId.SHOW_LIST;
    };
  }

  /** Goes to a day in the calendar or on the page of notes if it is shown, else to its list. */
  private void goToDay(LocalDate day) {
    if (isAmongDays()) {
      journalPage.scrollTo(day);
      month.goTo(day);
    } else if (place.equals(new DayNote(day)) || place.equals(new Journal(day))) {
      month.goTo(day);
    } else {
      leaveNote(() -> showDay(day));
    }
  }

  private void showDay(LocalDate day) {
    if (place instanceof Calendar) {
      calendar.go(calendar.kind(), day);
      go(place);
    } else {
      month.goTo(day);
      go(place instanceof DayNote ? new DayNote(day) : new Day(day));
    }
  }

  private void implementDayPicker(Commands commands) {
    commands.on(
        CommandId.GO_TO_DATE,
        () ->
            dayPicker.open(
                dayInSight(),
                inJournal.get() ? Optional.of(journalPage.monthButton()) : Optional.empty(),
                true),
        ready,
        messages.text("palette.reason.no-folder"));
    commands.on(
        CommandId.SHOW_SMALL_MONTH,
        () -> dayPicker.open(dayInSight(), Optional.of(journalPage.monthButton()), false),
        inJournal,
        messages.text("palette.reason.no-journal"));
    for (CommandId id : List.of(CommandId.GO_TO_DATE, CommandId.SHOW_SMALL_MONTH)) {
      commands.refuseWhile(
          id, window.sheets().openProperty(), messages.text("palette.reason.sheet"));
    }
  }

  /** The day that the page is about, or else the one that the calendar is on. */
  private LocalDate dayInSight() {
    return switch (place) {
      case Day(LocalDate day) -> day;
      case DayNote(LocalDate day) -> day;
      default -> panePlace().flatMap(page -> page.date(this)).orElseGet(calendar::date);
    };
  }

  /** The small month over the window, once its days are marked. */
  Optional<MonthPopover> smallMonth() {
    return dayPicker.shown();
  }

  private void step(int periods) {
    if (place instanceof Day(LocalDate day)) {
      goToDay(day.plusDays(periods));
    } else if (place instanceof DayNote(LocalDate day)) {
      goToDay(day.plusDays(periods));
    } else if (panePlace().isPresent()) {
      panePlace().get().step(this, periods);
    } else {
      calendar.step(periods);
      go(place);
    }
  }

  private void goAndFocus(Place wanted) {
    leaveNote(() -> {
      go(wanted);
      focusContent();
    });
  }

  /** The month of the sidebar and the next window have the date of the calendar. */
  private void followCalendar() {
    month.goTo(calendar.date());
    month.setCurrent(calendar.date());
    // The panel under the calendar has the note of the day, and so has a day of the month that is
    // opened.
    boolean above =
        !window.hasTabs().get()
            || switch (calendar.kind()) {
              case DAY, WEEK, MONTH -> false;
              case THREE_DAYS, YEAR, LIST -> true;
            };
    if (above && state.preferences().calendar().noteLine()) {
      calendarNote.show(notesInCalendar(), state);
    } else {
      calendarNote.show(Optional.empty(), state);
    }
    window
        .shownProperty()
        .set(
            Optional.of(
                new WindowState.ShownCalendar(calendar.kind(), calendar.date(), state.today())));
  }

  /** Shows the file of an entry, with the entry selected. */
  void goTo(EntryInfo entry) {
    recentEntries.opened(entry);
    if (hasPageInWiki(entry.file().path())) {
      openNote(entry.file().path(), start(entry));
      return;
    }
    go(new File(entry.file().path()));
    outline.goTo(entry.entry().span().start());
    focusContent();
  }

  /**
   * Goes to a file or an entry that the palette has found. What is typed is saved first, and the
   * file may have changed since.
   *
   * @param openFile what is done with a file
   */
  private void goToName(WorkspaceNames.Named wanted, Consumer<Path> openFile) {
    leaveNote(() -> {
      if (wanted.entry().isPresent()) {
        EntryInfo entry = wanted.entry().get();
        CaptureForm.follow(new SelectedEntry(entry), state.content())
            .ifPresentOrElse(now -> goTo(now.info()), () -> look(entry));
      } else if (state.content().files().containsKey(wanted.file())) {
        openFile.accept(wanted.file());
      } else {
        showPage();
        refuse(messages.text("palette.gone.file"));
      }
    });
  }

  /**
   * Makes what finds the files and the entries for the palette.
   *
   * @param openFile what Enter does with a file
   */
  private PaletteNames paletteNames(
      Background background, Session session, WorkspaceNames names, Consumer<Path> openFile) {
    return new PaletteNames(
        background,
        messages,
        session.stateProperty()::get,
        // The sidebar may have more of them.
        () ->
            window.placesProperty().get().recent().stream()
                .limit(KeptPlaces.REMEMBERED)
                .map(KeptPlaces.Place::file)
                .toList(),
        recentEntries,
        names,
        wanted -> goToName(wanted, openFile));
  }

  /** An entry whose text has changed too is looked for by its place, as the lists do. */
  private void look(EntryInfo entry) {
    WorkspaceContent content = state.content();
    List<FileOutline> now = content.outline(entry.file().path()).stream().toList();
    looking.submit(
        () -> EntryMatches.between(List.of(entry), now).now(entry),
        found ->
            found
                .flatMap(one -> CaptureForm.follow(new SelectedEntry(one), state.content()))
                .ifPresentOrElse(
                    one -> goTo(one.info()),
                    () -> {
                      showPage();
                      refuse(messages.text("palette.gone.entry"));
                    }),
        failure -> LOG.error("An entry could not be looked for: {0}", LogValue.type(failure)));
  }

  /** Brings entries that have moved in their file into sight, if that is the file shown. */
  private void follow(Path file, List<Integer> offsets) {
    if (shown == outline.node() && place instanceof File(Path path) && path.equals(file)) {
      outline.reveal(offsets);
    }
  }

  /** What the user asks for in the lists and in the calendar. */
  private void handle(RowIntent intent) {
    if (intent instanceof RowIntent.Open(EntryRow row)) {
      if (ready.get()) {
        open(row.entry());
      }
    } else if (intent instanceof RowIntent.ShowEvent(SystemEvent event)) {
      otherCalendars.show(event, intentSource());
    } else if (intent instanceof RowIntent.ShowReminder(SystemReminder reminder)) {
      otherCalendars.show(reminder, intentSource());
    } else if (intent instanceof RowIntent.ShowMenu(EntryRow row) && isOnCalendar()) {
      actions.showMenu(row.entry(), calendar.selectedNode());
    } else {
      actions.handle(intent, shownList());
    }
  }

  /** What the intent that is handled comes from. */
  private Node intentSource() {
    return isOnCalendar()
        ? calendar.selectedNode()
        : shownList().intentSource().orElse(shownList());
  }

  /** Only a list has a choice: in an outline and in a calendar, an entry opens in the editor. */
  private void open(EntryInfo entry) {
    OpenIn place =
        shown == outline.node() || listInSight().isEmpty()
            ? OpenIn.EDITOR
            : state.preferences().lists().openIn();
    switch (place) {
      case EDITOR -> {
        if (actions.available().get()) {
          editEntry(entry);
        }
      }
      case OUTLINE ->
          actions.whenSettled(
              entry,
              settled ->
                  CaptureForm.follow(settled, state.content()).ifPresent(now -> goTo(now.info())));
      case INSPECTOR -> {
        if (!actions.inspector().isInSight()) {
          window.commands().get(CommandId.TOGGLE_INSPECTOR).run();
        }
      }
    }
  }

  /**
   * The events or the reminders of other calendars have changed: they are drawn where they are
   * seen.
   */
  private void showEvents() {
    if (!(state.phase() instanceof Ready)) {
      return;
    }
    if (shown == listPage) {
      list.showEvents();
    } else if (shown == calendarPage) {
      calendar.showEvents();
      agendaPage.showEvents();
      if (band != null) {
        band.showEvents();
      }
      if (column.node().isVisible()) {
        column.page().showEvents();
      }
    } else if (shown == dayPage.node()) {
      dayPage.agenda().showEvents();
    } else if (shown == systemReminders.node()) {
      systemReminders.refresh();
    } else {
      shownHost().ifPresent(PaneHost::showEvents);
    }
  }

  /** Goes to a place that has to do with a link; the note of a day is on the page of its day. */
  private void goToPlace(Path file, Optional<EntryInfo> entry) {
    links
        .workspace()
        .days(state.content())
        .ofPlace(file, entry)
        .ifPresentOrElse(this::openDayPage, () -> goTo(file, entry));
  }

  /** Shows the entry or the file that has a link. What is typed is saved first. */
  private void goTo(Path file, Optional<EntryInfo> holder) {
    leaveNote(() ->
        holder
            .flatMap(entry -> CaptureForm.follow(new SelectedEntry(entry), state.content()))
            .ifPresentOrElse(
                entry -> goTo(entry.info()),
                () -> {
                  go(pageOf(file));
                  focusContent();
                }));
  }

  /** Shows an entry of today that was chosen outside the window. What is typed is saved first. */
  private void goToLine(EntryInfo entry) {
    leaveNote(() ->
        CaptureForm.follow(new SelectedEntry(entry), state.content())
            .ifPresent(now -> goTo(now.info())));
  }

  private NotebookActions.Opener noteOpener() {
    return new NotebookActions.Opener() {
      @Override
      public void open(Path file) {
        if (hasPageInWiki(file) && state.content().outline(file).isPresent()) {
          editNote(file, OptionalInt.empty());
        } else {
          openWhole(file);
        }
      }

      @Override
      public void open(EntryInfo entry) {
        leaveNote(() ->
            CaptureForm.follow(new SelectedEntry(entry), state.content())
                .ifPresentOrElse(now -> edit(Passage.subtree(now)), Workbench.this::showPage));
      }

      @Override
      public void openPage(LocalDate day) {
        openDayPage(day);
      }

      @Override
      public void openPeriod(NotePeriod period, LocalDate day) {
        openPeriodNote(period, day);
      }

      @Override
      public void addToDay() {
        if (shown != journalPage || journalPage.level().period().isPresent()) {
          // No day is in sight, or several.
          notebook.addToDay(state.today());
        } else if (!journalNote.startEntry()) {
          notebook.addToDay(dayInSight());
        }
      }
    };
  }

  /** Opens a note as it is read in the Wiki, or its text in a window without tabs. */
  private void openText(Path file) {
    if (hasPageInWiki(file)) {
      goAndFocus(pageOf(file));
    } else {
      openWhole(file);
    }
  }

  /** Opens a note over the page in sight, which is there again when the note is closed. */
  private void openWhole(Path file) {
    leaveNote(() ->
        state
            .content()
            .outline(file)
            .map(Passage::wholeFile)
            .ifPresentOrElse(
                this::edit,
                () -> {
                  showPage();
                  notebook.tellNotRead(file);
                }));
  }

  private void refuse(String text) {
    window.banners().show(refusal(text));
  }

  private static Banner refusal(String text) {
    var subject = new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), text);
    return new Banner(Banner.Tone.REFUSAL, subject, text, "", List.of());
  }

  /** The notes and the notes of days. */
  NotebookActions notebook() {
    return notebook;
  }

  /** What finds the files and the entries of the palette. */
  PaletteNames paletteNames() {
    return paletteNames;
  }

  /** The note of the day that is shown. */
  DayNotePane dayNote() {
    return dayNote;
  }

  /** The page of the note of a day. */
  DayNotePage dayPage() {
    return dayPage;
  }

  /** The note of the day that the user is on in the calendar. */
  DayNotePane calendarNote() {
    return calendarNote;
  }

  private void listLinks() {
    backlinks.show(selected.get(), file.get(), shown == linkMap.node());
  }

  // --- The note editor -------------------------------------------------------

  /**
   * Links the text that is edited to a note. For an entry that is selected elsewhere, its text is
   * opened first, and the link goes to the end of it: the user sees it there, and saves it.
   */
  private void linkToNote() {
    if (editing.get()) {
      notes.editor().insertLink(notebook::link);
      return;
    }
    actions.whenSettled(
        selected.get().getFirst(),
        entry ->
            CaptureForm.follow(entry, state.content())
                .map(Passage::section)
                .ifPresent(section -> {
                  edit(section);
                  notes.editor().moveTo(notes.editor().text().length());
                  notes.editor().insertLink(notebook::link);
                }));
  }

  private void implementEditor(Commands commands) {
    implementHistory(commands);
    commands.on(
        CommandId.LINK_TO_NOTE,
        this::linkToNote,
        actions
            .available()
            .and(ready)
            .and(
                Bindings.createBooleanBinding(
                    () -> editing.get() ? notes.editor().isWritable() : selected.get().size() == 1,
                    selected,
                    editing)),
        messages.text("palette.reason.no-entry"));
    commands.on(
        CommandId.OPEN_IN_EDITOR,
        () -> {
          if (shownHost().isPresent() && !inColumn) {
            if (shown == journalPage) {
              journalPage.openSelected();
            }
            editPage(OptionalInt.empty());
          } else if (selected.get().isEmpty()) {
            state
                .content()
                .outline(((File) place).path())
                .map(Passage::wholeFile)
                .ifPresent(this::edit);
          } else {
            editEntry(selected.get().getFirst());
          }
        },
        actions
            .available()
            .and(ready)
            .and(editing.not())
            .and(
                Bindings.createBooleanBinding(
                    () ->
                        selected.get().size() == 1
                            || selected.get().isEmpty() && (outlined.get() || onNotePage.get()),
                    selected,
                    outlined,
                    onNotePage)),
        messages.text("palette.reason.no-entry"));
    actions
        .inspector()
        .setOnOpenSource(entry ->
            CaptureForm.follow(entry, state.content()).map(Passage::section).ifPresent(this::edit));
    window
        .stage()
        .setOnCloseRequest(request -> {
          if (notes.isUnsaved() || clocks.asksAtQuit()) {
            request.consume();
            closeWindow();
          }
        });
    commands.on(CommandId.CLOSE_WINDOW, this::closeWindow);
  }

  // The versions of a note.

  /** Those that the bar of time has. Not for the JavaFX thread. */
  private VersionSource versions(Path note, HistoryPreferences preferences) throws GitException {
    return versions(note, Timeline.Untouched.MARKS, preferences);
  }

  /** With every version that has a name, also those that did not touch the note. */
  private VersionSource namedVersions(Path note, HistoryPreferences preferences)
      throws GitException {
    return versions(note, Timeline.Untouched.ALL_NAMED, preferences);
  }

  private VersionSource versions(
      Path note, Timeline.Untouched untouched, HistoryPreferences preferences) throws GitException {
    HistoryAccess access =
        session.history().orElseThrow(() -> new GitException(GitException.Kind.INTERRUPTED));
    return TimelineSource.of(note, access, untouched, preferences, session.clock());
  }

  private void implementHistory(Commands commands) {
    commands.on(
        CommandId.SHOW_HISTORY,
        this::showHistory,
        ready
            .and(window.sheets().openProperty().not())
            .and(Bindings.createBooleanBinding(() -> file.get().isPresent(), file)),
        messages.text("palette.reason.no-file"));
    commands.on(
        CommandId.SHOW_CHANGES_SINCE,
        () -> notes.marks().showSince(file.get().orElseThrow()),
        ready
            .and(window.sheets().openProperty().not())
            .and(Bindings.createBooleanBinding(() -> file.get().isPresent(), file)),
        messages.text("palette.reason.no-file"));
    Map.of(CommandId.NEXT_CHANGE, 1, CommandId.PREVIOUS_CHANGE, -1)
        .forEach((id, by) ->
            commands.on(
                id,
                () -> notes.marks().step(by),
                notes.marks().stepsProperty().and(window.sheets().openProperty().not()),
                messages.text("palette.reason.no-marked-change")));
    commands.on(
        CommandId.SHOW_DELETED_NOTES,
        () -> showDeleted(Optional.empty()),
        ready.and(window.sheets().openProperty().not()),
        messages.text("palette.reason.no-folder"));
    pastResults.setOnOpen(this::openPast);
    onFoundPage.subscribe(shown -> {
      if (!shown) {
        foundPage.leave();
      }
    });
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            foundPage.leave();
          }
        });
  }

  /** What git is asked about; empty while no folder is open. */
  private Optional<PastFolder> pastFolder(SessionState of) {
    return of.phase() instanceof Ready
        ? session.history().map(access -> PastFolder.of(access, of))
        : Optional.empty();
  }

  /** Opens a version that the search has found, or the sheet of deleted notes if it is of one. */
  private void openPast(PastTarget target) {
    switch (target) {
      case PastTarget.InNote found ->
          notes.past().open(found.file(), found.version(), found.sight(), new Against.Before());
      case PastTarget.Gone gone -> {
        if (actions.available().get()) {
          showDeleted(Optional.of(gone));
        }
      }
    }
  }

  /**
   * Shows the notes that were deleted, one of which may be made again; it is opened then.
   *
   * @param found what to show first
   */
  private void showDeleted(Optional<PastTarget.Gone> found) {
    pastFolder(state)
        .ifPresent(folder ->
            actions.showDeleted(folder, session.home(), session.clock(), found, this::openText));
  }

  /** What the marks of the changes of a note need. */
  private final class MarkHost implements ChangeMarks.Host {
    @Override
    public Optional<Received.Range> received() {
      return changes.news().last();
    }

    @Override
    public Optional<SinceSource.Found> lastExchange(Path note, Optional<Received.Range> last)
        throws GitException {
      return SinceSource.lastExchange(
          note,
          session.history().orElseThrow(() -> new GitException(GitException.Kind.INTERRUPTED)),
          last);
    }

    @Override
    public void askDay(Node beside, Consumer<LocalDate> then) {
      new MonthPopover(
              messages,
              window.overlay(),
              new MonthPopover.Days(
                  state.today(),
                  state.today(),
                  state.preferences().agenda().weekStart(),
                  state.preferences().calendar().shadedDays()),
              true,
              then)
          .open(Optional.of(beside));
    }
  }

  /**
   * Shows the bar over the note that is open, or opens the one in sight; a bar that is there gets
   * the keyboard.
   */
  private void showHistory() {
    if (isInText() && notes.past().isShowing()) {
      notes.past().focusBar();
    } else {
      notes.past().show(file.get().orElseThrow());
    }
  }

  /** Opens a note for its versions, on its page if the window has one for it. */
  void editWhole(Path path, Runnable then) {
    leaveNote(() -> {
      Optional<Passage> whole = state.content().outline(path).map(Passage::wholeFile);
      if (whole.isEmpty()) {
        showPage();
        notebook.tellNotRead(path);
        return;
      }
      if (hasPageInWiki(path) && !isOnPage(whole.get())) {
        go(new Wiki(Optional.of(path)));
      }
      edit(whole.get());
      if (notes.file().equals(Optional.of(path))) {
        then.run();
      }
    });
  }

  /** Opens an entry with its child entries, once what is typed in the inspector is written. */
  private void editEntry(EntryInfo wanted) {
    actions.whenSettled(
        wanted,
        entry ->
            CaptureForm.follow(entry, state.content())
                .ifPresent(now -> {
                  recentEntries.opened(now.info());
                  edit(Passage.subtree(now));
                }));
  }

  /**
   * Goes where a link leads, and opens the text there. What is typed is saved first, as whenever
   * the editor is left: the files may be other ones after that.
   */
  private void follow(Resolution.Found target, String said) {
    leaveNote(() -> {
      Optional<FileOutline> file = state.content().outline(target.file());
      Optional<SelectedEntry> entry =
          target
              .entry()
              .map(SelectedEntry::new)
              .flatMap(found ->
                  CaptureForm.follow(found, state.content())
                      // What was typed may be in the text of the entry itself.
                      .or(() ->
                          file.flatMap(now ->
                              Optional.of(found.among(now.entries()))
                                  .filter(one -> one.file() == now.file()))));
      if (file.isEmpty() || entry.isPresent() != target.entry().isPresent()) {
        showPage();
        refuse(messages.text("editor.link.gone"));
        return;
      }
      if (hasPageInWiki(target.file())) {
        int before = target.entry().map(Workbench::start).orElse(0);
        int now = entry.map(one -> start(one.info())).orElse(0);
        editNote(target.file(), OptionalInt.of(target.offset() - before + now));
        if (!said.isEmpty()) {
          notes.editor().tell(said);
        }
        return;
      }
      if (entry.isPresent()) {
        goTo(entry.get().info());
      } else {
        go(new File(target.file()));
      }
      Passage passage = entry.map(Passage::subtree).orElseGet(() -> Passage.wholeFile(file.get()));
      edit(passage);
      if (target instanceof Resolution.ToPlace place) {
        // Its entry may have moved, but not the place in it unless its text has changed too.
        int moved =
            entry.map(now -> start(now.info())).orElse(0)
                - target.entry().map(Workbench::start).orElse(0);
        notes.editor().moveTo(passage.offsetOf(place.offset() + moved));
      }
      if (!said.isEmpty()) {
        notes.editor().tell(said);
      }
    });
  }

  private static int start(EntryInfo entry) {
    return entry.entry().span().start();
  }

  private void closeWindow() {
    leaveNote(() -> clocks.beforeQuit(window.stage()::close));
  }

  /** Opens a part of a file in the place of what is shown. */
  void edit(Passage passage) {
    edit(passage, isOnPage(passage));
  }

  /**
   * @param onPage whether it is what the pane of the page shows, whose place it takes
   */
  private void edit(Passage passage, boolean onPage) {
    leaveNote(() -> {
      inPane = onPage && place instanceof PanePlace;
      wasInEditor = false;
      saved = null;
      searchBox.stop();
      if (inPane) {
        panePlace().ifPresent(page -> page.host(this).pane().prepareWriter());
      } else {
        notes.editor().setSource();
      }
      notes.open(passage, state);
      place = new Editing(place);
      showPage();
      notes.editor().requestFocus();
      if (passage.extent() == ReplaceBody.Extent.WHOLE_FILE) {
        sidebarActions.opened(passage.path(), KeptPlaces.Opening.EDITOR);
      }
    });
  }

  /** Does something once the editor may be left; at once if it is not open. */
  private void leaveNote(Runnable then) {
    if (place instanceof Editing(Place before)) {
      notes.leave(() -> {
        place = before;
        then.run();
      });
    } else if (place instanceof DayNote && notes.isOpen()) {
      notes.leave(() -> {
        then.run();
        if (place instanceof DayNote && !notes.isOpen()) {
          // The user has not left the page after all.
          showPage();
        }
      });
    } else {
      then.run();
    }
  }

  private void closeNote() {
    Optional<PanePlace> page = panePlace().filter(pane -> pane.host(this).hasPane());
    if (page.isPresent()) {
      leaveNote(() -> {
        showPage();
        page.get().host(this).pane().focusPage();
      });
      return;
    }
    if (place instanceof DayNote(LocalDate day)) {
      if (notes.isOpen()) {
        goAndFocus(lastPage instanceof Day ? new Day(day) : lastPage);
      } else {
        // Only the text was given up.
        showPage();
        focusContent();
      }
      return;
    }
    leaveNote(() -> {
      showPage();
      focusContent();
    });
  }

  /** The note editor, open or not. */
  NoteActions notes() {
    return notes;
  }

  private void toggleDone() {
    if (editing.get()
        || isDaysPage()
        || shown != calendarPage && shownHost().isPresent()
        || onFoundPage.get()) {
      actions.toggle(selected.get());
    } else if (isOnCalendar()) {
      actions.handle(new RowIntent.ToggleDone(calendar.selectedRows()), list.list());
    } else {
      shownList().toggleSelectedDone();
    }
  }

  /** What a popover about the selection is shown beside. */
  private Node row() {
    return editing.get()
        ? notes.node()
        : shownHost()
            .filter(_ -> !inColumn)
            .map(PaneHost::selectedNode)
            .orElseGet(() ->
                onFoundPage.get()
                    ? foundPage.selectedNode()
                    : isOnCalendar()
                        ? calendar.selectedNode()
                        : shownList().leadRow().orElse(shownList()));
  }

  private void implementDates(Commands commands) {
    BooleanBinding any =
        actions
            .available()
            .and(Bindings.createBooleanBinding(() -> !selected.get().isEmpty(), selected));
    String noEntry = messages.text("palette.reason.no-entries");
    String noDate = messages.text("palette.reason.no-date");
    for (PlanningKeyword which : List.of(PlanningKeyword.SCHEDULED, PlanningKeyword.DEADLINE)) {
      boolean deadline = which == PlanningKeyword.DEADLINE;
      commands.on(
          deadline ? CommandId.DEADLINE : CommandId.SCHEDULE,
          () -> actions.editDate(selected.get(), which, row()),
          any,
          noEntry);
      commands.on(
          deadline ? CommandId.REMOVE_DEADLINE : CommandId.REMOVE_SCHEDULED,
          () -> actions.removeDate(selected.get(), which),
          actions
              .available()
              .and(
                  Bindings.createBooleanBinding(
                      () ->
                          selected.get().stream()
                              .anyMatch(
                                  entry -> EntryDates.hasDate(new SelectedEntry(entry), which)),
                      selected)),
          noDate);
    }
  }

  /** The list of what is worth knowing about the files. */
  LinkMapPage linkMap() {
    return linkMap;
  }

  public DiagnosticsPage diagnostics() {
    return diagnostics;
  }

  /** The list of the views, with the rows that the user has selected in it. */
  public ListPage list() {
    return list;
  }

  /** The outline of the file that is shown, or was last. */
  public OutlinePage outline() {
    return outline;
  }

  /** The days, the month or the year that are shown, or were last. */
  public CalendarPage calendar() {
    return calendar;
  }

  /**
   * Whether the file of the preferences itself names no published calendar. What is in force may be
   * the defaults, in place of a file with errors or one that could not be read: there is then no
   * document, or one with errors.
   */
  private boolean namesNoAddress() {
    return session
        .documentProperty()
        .get()
        .map(PreferencesDocument::result)
        .filter(read -> !read.hasErrors())
        .filter(read -> read.preferences().calendar().subscriptions().isEmpty())
        .isPresent();
  }

  /** The other calendars, whose events and reminders the pages show. */
  OtherCalendars otherCalendars() {
    return otherCalendars;
  }

  /** The page of the reminders of the system. */
  SystemRemindersPage systemRemindersPage() {
    return systemReminders.page();
  }

  /** The boxes of the other calendars. */
  CalendarsPanel calendarsPanel() {
    return calendarsPanel;
  }

  /** The check of the other calendars. */
  CalendarCheckRunner calendarCheck() {
    return calendarCheck;
  }

  /** The entries beside the calendar. */
  EntriesColumn column() {
    return column;
  }

  /** The results of the search, or of the last one. */
  public SearchPage search() {
    return search;
  }

  /** The search page of the journal layout. */
  FoundPage foundPage() {
    return foundPage;
  }

  /**
   * The entries that are selected in what the middle pane shows, from the top, whether it is a list
   * or an outline; each once. After a change of the files they are those of the new state as soon
   * as the pane shows it, which takes a moment: compare {@code file()} before relying on it.
   */
  public ReadOnlyObjectProperty<List<EntryInfo>> selectedEntriesProperty() {
    return selected.getReadOnlyProperty();
  }

  private List<SelectedEntry> selectedEntries() {
    return selected.get().stream().map(SelectedEntry::new).toList();
  }

  /** The rows of the page in sight: those of the list unless a file or a search is shown. */
  private AgendaListView shownList() {
    return shown == outline.node()
        ? outline.outline().list()
        : shown == search.node()
            ? search.list()
            : shown == dayPage.node()
                ? dayPage.agenda().list()
                : shown == calendarPage ? column.page().list() : list.list();
  }

  /** The same, unless the entries are selected in a calendar. */
  private Optional<AgendaListView> listInSight() {
    return isOnCalendar()
            || isDaysPage()
            || shown != calendarPage && shownHost().isPresent()
            || onFoundPage.get()
            || shown == systemReminders.node()
        ? Optional.empty()
        : Optional.of(shownList());
  }

  private void updateSelected() {
    Optional<PaneHost> host = shownHost().filter(_ -> !inColumn);
    onNotePage.set(
        host.filter(page -> page.selectedEntries().isEmpty() && page.file().isPresent()).isPresent()
            || host.filter(page -> page.pane().isDraft()).isPresent());
    if (host.isPresent() && !isInText()) {
      selected.set(host.get().selectedEntries());
      file.set(host.get().file());
      return;
    }
    if (isDaysPage()) {
      selected.set(List.of());
      file.set(Optional.empty());
      return;
    }
    if (isInText()) {
      selected.set(notes.entry().stream().toList());
      file.set(notes.file());
      return;
    }
    if (shown == foundPage.node()) {
      Optional<FoundRow> row = foundPage.selectedProperty().get();
      selected.set(row.flatMap(FoundRow::entry).stream().toList());
      file.set(row.map(one -> one.file().file().path()));
      return;
    }
    List<EntryRow> rows =
        shown == listPage
            ? list.list().selectedRows()
            : shown == outline.node()
                ? outline.outline().selectedRows()
                : shown == search.node()
                    ? search.list().selectedRows()
                    : shown == calendarPage
                        ? inColumn ? column.page().list().selectedRows() : calendar.selectedRows()
                        : shown == dayPage.node()
                            ? dayPage.agenda().list().selectedRows()
                            : List.of();
    selected.set(rows.stream().map(EntryRow::entry).distinct().toList());
    List<Path> of = selected.get().stream().map(entry -> entry.file().path()).distinct().toList();
    file.set(
        shown == outline.node() && place instanceof File(Path path)
            ? Optional.of(path)
            : of.size() == 1
                ? Optional.of(of.getFirst())
                : shown == linkMap.node()
                    ? linkMap.selected()
                    : shown == dayPage.node() && of.isEmpty() ? notes.file() : Optional.empty());
  }

  public SidebarView sidebar() {
    return sidebar;
  }

  /** The page of the changes, and what another machine brought. */
  ChangesActions changes() {
    return changes;
  }

  /** What happened to an entry, in the inspector. */
  EntryHistoryActions entryHistory() {
    return entryHistory;
  }

  /** What makes the sidebar. */
  SidebarActions sidebarActions() {
    return sidebarActions;
  }

  /** Whether the sidebar and the list that was asked for are shown. */
  boolean isComplete() {
    return state.phase() instanceof Ready
        && sidebarReady
        && (isDaysPage() && journalPage.isReady()
            || shown != calendarPage && shownHost().filter(PaneHost::isReady).isPresent()
            || shown == listPage
                && list.list().statusProperty().get() == AgendaListView.Status.READY
            || shown == dayPage.node()
                && dayPage.agenda().list().statusProperty().get() == AgendaListView.Status.READY
            || shown == calendarPage
                && calendar.statusProperty().get() == CalendarPage.Status.READY
                && (!agendaPage.hasPane() || agendaPage.isReady())
                && (band == null || band.isReady())
                && (!column.node().isVisible()
                    || column.page().list().statusProperty().get() == AgendaListView.Status.READY)
            || shown == foundPage.node() && foundPage.isReady()
            || shown == systemReminders.node() && systemReminders.page().isReady()
            || shown == outline.node()
                && outline.outline().list().statusProperty().get() == AgendaListView.Status.READY);
  }

  /** Whether something of the window could not be made; the log says what. */
  boolean hasFailed() {
    return failures > 0
        || hosts.stream().anyMatch(PaneHost::hasFailed)
        || band != null && band.hasFailed()
        || calendar.statusProperty().get() == CalendarPage.Status.FAILED
        || foundPage.hasFailed()
        || systemReminders.page().hasFailed()
        || Stream.of(
                list.list(),
                outline.outline().list(),
                search.list(),
                dayPage.agenda().list(),
                column.page().list())
            .anyMatch(view -> view.statusProperty().get() == AgendaListView.Status.FAILED);
  }

  public InspectorPane inspector() {
    return actions.inspector();
  }

  /** Sets what an import of settings gives the pinned files and the arrangement to. */
  void setKeeper(Keeper keeper) {
    this.keeper = Optional.of(keeper);
  }

  /** Returns it, for {@link Session#importSettings}; nothing if the window keeps nothing. */
  Optional<Keeper> keeper() {
    return keeper;
  }

  /** Sets what asks where a report and the settings go. */
  public void setFileSaver(FileSaver saver) {
    reports.setFileSaver(saver);
    settingsFile.setFileSaver(saver);
  }

  /** Sets what asks for the file of settings to import. */
  public void setFileOpener(FileOpener opener) {
    settingsFile.setFileOpener(opener);
  }

  /**
   * Puts the application in the menu bar or the tray, and in the keys of the system, as the
   * preferences say.
   */
  public void setPresence(SystemPresence presence, NativeTrials trials) {
    this.presence =
        new PresenceActions(
            window,
            session,
            background,
            messages,
            presence,
            trials,
            this::goToLine,
            name ->
                views().stream()
                    .filter(view -> view.name().equals(name))
                    .findFirst()
                    .ifPresent(this::showView));
  }

  /** Has reminders shown by the system too. After {@link #setPresence}, which a click needs. */
  public void setNotifications(SystemNotifications system, NativeTrials trials) {
    notifications =
        new NotificationActions(
            window,
            session,
            messages,
            system,
            trials,
            presence::open,
            () -> presence.runInFront(CommandId.SHOW_REMINDERS));
  }

  /** Sets what opens the links that lead to the web or to a mail address. */
  public void setLinkOpener(LinkOpener opener) {
    links.setOpener(opener);
    otherCalendars.setLinkOpener(opener);
  }

  /** The links of the text that is edited. */
  LinkActions links() {
    return links;
  }

  /** What links to what is shown. */
  BacklinkActions backlinks() {
    return backlinks;
  }

  /** Sets what opens when the user wants to change a date, in place of the popover. */
  public void setDateEditor(DateEditor editor) {
    actions.setDateEditor(editor);
  }

  /** Sets what opens when the user wants to pick a date for a new entry; dates are typed before. */
  public void setDatePicker(DatePicker picker) {
    captures.setDatePicker(picker);
  }

  /** The capture of new entries. */
  CaptureActions captures() {
    return captures;
  }

  /** Returns the file that the page shows, if it is that of one. */
  private Optional<Path> shownFile() {
    return switch (place) {
      case File(Path path) -> Optional.of(path);
      case Editing _, DayNote _ -> notes.file();
      case PanePlace pane -> pane.host(this).file().or(this::fileOfBand);
      default -> Optional.empty();
    };
  }

  private CaptureActions.Surroundings surroundings() {
    return new CaptureActions.Surroundings() {
      @Override
      public SessionState state() {
        return state;
      }

      @Override
      public Optional<SelectedEntry> selected() {
        // What the pane shows may be older than the state.
        return selected.get().size() == 1
            ? CaptureForm.follow(new SelectedEntry(selected.get().getFirst()), state.content())
            : Optional.empty();
      }

      @Override
      public Optional<Path> shownFile() {
        // New entries do not go to a file because the user looks at an entry of it in the calendar.
        return place instanceof Calendar ? Optional.empty() : Workbench.this.shownFile();
      }

      @Override
      public void keepFolder(Path file, Consumer<Boolean> then) {
        session.keepFolder(
            file.getParent(),
            state.today(),
            // Whatever else is wrong with the folder, the write says it.
            kept -> then.accept(!(kept instanceof FolderOutcome.Failed)));
      }

      @Override
      public void show(Path file) {
        go(pageOf(file));
      }

      @Override
      public void wrote(Outcome.Finished finished) {
        actions.wrote(finished, Concern.ofFile(finished.operation()));
      }
    };
  }

  // --- The state of the session ----------------------------------------------

  /**
   * @param before null for the first one
   */
  private void follow(SessionState before, SessionState after) {
    state = after;
    // Before anything says a date of this state.
    messages.setDates(after.preferences().dates());
    actions.follow(after);
    otherCalendars.follow(after);
    calendarsPanel.follow(after);
    calendar.setReminderRule(otherCalendars.rule());
    changes.follow(after);
    nameDays(after.preferences().calendar().daysCount());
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
    reading = opening || !(after.phase() instanceof Ready);
    if (built == null && !(after.phase() instanceof Starting)) {
      built = after.preferences();
    }
    if (before != null
        && (!before.preferences().ui().equals(after.preferences().ui())
            || !before.palettes().equals(after.palettes()))) {
      window.follow(session.appearance(after.preferences()));
    }
    window.follow(after.preferences().commandPalette());
    showStatus();
    boolean another = false;
    if (after.phase() instanceof Ready) {
      if (same) {
        return;
      }
      if (!opening) {
        filing.followed(before.content(), after.content()).ifPresent(this::follow);
      }
      month.setToday(after.today(), after.preferences().agenda().weekStart());
      month.setShaded(after.preferences().calendar().shadedDays());
      if (opening && !keepsNote()) {
        opened = null;
        calendar.go(calendar.kind(), after.today());
        place = after.firstLaunch() ? new Found() : begun ? remembered() : begin();
        begun = true;
        lastList = place instanceof View ? place : new Start();
        lastPage = place instanceof Calendar || place instanceof PanePlace ? place : lastList;
        filter = Filter.NONE.with(window.tagsProperty().get());
        if (hasNews()) {
          place = new Problems();
        }
        searchWhatWasTyped();
      }
      if (!opening
          && !before.today().equals(after.today())
          && !(place instanceof DayNote)
          && calendar.date().equals(before.today())) {
        // A calendar that is on today stays there, as the month does.
        calendar.go(calendar.kind(), after.today());
      }
      if (place instanceof Problems && !hasNews() && state.preferenceProblemCount() == 0) {
        place = afterProblems();
      }
      another = takeSaved();
      markMonth();
      sidebarActions.follow(after, opening);
    } else {
      sidebarActions.cancel();
      window.showSidebar(new MessagePane(messages.text("empty.sidebar.title"), ""));
    }
    leading
        .entrySet()
        .removeIf(lead -> {
          boolean ended = !isTold(after, lead.getKey());
          if (ended) {
            window.banners().clearOffering(lead.getValue());
          }
          return ended;
        });
    // One that has ended is no news.
    if (before == null || !before.problems().containsAll(after.problems())) {
      actions.tellProblems(after, opening, () -> go(new Problems()));
    }
    showPage();
    actions.inspect(selectedEntries(), after);
    entryHistory.follow();
    captures.follow(after);
    backlinks.follow(after.content(), after.preferences().links());
    if (before != null
        && (!before.preferences().dates().equals(after.preferences().dates())
            || !before.preferences().notes().equals(after.preferences().notes())
            || !before.today().equals(after.today()))) {
      // The notes of days are called by their date.
      backlinks.namesChanged();
    }
    if (another) {
      focusContent();
    }
  }

  // --- Files that get another path -------------------------------------------

  /** What the window shows and remembers of a file goes with it to its new path. */
  private void follow(FileMove move) {
    place = moved(place, move);
    lastList = moved(lastList, move);
    lastPage = moved(lastPage, move);
    if (left != null) {
      left =
          new Left(
              moved(left.place(), move),
              moved(left.lastList(), move),
              moved(left.lastPage(), move),
              left.filter());
    }
    if (window.shownProperty().get().orElse(null) instanceof WindowState.ShownFile(Path path)) {
      window.shownProperty().set(Optional.of(new WindowState.ShownFile(move.follow(path))));
    }
    window
        .capturedProperty()
        .set(
            window.capturedProperty().get().stream()
                .map(one -> new CapturePlace(move.follow(one.file()), one.titles()))
                .toList());
    sidebarActions.moved(move.from(), move.to());
    wikiPage.moved(move);
    changes.moved(move);
    notes.moved(move);
  }

  private static Place moved(Place place, FileMove move) {
    return switch (place) {
      case File(Path path) -> new File(move.follow(path));
      case Editing(Place before) -> new Editing(moved(before, move));
      case PanePlace pane -> pane.moved(move);
      default -> place;
    };
  }

  /**
   * The user has put it in the trash, or a folder that it is in: nobody has to be told that it is
   * gone.
   */
  private void closeTrashed(Path gone) {
    if (place instanceof Editing(Place before)
        && !notes.isUnsaved()
        && notes.file().filter(file -> file.startsWith(gone)).isPresent()) {
      notes.close();
      place = before;
      showPage();
    }
    if (place instanceof Wiki(Optional<Path> note)
        && note.filter(file -> file.startsWith(gone)).isPresent()) {
      place = new Wiki(Optional.empty());
      showPage();
    }
    if (place instanceof Wiki(Optional<Path> note) && note.isEmpty()) {
      window.banners().clear(refusal(messages.text("palette.gone.file")).subject());
    }
  }

  /** The commands of the files and folders. */
  FileActions filing() {
    return filing;
  }

  /** Sets what shows a file in the file manager of the system. */
  public void setFileRevealer(FileRevealer revealer) {
    filing.setRevealer(revealer);
  }

  /** Whether the editor has a text that would be lost with it. */
  private boolean keepsNote() {
    return (place instanceof Editing || place instanceof DayNote) && notes.isUnsaved();
  }

  /** Returns what a window that starts shows; {@link #fitPlace} has it fit the layout. */
  private Place begin() {
    return switch (state.preferences().ui().startPage()) {
      case LAYOUT -> beginAsLayout();
      case LAST -> remembered();
      case JOURNAL -> journalAtFirst();
      case CALENDAR -> {
        calendar.go(
            window.shownProperty().get().orElse(null) instanceof WindowState.ShownCalendar last
                ? last.kind()
                : firstKind(),
            state.today());
        yield new Calendar();
      }
      case FIRST_VIEW -> new Start();
    };
  }

  private Place beginAsLayout() {
    return switch (window.arrangementProperty().get().opening()) {
      case REMEMBERED -> remembered();
      case TODAY_BY_DAY -> {
        calendar.go(Period.Kind.DAY, state.today());
        yield new Calendar();
      }
      case JOURNAL -> journalAtFirst();
    };
  }

  /** The tab Agenda goes to the calendar that was shown last. */
  private Place journalAtFirst() {
    if (window.shownProperty().get().orElse(null) instanceof WindowState.ShownCalendar last) {
      calendarSeen = true;
      calendar.go(last.kind(), state.today());
    }
    return journal();
  }

  /** Whether a page of a tab is to be remembered as what was shown last. */
  private boolean startsWithLast() {
    return state.preferences().ui().startPage() == InterfacePreferences.StartPage.LAST;
  }

  /** Returns what was shown last; what is not there any more gives way to the first view. */
  private Place remembered() {
    Optional<WindowState.Shown> last = window.shownProperty().get();
    return switch (last.orElse(null)) {
      case WindowState.ShownView(String name) -> new View(name);
      case WindowState.ShownFile(Path path) -> startsWithLast() ? pageOf(path) : new File(path);
      case WindowState.ShownCalendar around -> {
        calendar.go(
            around.kind(), around.dateOn(state.today(), state.preferences().calendar().reopenAt()));
        yield new Calendar();
      }
      case WindowState.ShownNote note when notebook.dailyProperty().get() ->
          new DayNote(note.dateOn(state.today()));
      case WindowState.ShownNote note when startsWithLast() && window.hasTabs().get() ->
          new Journal(note.dateOn(state.today()));
      case WindowState.ShownNote _ -> first();
      case null -> first();
    };
  }

  /**
   * Returns what is shown while nothing is remembered: the calendar if the preferences file itself
   * says with which view or span, else the first view.
   */
  private Place first() {
    CalendarPreferences wanted = state.preferences().calendar();
    if (isInFile(DEFAULT_VIEW)) {
      calendar.go(Period.Kind.of(wanted.defaultView()), state.today());
      return new Calendar();
    }
    if (!isInFile(SPAN)) {
      return new Start();
    }
    calendar.go(
        Period.Kind.of(state.preferences().agenda().defaultSpan(), wanted.daysCount()),
        state.today());
    return new Calendar();
  }

  /** Returns the view of a calendar that nothing remembers: that of the file, else the span. */
  private Period.Kind firstKind() {
    CalendarPreferences wanted = state.preferences().calendar();
    return isInFile(DEFAULT_VIEW)
        ? Period.Kind.of(wanted.defaultView())
        : Period.Kind.of(state.preferences().agenda().defaultSpan(), wanted.daysCount());
  }

  private boolean isInFile(PreferencePath key) {
    return session.documentProperty().get().flatMap(document -> document.value(key)).isPresent();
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
                  Findings.count(state, window.banners().keptProperty().get()));
        };
    WindowStatus.Safety safety =
        state.hasInvalidPreferences() || state.content().hasReadOnlyFiles()
            ? WindowStatus.Safety.ATTENTION
            : state.preferences().safety().dryRun()
                ? WindowStatus.Safety.DRY_RUN
                : WindowStatus.Safety.NORMAL;
    int problems = state.preferenceProblemCount();
    WindowStatus.Settings settings =
        new WindowStatus.Settings(
            state.hasInvalidPreferences() ? problems : 0,
            state.hasInvalidPreferences() ? 0 : problems,
            built != null
                && !(built.ui().language().equals(state.preferences().ui().language())
                    && built.shortcuts().equals(state.preferences().shortcuts())));
    window.showStatus(new WindowStatus(workspace, safety, settings));
  }

  /** A category or a tag that no entry has any more could not be taken off the filter. */
  private void forgetLostFilters(SidebarModel model) {
    Set<SidebarItem.Key> keys = model.keys();
    Set<String> tags = new HashSet<>();
    for (SidebarItem.Key key : keys) {
      if (key instanceof SidebarItem.Tag tag) {
        tags.add(tag.name());
      }
    }
    Filter known =
        new Filter(
            filter.category().filter(name -> keys.contains(new SidebarItem.Category(name))),
            tagFilter.known(tags));
    if (!known.equals(filter)) {
      filter = known;
      showPage();
    }
  }

  /** Marks the days of the month of the sidebar that have what the calendar shows, or a note. */
  private void markMonth() {
    marks = new Marks(filter, window.closedEntriesProperty().get());
    List<LocalDate> range = month.range();
    monthMarker.mark(
        range.getFirst(),
        range.getLast(),
        markedBy(state.preferences().ui().sidebar().monthMarks()));
    dayPicker.mark();
  }

  /** What the marks of the small days follow now. */
  private DayMarker.Source markedBy(Collection<MonthMark> wanted) {
    return new DayMarker.Source(
        state, filter, window.closedEntriesProperty().get(), Set.copyOf(wanted));
  }

  /** The message of an exception may contain a text of a file. */
  private void logFailure(Part part, Throwable failure) {
    failures++;
    LOG.error("{0} could not be made: {1}", LogValue.code(part), LogValue.type(failure));
  }

  // --- What the user asks for ------------------------------------------------

  private void chooseFolder() {
    chooser.choose(
        window.stage(),
        messages.text("empty.workspace.title"),
        state.content().roots().stream().findFirst(),
        folder -> leaveNote(() -> session.open(List.of(folder))));
  }

  /**
   * Ends the application when the note editor may be left, the user has said what becomes of a
   * clock that runs, if the preferences want the question, and the window of the preferences has
   * written what is typed in it. Asked for twice, it waits no longer for that window.
   */
  void quit(Runnable exit) {
    if (quitting) {
      leaveNote(() -> endPreferences(exit));
    } else {
      leaveNote(() -> clocks.beforeQuit(() -> endPreferences(exit)));
    }
  }

  private void endPreferences(Runnable exit) {
    if (quitting || preferences == null) {
      exit.run();
    } else {
      quitting = true;
      preferences.close(exit);
    }
  }

  private SystemPresence.Place place() {
    return presence == null ? SystemPresence.Place.NONE : presence.place();
  }

  /** What is to say of the notifications of the system. */
  ObservableValue<String> notificationWords() {
    return notifications == null ? new ReadOnlyStringWrapper("") : notifications.words();
  }

  /** What the page Other calendars of the preferences follows, and what it can ask for. */
  CalendarSources calendarSources() {
    return new CalendarSources(
        calendarsPanel.linesProperty(),
        calendarsPanel::toggle,
        calendarsPanel::ask,
        otherCalendars.source(CalendarSource.Kind.FILES).words(),
        otherCalendars.subscriptionsProperty(),
        () -> new SubscriptionWords(messages, ZoneId.systemDefault(), session.clock().instant()));
  }

  private void showPreferences() {
    if (preferences == null) {
      preferences =
          new PreferencesWindow(
              session,
              messages,
              window.commands(),
              chooser,
              calendarSources(),
              notificationWords(),
              this::place,
              OperatingSystem.current(),
              new CalendarCheckPane.Source(
                  calendarCheck.checkProperty(),
                  calendarCheck::start,
                  check ->
                      CalendarCheckWords.report(
                          check, SystemVersions.current(), ZoneId.systemDefault())));
      // The application ends with its main window.
      window
          .stage()
          .showingProperty()
          .addListener((_, _, showing) -> {
            if (!showing) {
              preferences.close();
            }
          });
    }
    preferences.show();
  }

  /** Opens the page Other calendars of the preferences. */
  private void showCalendarPreferences() {
    showPreferences();
    preferences.show(PreferencePath.of("calendar", "system_events"));
  }

  private void checkCalendars() {
    showPreferences();
    preferences.checkCalendars();
  }

  private void checkConnection() {
    showPreferences();
    preferences.checkConnection();
  }

  /** Goes where a line of the sidebar leads; a sidebar that is over the page gives way to it. */
  private void goFromSidebar(Place wanted) {
    if (window.closeSidebarDrawer()) {
      goAndFocus(wanted);
    } else {
      go(wanted);
    }
  }

  private void openFromSidebar(Path file) {
    window.closeSidebarDrawer();
    openText(file);
  }

  /** The same for a day of the small month. */
  private void chooseDay(LocalDate day) {
    if (window.closeSidebarDrawer()
        && !place.equals(new DayNote(day))
        && !place.equals(new Journal(day))) {
      leaveNote(() -> {
        showDay(day);
        focusContent();
      });
    } else {
      goToDay(day);
    }
  }

  private void choose(SidebarItem.Key key) {
    switch (key) {
      case SidebarItem.View(String name) -> goFromSidebar(new View(name));
      case SidebarItem.OrgFile(Path path, _) -> goFromSidebar(new File(filing.now(path)));
      case SidebarItem.Note(Path path) -> openFromSidebar(filing.now(path));
      case SidebarItem.Pinned(KeptPlaces.Place kept) -> open(kept);
      case SidebarItem.Recent(KeptPlaces.Place kept) -> open(kept);
      case SidebarItem.BadFolder _ -> goFromSidebar(new Problems());
      case SidebarItem.Category(String name) -> narrow(filter.toggleCategory(name));
      case SidebarItem.Calendar(CalendarLines.Id id) -> calendarsPanel.toggle(id);
      case SidebarItem.CalendarAsk(CalendarLines.Group group) -> calendarsPanel.ask(group);
      // The line has no room for all that there is to say.
      case SidebarItem.CalendarHelp _, SidebarItem.CalendarSource _ -> calendarsPanel.open();
      // Groups open and close by themselves, and the tags have a way of their own.
      case SidebarItem.Tag _,
          SidebarItem.Section _,
          SidebarItem.Area _,
          SidebarItem.Directory _,
          SidebarItem.NoteFolder _,
          SidebarItem.NotesOf _,
          SidebarItem.CalendarAccount _ -> {}
    }
  }

  private void open(KeptPlaces.Place kept) {
    switch (kept.opening()) {
      case EDITOR -> openFromSidebar(filing.now(kept.file()));
      case OUTLINE -> goFromSidebar(new File(filing.now(kept.file())));
    }
  }

  private void narrow(Filter value) {
    boolean same = filter.equals(value) || filter.isEmpty() && value.isEmpty();
    filter = value;
    if (same) {
      // Without a tag "any" is the same as "all", and nothing changes in sight.
      keepTags();
      return;
    }
    if (place instanceof DayNote
        || place instanceof PanePlace pane && pane.host(this).isNarrowed()) {
      showPage();
    } else {
      go(lastPage);
    }
  }

  /**
   * Remembers the tags for the next window. A search has a filter of its own, but for the choice
   * between all and any.
   */
  private void keepTags() {
    window
        .tagsProperty()
        .set(
            left != null && lastPage instanceof Search
                ? left.filter().tags().matching(filter.tags().any())
                : filter.tags());
  }

  private void go(Place wanted) {
    if (!(state.phase() instanceof Ready)) {
      return;
    }
    if (place instanceof Editing || place instanceof DayNote && notes.isOpen()) {
      leaveNote(() -> go(wanted));
      return;
    }
    saved = null;
    searchBox.stop();
    place = wanted;
    showPage();
    if (wanted instanceof File(Path path)) {
      sidebarActions.opened(path, KeptPlaces.Opening.OUTLINE);
    } else if (place instanceof Wiki(Optional<Path> note)) {
      note.ifPresent(path -> sidebarActions.opened(path, KeptPlaces.Opening.EDITOR));
    }
  }

  /** The links of a new state are found after it: until then the former map stays. */
  private void showLinks() {
    backlinks.found(state.content()).ifPresent(links -> linkMap.show(state.content(), links));
  }

  private void showDiagnostics() {
    go(new Diagnostics());
    focusContent();
  }

  /** Goes to the place of a finding. */
  private void follow(Findings.Target target) {
    switch (target) {
      case Findings.InFile(Path path, OptionalInt offset) -> {
        go(new File(path));
        offset.ifPresent(outline::goTo);
        focusContent();
      }
      case Findings.InFolder _ -> go(new Problems());
      case Findings.Nowhere _ -> {}
      case Findings.InPreferences _ -> {
        // The page of the problems explains them too, when the window cannot be opened.
        Command preferences = window.commands().get(CommandId.PREFERENCES);
        if (preferences.disabled().get()) {
          go(new Problems());
        } else {
          preferences.run();
        }
      }
    }
  }

  // --- Search ----------------------------------------------------------------

  private void implementSearch(Commands commands) {
    commands.on(
        CommandId.SAVE_SEARCH,
        () -> {
          if (onFoundPage.get()) {
            foundPage.startSaving();
          } else {
            search.startSaving();
          }
        },
        Bindings.and(searching, search.savableProperty())
            .or(Bindings.and(onFoundPage, foundPage.savableProperty())),
        messages.text("palette.reason.no-search"));
    searchBox.setOnTyping(search::cancel);
    searchBox.setOnSearch(this::search);
    searchBox.setOnResults(search::focusResults);
    searchBox.setOnEnd(this::endSearch);
    searchBox.setOnLeave(this::focusContent);
    search.setOnParsed(problem -> {
      if (place instanceof Search) {
        searchBox.mark(problem);
      }
    });
    search.setOnLeave(commands.get(CommandId.SEARCH)::run);
    search.setOnSave(this::saveSearch);
    implementFoundPage(commands);
  }

  private void saveSearch(ViewPreferences view, Consumer<String> failed) {
    session.saveView(
        view,
        problem -> {
          if (problem.isPresent()) {
            failed.accept(Phrases.text(problem.get(), messages));
          } else {
            saved = view.name();
          }
        });
  }

  // The search page of the journal layout (M12-T06). It is the place Search as well.

  private void implementFoundPage(Commands commands) {
    commands.on(
        CommandId.SEARCH,
        this::openSearch,
        window.sheets().openProperty().not(),
        messages.text("palette.reason.sheet"));
    commands.refuseWhile(
        CommandId.SEARCH, tabbed.and(ready.not()), messages.text("palette.reason.no-folder"));
    commands.on(
        CommandId.SEARCH_JOURNAL,
        () -> {
          // One that begins starts with the kind of the preferences.
          openSearch();
          if (place instanceof Search) {
            foundPage.choose(SearchKind.JOURNAL);
          }
        },
        window.sheets().openProperty().not().and(ready),
        messages.text("palette.reason.no-folder"));
    commands.refuseWhile(
        CommandId.SEARCH_JOURNAL, tabbed.not(), messages.text("palette.reason.journal-only"));
    FoundPage.KINDS.forEach((id, kind) -> {
      if (id == CommandId.SEARCH_JOURNAL) {
        return;
      }
      commands.on(
          id, () -> foundPage.choose(kind), onFoundPage, messages.text("palette.reason.no-search"));
      commands.refuseWhile(id, tabbed.not(), messages.text("palette.reason.journal-only"));
    });
    foundPage.setBacklinks(backlinks::found);
    foundPage.setOnSearch(text -> go(new Search(text)));
    foundPage.setOnLeave(() -> {
      endSearch();
      focusContent();
    });
    foundPage.setOnSave(this::saveSearch);
    foundPage.setOnOpen(row -> openFound(row, () -> {}));
    foundPage.setOnEdit((row, at) -> openFound(row, () -> editFound(row, at)));
    foundPage.setOnFile(file -> goTo(file, Optional.empty()));
    foundPage.setOnGo(this::goToPlace);
    foundPage.setOnDay(this::openDayPage);
    foundPage.setOnFollow(this::followFound);
    foundPage.setOnMenu(
        (row, node) -> row.entry().ifPresent(entry -> actions.showMenu(entry, node)));
    foundPage.selectedProperty().addListener((_, _, _) -> updateSelected());
  }

  private void openSearch() {
    if (!tabbed.get()) {
      window.startSearch();
    } else if (place instanceof Search) {
      foundPage.focusField();
    } else {
      leaveNote(() -> {
        startSearch();
        go(new Search(""));
        foundPage.focusField();
      });
    }
  }

  /**
   * Goes to a result where it lives: an entry with a date in the Journal on its day, another one in
   * the outline of its file, and a file by itself.
   *
   * @param then what is done once it is in sight
   */
  private void openFound(FoundRow row, Runnable then) {
    Optional<EntryInfo> entry =
        row.entry()
            .flatMap(one -> CaptureForm.follow(new SelectedEntry(one), state.content()))
            .map(SelectedEntry::info);
    if (isFoundInJournal(row)) {
      openInJournal(row.journal().get(), row.file().file().path(), entry, then);
    } else if (entry.isPresent() && row.day().isPresent()) {
      showOnDay(entry.get(), row.day().get(), then);
    } else {
      goTo(row.file().file().path(), entry);
      then.run();
    }
  }

  private boolean isFoundInJournal(FoundRow row) {
    return foundPage.kindProperty().get() == SearchKind.JOURNAL && row.journal().isPresent();
  }

  /** Goes to the note of the journal that something is in, at its place. */
  private void openInJournal(
      JournalNotes.Of note, Path path, Optional<EntryInfo> entry, Runnable then) {
    note.period()
        .ifPresentOrElse(
            period -> openPeriodNote(period, note.day()), () -> openDayPage(note.day()));
    if (!isJournal(place)) {
      return;
    }
    // Another file of the same day or period is not the one that is shown.
    entry
        .filter(_ -> journalPage.file().equals(Optional.of(path)))
        .ifPresent(one -> journalPage.pane().reveal(start(one)));
    then.run();
  }

  /** Edits a result that is open, as the pencil of its page does; an outline has no pencil. */
  private void editFound(FoundRow row, OptionalInt at) {
    if (shownHost().isPresent()) {
      editPage(at);
    } else if (actions.available().get()) {
      row.entry().ifPresentOrElse(this::editEntry, () -> openWhole(row.file().file().path()));
    }
  }

  /**
   * Shows an entry in the Journal on a day, with its line selected. An entry that the agenda of the
   * day leaves out, such as a finished one, is shown in its file.
   */
  private void showOnDay(EntryInfo entry, LocalDate day) {
    showOnDay(entry, day, () -> {});
  }

  /**
   * @param then what is done once it is known where the entry is shown
   */
  private void showOnDay(EntryInfo entry, LocalDate day, Runnable then) {
    Place page = new Journal(day);
    recentEntries.opened(entry);
    leaveNote(() -> {
      setLevel(JournalLevel.DAY);
      go(page);
    });
    if (!place.equals(page)) {
      return;
    }
    focusContent();
    journalPage.select(
        entry,
        () -> {
          if (place.equals(page)) {
            then.run();
          }
        },
        () -> {
          if (place.equals(page)) {
            journalPage.selectNone();
            goTo(entry.file().path(), Optional.of(entry));
            then.run();
          }
        });
  }

  private void followFound(FoundRow row, PageRequest.Follow wanted) {
    Passage passage =
        wanted
            .entry()
            .map(entry -> Passage.section(new SelectedEntry(entry)))
            .orElseGet(() -> Passage.beforeFirstHeadline(row.file()));
    links.followOnly(
        passage,
        new LinkText(wanted.source(), wanted.link(), "", TextPoint.START, TextPoint.START),
        this::tellOfLink);
  }

  private void tellOfLink(String text) {
    var subject = new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), text);
    window.banners().show(new Banner(Banner.Tone.INFORMATION, subject, text, "", List.of()));
  }

  /** The two pages of the search have the same query, which only one of them reads as typed. */
  private void arrangeSearch() {
    lastList = inLanguage(lastList);
    lastPage = inLanguage(lastPage);
    if (!(place instanceof Search(String text))) {
      return;
    }
    if (tabbed.get()) {
      Platform.runLater(foundPage::focusField);
    } else if (text.isBlank()) {
      endSearch();
    } else {
      place = inLanguage(place);
      window.searchField().requestFocus();
    }
  }

  private Place inLanguage(Place page) {
    return page instanceof Search(String text) && !tabbed.get()
        ? new Search(foundPage.inLanguage(text))
        : page;
  }

  private void search(String text) {
    if (state.phase() instanceof Ready) {
      leaveNote(() -> {
        startSearch();
        go(new Search(text));
      });
    }
  }

  /** A search looks at every entry: the filters of the sidebar may then narrow it. */
  private void startSearch() {
    if (!(place instanceof Search)) {
      left = new Left(place, lastList, lastPage, filter);
      filter = filter.cleared();
      SearchPreferences wanted = state.preferences().search();
      search.start(wanted);
      foundPage.start(wanted);
    }
  }

  private void endSearch() {
    if (place instanceof Search) {
      Left before = left == null ? new Left(new Start(), new Start(), new Start(), filter) : left;
      left = null;
      lastList = before.lastList();
      lastPage = before.lastPage();
      filter = before.filter().with(before.filter().tags().matching(filter.tags().any()));
      go(before.place());
    }
  }

  /** The field may be used while the files are read, or keep its text for another folder. */
  private void searchWhatWasTyped() {
    if (!searchBox.text().isBlank() && !(place instanceof Found || place instanceof Problems)) {
      if (place instanceof Search) {
        place = new Start();
      }
      startSearch();
      place = new Search(searchBox.text());
    }
  }

  /** Goes to the view that was just saved, if the preferences have it now. */
  private boolean takeSaved() {
    if (saved == null
        || place instanceof Editing
        || views().stream().noneMatch(view -> view.name().equals(saved))) {
      return false;
    }
    place = new View(saved);
    saved = null;
    left = null;
    // The query of the view has the filters of the search.
    filter = filter.cleared();
    searchBox.stop();
    return true;
  }

  private void focusContent() {
    if (shown == listPage) {
      list.list().requestFocus();
    } else if (shown == outline.node()) {
      outline.outline().list().requestFocus();
    } else if (shown == notes.node()) {
      notes.requestFocus();
    } else if (shown == dayPage.node()) {
      if (notes.isOpen()) {
        notes.requestFocus();
      } else {
        dayPage.agenda().list().requestFocus();
      }
    } else if (isEditorInPane()) {
      notes.requestFocus();
    } else if (isDaysPage()) {
      journalPage.focusContent();
    } else if (shownHost().isPresent()) {
      shownHost().get().focusContent();
    } else if (shown == linkMap.node()) {
      linkMap.focus();
    } else if (shown == changes.page()) {
      changes.page().focus();
    } else if (shown == systemReminders.node()) {
      systemReminders.page().focus();
    } else if (shown == foundPage.node()) {
      foundPage.focusField();
    } else if (shown == diagnostics.node()) {
      diagnostics.panel().requestFocus();
    } else if (shown == calendarPage) {
      calendar.requestFocus();
    } else {
      window.stage().getScene().getRoot().requestFocus();
    }
  }

  // --- The content -----------------------------------------------------------

  private void showPage() {
    pageSlot.cancel();
    if (state.phase() instanceof Ready) {
      fitPlace();
    }
    if (place instanceof DayNote(LocalDate day)
        && state.phase() instanceof Ready
        && !notebook.dailyProperty().get()
        && !notes.isUnsaved()) {
      // The preferences want no notes for days any more.
      notes.close();
      place = new Day(day);
    }
    dayNote.show(place instanceof Day(LocalDate day) ? Optional.of(day) : Optional.empty(), state);
    if (keepsNote() && !(state.phase() instanceof Ready)) {
      // The files are read again; the text waits for them.
      return;
    }
    boolean onCalendar =
        place instanceof Calendar || panePlace().filter(Calendar.class::isInstance).isPresent();
    if (!onCalendar) {
      calendar.cancel();
      calendarNote.show(Optional.empty(), state);
    }
    if (!(place instanceof Changes)) {
      changes.page().leave();
    }
    if (!new Marks(filter, window.closedEntriesProperty().get()).equals(marks)) {
      markMonth();
    }
    switch (state.phase()) {
      case Starting _ -> {}
      case NoWorkspace _ ->
          show(
              "",
              null,
              state.hasInvalidPreferences() || !state.problems().isEmpty()
                  ? pages.problems(
                      state, session.hasDefaults(), this::checked, session::retry, null)
                  : pages.welcome());
      case Loading progress -> {
        loading.show(progress);
        show("", null, loading.node());
      }
      case Ready _ -> {
        showReady();
        keepTags();
        searchBox.show(place instanceof Search(String text) ? text : "");
      }
    }
    boolean isReady = state.phase() instanceof Ready;
    boolean hasDays = isReady && !state.content().files().isEmpty();
    dated.set(
        hasDays && (place instanceof Calendar || place instanceof Day)
            || isReady
                && (place instanceof DayNote
                    || (isDaysPage() || shownHost().isPresent())
                        && panePlace().flatMap(pane -> pane.date(this)).isPresent()));
    inWiki.set(isReady && shown == wikiPage);
    inJournal.set(isReady && shown == journalPage);
    inCalendar.set(hasDays && onCalendar);
    showHasHours();
    besideColumn.set(inCalendar.get() && hasPlacesForEntries());
    mark();
    showLine();
  }

  private void showReady() {
    if (place instanceof Editing(Place before)) {
      notes.follow(state);
      if (notes.isOpen()) {
        if (panePlace().isPresent()) {
          panePlace().get().show(this, Optional.of(notes.node()));
        } else {
          notes.editor().setSource();
          show("", null, notes.node());
        }
        return;
      }
      place = before;
    }
    // The first note may be the first file.
    if (place instanceof DayNote(LocalDate day)) {
      showDayNote(day);
      return;
    }
    if (place instanceof Journal(LocalDate day)
        && state.content().files().isEmpty()
        && notebook.dailyProperty().get()) {
      showJournal(day, Optional.empty());
      return;
    }
    if (place instanceof Wiki(Optional<Path> note)
        && state.content().files().isEmpty()
        && !hasNews()) {
      showWiki(note, Optional.empty());
      return;
    }
    if (state.content().files().isEmpty()) {
      show(
          "",
          null,
          hasNews()
              ? pages.problems(state, session.hasDefaults(), this::checked, session::retry, null)
              : pages.noFile(state));
      return;
    }
    if (place instanceof Problems && !hasNews() && state.preferenceProblems().isEmpty()) {
      place = fitted(afterProblems());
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
        lastPage = place;
        list.show(DayView.request(day, filter, state));
        show(filtered(new DateWords(messages, state.today()).title(day)), listPage);
      }
      case PanePlace pane -> pane.show(this, Optional.empty());
      case File(Path path) -> showFile(path);
      case Search(String text) when tabbed.get() -> {
        if (!text.isBlank()) {
          lastList = place;
          lastPage = place;
        }
        searchBox.mark(Optional.empty());
        foundPage.show(text, filter, state);
        show("", null, foundPage.node());
      }
      case Search(String text) -> {
        lastList = place;
        lastPage = place;
        search.show(text, filter, state);
        show(filtered(messages.text("search.title")), search.node());
      }
      case Found _ -> {
        SessionState looked = state;
        pageSlot.submit(
            () -> FirstLook.of(looked),
            look -> show("", null, pages.firstLook(look, looked, () -> go(new Start()))),
            failure -> logFailure(Part.FIRST_LOOK, failure));
      }
      case Diagnostics _ -> {
        diagnostics.show(state, window.banners().keptProperty().get());
        show(messages.text("diagnostics.title"), null, diagnostics.node());
      }
      case Links _ -> {
        showLinks();
        show(messages.text("map.title"), null, linkMap.node());
      }
      case Reminders _ -> {
        systemReminders.show(state.today());
        show(messages.text("system-reminders.title"), null, systemReminders.node());
      }
      case Changes _ when !changes.isEnabled() -> go(lastPage);
      case Changes _ -> {
        changes.show();
        show(messages.text("changes.title"), null, changes.page());
      }
      case Problems _ ->
          show(
              "",
              null,
              pages.problems(
                  state,
                  session.hasDefaults(),
                  this::checked,
                  session::retry,
                  () -> go(afterProblems())));
      // Shown above.
      case Editing _, DayNote _ -> {}
    }
  }

  /** Shows the note of a day with its agenda. Without a note the page says so, and makes none. */
  private void showDayNote(LocalDate day) {
    Opened wanted = new Opened(day, state.preferences().notes());
    if (notes.isOpen() && (notes.isUnsaved() || wanted.equals(opened))) {
      notes.follow(state);
    }
    // One that is not in the files any more is a missing note, unless some of its text is typed.
    if (!notes.isOpen() || !notes.isUnsaved() && (notes.isGone() || !wanted.equals(opened))) {
      opened = wanted;
      openDayNote(day);
    }
    calendar.go(calendar.kind(), day);
    month.goTo(day);
    if (shown != dayPage.node()) {
      inDayNote = true;
    }
    dayPage.show(day, filter, state);
    window.shownProperty().set(Optional.of(new WindowState.ShownNote(day, state.today())));
    show(
        filtered(new DateWords(messages, state.today()).title(day)),
        CommandId.SHOW_DAY_NOTE,
        dayPage.node());
  }

  private void openDayNote(LocalDate day) {
    notes.editor().setSource();
    notes.follow(state);
    switch (notebook.ofDay(day, state).orElseThrow()) {
      case NotebookActions.OfDay.There there -> {
        notes.open(there.passage(), state);
        dayPage.setText(notes.node());
        notebook.tellOthers(there);
      }
      case NotebookActions.OfDay.Missing(Path missing) -> {
        openMissingDay(day, missing);
        dayPage.setText(notes.node());
      }
      case NotebookActions.OfDay.Refused(String reason) -> {
        notes.close();
        dayPage.setText(new MessagePane(reason, ""));
      }
    }
  }

  /** Opens an empty text for the note of a day, which is created once something is typed. */
  private void openMissingDay(LocalDate day, Path missing) {
    openMissing(
        missing,
        new DateWords(messages, state.today()).full(day),
        now -> notebook.ofDay(day, now),
        done -> notebook.createDay(day, done));
  }

  /** Does the same for the note of a week, a month or a year. */
  private void openMissingPeriod(JournalPeriod period, Path missing) {
    openMissing(
        missing,
        new PeriodWords(messages, state.today()).full(period),
        now -> notebook.ofPeriod(period.kind(), period.dayOfNote(), now),
        done -> notebook.createPeriod(period.kind(), period.dayOfNote(), done));
  }

  private void openMissing(
      Path missing,
      String name,
      Function<SessionState, Optional<NotebookActions.OfDay>> find,
      Consumer<Runnable> create) {
    notes.openMissing(
        missing,
        name,
        new NoteActions.Future() {
          @Override
          public Optional<Passage> in(SessionState now) {
            return find.apply(now)
                .flatMap(found ->
                    found instanceof NotebookActions.OfDay.There there
                        ? Optional.of(there.passage())
                        : Optional.empty());
          }

          @Override
          public void create(Runnable done) {
            create.accept(done);
          }
        });
  }

  private static boolean isTold(SessionState state, UUID open) {
    return state.problems().stream().anyMatch(one -> one.open().equals(Optional.of(open)));
  }

  /**
   * Returns what leads to a case from the banner that says how it came to be. That one says more
   * than the banner of the page, which goes.
   */
  private List<Banner.Action> toProblem(UUID open) {
    if (!isTold(state, open)) {
      return List.of();
    }
    window.banners().clear(Banner.Subject.of(Banner.Subject.Kind.PROBLEMS));
    return List.of(
        leading.computeIfAbsent(
            open,
            _ ->
                new Banner.Action(
                    messages.text("banner.problems.show"), () -> go(new Problems()))));
  }

  /** The user has looked at a problem. What is left of the page keeps the keyboard. */
  private void checked(SessionProblem problem, Runnable failed) {
    session.settle(
        problem,
        ended -> {
          if (ended) {
            if (state.problems().isEmpty()) {
              window.banners().clear(Banner.Subject.Kind.PROBLEMS);
            }
            if (shown != null) {
              // The page is a new one, which scrolls: nothing is found in it before.
              shown.applyCss();
            }
            Node next = shown == null ? null : shown.lookup(".problem-checked");
            if (next == null) {
              focusContent();
            } else {
              next.requestFocus();
            }
          } else {
            failed.run();
          }
        });
  }

  private Place afterProblems() {
    return state.firstLaunch() ? new Found() : lastPage;
  }

  private List<ViewPreferences> views() {
    return Views.of(state.preferences());
  }

  /** The views as lines of the palette. */
  private List<PaletteItem> viewItems() {
    return views().stream()
        .map(view ->
            PaletteItem.ofView(
                messages.text("palette.view", ViewNames.of(view, state.preferences(), messages)),
                view.key(),
                () -> goAndFocus(new View(view.name()))))
        .toList();
  }

  private void showView(ViewPreferences view) {
    place = new View(view.name());
    lastList = place;
    lastPage = place;
    window.shownProperty().set(Optional.of(new WindowState.ShownView(view.name())));
    list.show(ListPage.Request.of(view, filter, state));
    show(filtered(ViewNames.of(view, state.preferences(), messages)), listPage);
  }

  private String filtered(String title) {
    return Stream.concat(Stream.of(title), filter.names(messages).stream())
        .collect(Collectors.joining(" · "));
  }

  private void showFile(Path path) {
    FileSnapshot file = state.content().files().get(path);
    if (file == null) {
      go(lastPage);
      return;
    }
    window.shownProperty().set(Optional.of(new WindowState.ShownFile(path)));
    outline.show(state, file);
    show(OutlinePage.title(state, path), null, outline.node());
  }

  /** Shows what is no view of the calendar, whose views the header chooses from. */
  private void show(String title, Node node) {
    show(title, null, node);
  }

  /** The title of a list goes on with the user. */
  private void titleCalendar() {
    window.showTitle(filtered(calendar.title(state.today())), command(calendar.kind()));
    shortenTitle();
  }

  /**
   * @param kind the view of the calendar that it is, or null
   */
  private void show(String title, CommandId kind, Node node) {
    Optional<PaneHost> host =
        hosts.stream().filter(page -> page.node() == node && page.hasPane()).findFirst();
    window.showTitle(title, kind);
    window.showWidth(
        node == calendarPage && calendar.kind() != Period.Kind.LIST
                || node == journalPage
                || host.isPresent()
            ? MainWindow.PageWidth.WHOLE
            : MainWindow.PageWidth.TEXT);
    // A node that is put back would lose the focus and be styled again.
    if (node != shown) {
      shown = node;
      inColumn = false;
      window.showContent(title, kind, node);
    }
    boolean narrowed =
        host.map(PaneHost::isNarrowed)
            .orElseGet(() ->
                Stream.of(
                        listPage,
                        search.node(),
                        foundPage.node(),
                        calendarPage,
                        dayPage.node(),
                        journalPage)
                    .anyMatch(node::equals));
    filterLine.show(narrowed ? filter.tags() : TagFilter.NONE);
    listed.set(node == listPage);
    searching.set(node == search.node());
    onFoundPage.set(node == foundPage.node());
    editing.set(isInText());
    outlined.set(node == outline.node() && outline.outline().isVisible());
    updateSelected();
  }

  /** Marks a file in all the groups that say how it is opened only by where it is. */
  private static void markFile(Set<SidebarItem.Key> keys, Path file) {
    keys.add(new SidebarItem.Note(file));
    for (KeptPlaces.Opening opening : KeptPlaces.Opening.values()) {
      keys.add(new SidebarItem.Pinned(new KeptPlaces.Place(file, opening)));
      keys.add(new SidebarItem.Recent(new KeptPlaces.Place(file, opening)));
    }
  }

  /** The files that the user reads or edits now. */
  private Set<Path> textsInSight() {
    if (!(state.phase() instanceof Ready)) {
      return Set.of();
    }
    return switch (place) {
      case File(Path path) -> Set.of(path);
      case PanePlace pane -> pane.host(this).file().map(Set::of).orElse(Set.of());
      case Editing _, DayNote _ -> notes.file().map(Set::of).orElse(Set.of());
      default -> Set.of();
    };
  }

  private void mark() {
    Set<SidebarItem.Key> keys = new HashSet<>();
    LocalDate day = null;
    if (state.phase() instanceof Ready) {
      switch (place) {
        case View(String name) -> keys.add(new SidebarItem.View(name));
        case Day(LocalDate chosen) -> day = chosen;
        case Calendar _ -> day = calendar.date();
        case DayNote(LocalDate chosen) -> {
          day = chosen;
          notes.file().map(SidebarItem.Note::new).ifPresent(keys::add);
        }
        case File(Path path) -> {
          markFile(keys, path);
          for (boolean writable : new boolean[] {true, false}) {
            keys.add(new SidebarItem.OrgFile(path, writable));
          }
        }
        case Problems _ ->
            state
                .content()
                .problems()
                .forEach(problem -> {
                  keys.add(new SidebarItem.BadFolder(problem.path(), SidebarItem.Section.FILES));
                  keys.add(new SidebarItem.BadFolder(problem.path(), SidebarItem.Section.NOTES));
                });
        case PanePlace pane -> {
          day = pane.date(this).orElse(null);
          pane.host(this).file().ifPresent(path -> markFile(keys, path));
        }
        case Editing _ -> {
          day = panePlace().flatMap(pane -> pane.date(this)).orElse(null);
          notes.file().ifPresent(path -> markFile(keys, path));
        }
        case Start _, Found _, Search _, Diagnostics _, Links _, Reminders _, Changes _ -> {}
      }
      filter.category().map(SidebarItem.Category::new).ifPresent(keys::add);
      filter.tags().tags().stream().map(SidebarItem.Tag::new).forEach(keys::add);
    }
    changes.setInSight(textsInSight());
    sidebar.mark(keys, Set.copyOf(filter.tags().without()));
    wikiPage.mark(keys);
    month.setCurrent(day);
  }
}
