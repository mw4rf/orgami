package orgami.app.session;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.session.SessionProblem.Kind;
import orgami.app.session.SessionState.Loading;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.WorkspaceContent.Places;
import orgami.app.write.Outcome;
import orgami.app.write.Writer;
import orgami.engine.diagnostics.WorkspaceDiagnostics;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.Questions;
import orgami.engine.ical.CalendarExport;
import orgami.engine.ical.CalendarFile;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DayNoteAgenda;
import orgami.engine.notes.DayNotes;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.CapturePreferences;
import orgami.engine.preferences.GitPreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.preferences.PreferencesEdit;
import orgami.engine.preferences.PreferencesResult;
import orgami.engine.preferences.ReminderPreferences.LeadTime;
import orgami.engine.preferences.SafetyPreferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.reminders.ReminderId;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.file.ImportOutcome;
import orgami.engine.settings.file.ImportPlan;
import orgami.engine.settings.file.SettingsFolder;
import orgami.engine.settings.file.SettingsPart;
import orgami.engine.settings.file.SettingsWriter;
import orgami.engine.sync.CommitMessage;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.GitSync;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.NewRepository;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncRequest;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;
import orgami.engine.sync.VersionName;
import orgami.engine.sync.VersionNames;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;
import orgami.engine.write.EntryIdentifiers;
import orgami.engine.write.OperationRequests;
import orgami.store.BackupReader;
import orgami.store.ChangeDetector;
import orgami.store.ExportFile;
import orgami.store.FileContent;
import orgami.store.FileSnapshot;
import orgami.store.JournaledWrite;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.OpenCases;
import orgami.store.OrgText;
import orgami.store.PortableName;
import orgami.store.Refusal;
import orgami.store.Retention;
import orgami.store.Scheduler;
import orgami.store.Settled;
import orgami.store.StartUp;
import orgami.store.WakeUpSource;
import orgami.store.Workspace;
import orgami.store.WorkspaceFolder;
import orgami.store.WorkspaceSettings;
import orgami.store.WorkspaceSnapshot;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;

/**
 * The preferences and the workspace that the application has open. It reads them, follows what
 * other programs change in the files, and publishes each {@link SessionState} to the interface. Org
 * files are written by its {@link #writer} alone; the only other files it writes are {@code
 * preferences.toml}, when the user chooses a folder, saves a search or changes a preference, and
 * the settings of the application directory, when the user imports or restores them.
 *
 * <p>Its methods return at once and may be called on any thread. The work is done by one thread of
 * the session, which hands the reading and the parsing of files to the executor of the {@link
 * Environment}. {@link #stateProperty} belongs to the JavaFX Application Thread and changes nowhere
 * else.
 */
public final class Session implements AutoCloseable {
  private static final Log LOG = Log.of(Session.class);
  private static final Duration DAY_CHECK = Duration.ofMinutes(1);

  /** How long a change of the preferences must last: an editor may write a file in two steps. */
  private static final Duration SETTLED = Duration.ofMillis(300);

  /** How long the journal may take to list the writes for the words of a commit. */
  private static final Duration LONGEST_ANSWER = Duration.ofSeconds(10);

  /** Where git is found under some preferences. */
  private record Git(
      GitEnvironment.Source source, Optional<Path> executable, GitEnvironment environment) {}

  /** A workspace that is open, with what was made of its files. For the thread of the session. */
  private final class Opened {
    private final Workspace workspace;
    private final ChangeDetector detector;
    private final List<Path> roots;
    private final SettingsReader reader;
    private final Places places;

    /** Whether the workspace has news that the session will look at. */
    private final AtomicBoolean news = new AtomicBoolean();

    private final LoadingCount count = new LoadingCount();

    /** What was published last; null before the first time. */
    private WorkspaceSnapshot shown;

    private Map<Path, Indexed> files = Map.of();
    private Optional<WorkspaceDiagnostics> diagnostics = Optional.empty();
    private Optional<WorkspaceAgenda> agenda = Optional.empty();

    /** The same with the tasks of the notes of the days, if the preferences want them. */
    private Optional<DayNoteAgenda> dayNotes = Optional.empty();

    /** What is wrong in the file of the preferences, which may have changed since. */
    private List<PreferenceProblem> preferenceProblems;

    private Preferences preferences;

    /** Whether the preferences it was opened with can be relied on to write. */
    private final boolean writes;

    /** Empty until the one of the folders opened before has finished, and if nothing is written. */
    private Optional<WriteCoordinator> coordinator = Optional.empty();

    Opened(
        List<Path> roots,
        Preferences preferences,
        List<PreferenceProblem> problems,
        boolean writes) {
      this.preferenceProblems = problems;
      this.writes = writes;
      WorkspacePreferences wanted = preferences.workspace();
      this.roots = roots;
      this.preferences = preferences;
      this.reader = new SettingsReader(preferences);
      this.places = Places.of(roots, wanted.areas());
      this.workspace =
          environment
              .writing()
              .opening()
              .open(
                  new WorkspaceSettings(
                      roots,
                      wanted.include(),
                      wanted.exclude(),
                      wanted.archives(),
                      wanted.maxFileSizeKb() * 1024L),
                  reader::syntax,
                  environment.loader());
      this.detector =
          new ChangeDetector(
              workspace,
              environment.timing().apply(wanted),
              Scheduler.on(thread),
              wakeUps(wanted.watch()));
      workspace.addListener(_ -> {
        if (!news.getAndSet(true)) {
          post(() -> show(this));
        }
      });
      workspace.addProgressListener(read -> {
        if (count.offer(read)) {
          post(() -> showProgress(this));
        }
      });
    }
  }

  /** What was made of a content; it stays valid as long as the store gives the same one. */
  private record Indexed(FileContent content, FileIndex index) {}

  private final Environment environment;
  private final PreferencesFile preferencesFile;
  private final SettingsTransfer settings;
  private final ReadOnlyObjectWrapper<SessionState> state;
  private final ReadOnlyObjectWrapper<Optional<PreferencesDocument>> document =
      new ReadOnlyObjectWrapper<>(this, "document", Optional.empty());
  private final ScheduledExecutorService thread =
      Executors.newSingleThreadScheduledExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-session").unstarted(work));

  /** Its thread ends when it has nothing to do, and the application does not stop before. */
  private final ExecutorService writes =
      new ThreadPoolExecutor(
          0,
          1,
          100,
          TimeUnit.MILLISECONDS,
          new LinkedBlockingQueue<>(),
          work -> Thread.ofPlatform().daemon(false).name("orgami-write").unstarted(work));

  private final Writer writer =
      new Writer(
          new Writer.Host() {
            @Override
            public void post(Runnable work) {
              Session.this.post(work);
            }

            @Override
            public void catchUp() {
              if (opened != null && opened.shown != null) {
                show(opened);
              }
            }

            @Override
            public Optional<FileSnapshot> current(Path file) {
              return opened == null ? Optional.empty() : opened.workspace.current().file(file);
            }

            @Override
            public void rescan() {
              if (opened != null) {
                opened.detector.rescan();
              }
            }
          },
          () -> clock().instant());

  private final Synchronisation synchronisation;
  private final Versions versions;
  private final ReadOnlyObjectWrapper<Optional<NeedsChoice>> conflict =
      new ReadOnlyObjectWrapper<>(this, "conflict", Optional.empty());
  private final Arrivals arrivals = new Arrivals();
  private final Reminders reminders;
  private final ReadOnlyObjectWrapper<ReminderState> due =
      new ReadOnlyObjectWrapper<>(this, "due", ReminderState.NONE);
  private final CompletableFuture<Void> closed = new CompletableFuture<>();

  // For the thread of the session.
  private CompletionStage<?> toolkit = CompletableFuture.completedStage(null);
  private final Connection connection = new Connection(this::post);
  private SessionState latest;

  /** Whether the session is being closed. */
  private boolean ending;

  /** Where git is found; null before it was needed. */
  private Git git;

  /** The choice that was shown last. */
  private Optional<NeedsChoice> shownConflict = Optional.empty();

  private Opened opened;

  /** For the folders that are open; null while none are. Read from any thread. */
  private volatile HistoryAccess history;

  /** Whether the preferences turned the wake-ups off when folders were opened last. */
  private boolean unwatched;

  /** Whether a change of the preferences is waited for to be complete. */
  private boolean settling;

  /** Completes when the last coordinator has let go of the application directory. */
  private CompletableFuture<Void> released = CompletableFuture.completedFuture(null);

  /** Makes a session that has read nothing yet. */
  public Session(Environment environment) {
    this.environment = environment;
    this.preferencesFile =
        new PreferencesFile(
            environment.dataDirectory(),
            environment::besidePreferences,
            environment.globalShortcut(),
            environment::arranged);
    this.settings = new SettingsTransfer(environment, preferencesFile);
    this.synchronisation =
        new Synchronisation(
            new Synchronisation.Host() {
              @Override
              public boolean post(Runnable work) {
                return Session.this.post(work);
              }

              @Override
              public CompletionStage<?> hold() {
                return writer.hold();
              }

              @Override
              public CompletionStage<?> resume() {
                return readAgain();
              }
            });
    this.versions =
        new Versions(
            synchronisation,
            clock(),
            new Versions.Host() {
              @Override
              public Versions.Place place() {
                return placeOfGit();
              }

              @Override
              public Runnable later(Runnable work, Duration delay) {
                return Session.this.later(work, delay);
              }

              @Override
              public void arrived(List<SyncResult.Arrival> brought) {
                arrivals.add(brought);
              }

              @Override
              public void tellArrivals() {
                arrivals.tell();
              }

              @Override
              public void show(Optional<NeedsChoice> choice) {
                if (!choice.equals(shownConflict)) {
                  shownConflict = choice;
                  Platform.runLater(() -> conflict.set(choice));
                }
              }
            });
    this.reminders =
        new Reminders(
            clock(),
            this::later,
            environment.lastSeen(),
            next -> Platform.runLater(() -> due.set(next)));
    this.latest =
        SessionState.starting(
            environment.today().get(), environment.arranged(Preferences.DEFAULTS));
    this.state = new ReadOnlyObjectWrapper<>(this, "state", latest);
  }

  /** The current state. To be read and listened to on the JavaFX Application Thread. */
  public ReadOnlyObjectProperty<SessionState> stateProperty() {
    return state.getReadOnlyProperty();
  }

  /**
   * Returns the section {@code ui} of preferences for the windows, which know no home directory:
   * with the path of the stylesheet that it means, and with the colours of a palette of the user in
   * place of its name. To be called on the JavaFX Application Thread.
   */
  public InterfacePreferences appearance(Preferences preferences) {
    InterfacePreferences ui = preferences.ui();
    return ui.withUserStylesheet(
            ui.userStylesheet().flatMap(environment::besidePreferences).map(Path::toString))
        .withPalette(state.get().palettes().shown(ui.palette()));
  }

  /** Whether the preferences that apply are those without any file. */
  public boolean hasDefaults() {
    return state.get().preferences().equals(environment.arranged(Preferences.DEFAULTS));
  }

  /** Whether the layout was given at the start, so that no preference changes it. */
  public boolean hasGivenLayout() {
    return environment.layout().isPresent();
  }

  /** Returns the directory of the application, where its preferences are; an absolute path. */
  public Path dataDirectory() {
    return environment.dataDirectory();
  }

  /** Returns the calendar files, and the folders of them, that preferences name. */
  public List<Path> calendarFiles(Preferences preferences) {
    return preferences.calendar().ics().stream()
        .flatMap(written -> environment.besidePreferences(written).stream())
        .distinct()
        .toList();
  }

  /** How often to look at what is no Org file, such as the preferences; no preference says it. */
  public Duration poll() {
    return environment.timing().apply(WorkspacePreferences.DEFAULTS).poll();
  }

  /** What writes the Org files. */
  public Writer writer() {
    return writer;
  }

  /** Where the synchronisations are. To be read on the JavaFX Application Thread. */
  public ReadOnlyObjectProperty<SyncState> syncProperty() {
    return synchronisation.stateProperty();
  }

  /**
   * Has someone told what each exchange brought from another machine, whoever asked for it: once
   * for each, in order, after the files were read again and before the state says that the run is
   * over. A run that received nothing tells nothing. On the JavaFX Application Thread, both.
   */
  public void setOnArrival(Consumer<SyncResult.Arrival> receiver) {
    arrivals.to(receiver);
  }

  /**
   * What exchanges brought and nobody was told, because the window was gone; each is given once. To
   * be asked when the session is {@link #closed}. From any thread.
   */
  public List<SyncResult.Arrival> untoldArrivals() {
    return arrivals.take();
  }

  /**
   * What reads the versions of the notes in the folder that is open; empty while none is. From any
   * thread.
   */
  public Optional<HistoryAccess> history() {
    return Optional.ofNullable(history);
  }

  /**
   * The conflict that waits for a choice of the user, as it was found last; empty if there is none.
   * It stays while commits are made, and is another one once the two sides were compared again. To
   * be read and listened to on the JavaFX Application Thread.
   */
  public ReadOnlyObjectProperty<Optional<NeedsChoice>> conflictProperty() {
    return conflict.getReadOnlyProperty();
  }

  /**
   * Makes the merge that needs a choice, then sends it if the preferences send at all. Writes are
   * refused while the files change, as in any merge. Waits for the end of what git does now.
   *
   * @param sides those of the {@link NeedsChoice} that the user has seen; if one has moved since,
   *     nothing is merged and the end is {@link SyncFailure#STALE}: {@link #rehearseAgain} then
   * @param resolutions one for each file in conflict, by its {@link
   *     orgami.engine.sync.ConflictedFile#path}
   * @param done receives the end of the merge and of the send as one, on the JavaFX Application
   *     Thread, after {@link #conflictProperty} has changed. Under a dry run nothing is started and
   *     it is {@link SyncFailure#DRY_RUN}; {@link SyncFailure#INTERRUPTED} if no git can run at
   *     all. Never called if the session is closed meanwhile
   */
  public void resolveConflict(
      NeedsChoice.Sides sides, Map<String, FileResolution> resolutions, Consumer<SyncResult> done) {
    Map<String, FileResolution> all = Map.copyOf(resolutions);
    post(
        () -> versions.resolve(sides, all, result -> Platform.runLater(() -> done.accept(result))));
  }

  /**
   * Receives now and compares the two sides again, whatever is due. A conflict that is none any
   * more is merged. Waits for the end of what git does now.
   *
   * @param done receives the choice that waits then, on the JavaFX Application Thread: the one
   *     before if the remote is not reached or if git may not run. Never called if the session is
   *     closed meanwhile
   */
  public void rehearseAgain(Consumer<Optional<NeedsChoice>> done) {
    post(() -> versions.rehearse(choice -> Platform.runLater(() -> done.accept(choice))));
  }

  /**
   * Makes a version of the folder as it is now, under words of the user, and also if nothing has
   * changed. It holds no write, and goes to the remote with the next exchange. Waits for the end of
   * what git does now.
   *
   * @param done receives the end on the JavaFX Application Thread, after {@link #syncProperty} has
   *     changed. Never called if the session is closed meanwhile
   */
  public void mark(VersionName name, Consumer<Marking> done) {
    post(() -> versions.mark(name, marking -> Platform.runLater(() -> done.accept(marking))));
  }

  /** What asks the user for ssh while git runs; empty if nothing does. */
  public Optional<Questions> questions() {
    return environment.git().questions();
  }

  /** Where the check of the connection is. To be read on the JavaFX Application Thread. */
  public ReadOnlyObjectProperty<ConnectionState> connectionProperty() {
    return connection.stateProperty();
  }

  /** The reminders that are due. To be read on the JavaFX Application Thread. */
  public ReadOnlyObjectProperty<ReminderState> remindersProperty() {
    return due.getReadOnlyProperty();
  }

  /**
   * Records that the user has looked at a case that orgami cannot end by itself: it is not told any
   * more, now or at the next start. No Org file is touched. With a dry run it is refused, as every
   * record of a change.
   *
   * @param problem one that is {@link SessionProblem#open}
   * @param done receives, on the JavaFX Application Thread, whether it is told no more
   */
  public void settle(SessionProblem problem, Consumer<Boolean> done) {
    UUID identifier = problem.open().orElseThrow();
    Consumer<Boolean> answer = ended -> Platform.runLater(() -> done.accept(ended));
    post(() -> {
      Opened current = opened;
      if (current == null
          || current.coordinator.isEmpty()
          || latest.preferences().safety().dryRun()) {
        answer.accept(false);
        return;
      }
      current
          .coordinator
          .get()
          .settle(identifier)
          .thenAccept(result ->
              post(() -> {
                boolean ended = result != Settled.NOT_RECORDED;
                if (ended && current == opened) {
                  publish(
                      latest.with(
                          latest.problems().stream()
                              .filter(one -> !one.open().equals(problem.open()))
                              .toList()));
                }
                answer.accept(ended);
              }));
    });
  }

  /** Takes reminders off those that are due until some time from now; no Org file is written. */
  public void putOffReminders(Collection<ReminderId> reminders, LeadTime time) {
    List<ReminderId> all = List.copyOf(reminders);
    post(() -> this.reminders.putOff(all, time));
  }

  /** Takes reminders off those that are due, for good; no Org file is written. */
  public void dismissReminders(Collection<ReminderId> dismissed) {
    List<ReminderId> all = List.copyOf(dismissed);
    post(() -> reminders.dismiss(all));
  }

  /**
   * Commits, receives and sends now, if the preferences turn git on and the user has not asked for
   * it already. Without a remote it commits only. The same is done by itself at the times of the
   * preferences (DEC-050).
   */
  public void synchronise() {
    post(versions::synchronise);
  }

  /** What git may work on now, by itself or because the user asks. */
  private Versions.Place placeOfGit() {
    if (opened == null || !environment.hasGit() || !opened.preferences.git().enabled()) {
      return new Versions.Place.Off();
    }
    if (opened.shown == null) {
      return new Versions.Place.NotYet();
    }
    if (!opened.writes || latest.hasInvalidPreferences()) {
      return new Versions.Place.Refused(SyncRecord.Reason.INVALID_PREFERENCES);
    }
    if (opened.preferences.safety().dryRun()) {
      return new Versions.Place.Refused(SyncRecord.Reason.DRY_RUN);
    }
    GitPreferences wanted = opened.preferences.git();
    Path repository = environment.expanded(wanted.repository());
    if (!repository.isAbsolute()) {
      return new Versions.Place.Refused(SyncRecord.Reason.RELATIVE_PATH);
    }
    GitSync sync = environment.git().with(gitEnvironment(wanted));
    SettingsReader reader = opened.reader;
    return new Versions.Place.Open(
        List.of(wanted, repository, opened.workspace.settings()),
        wanted,
        since ->
            new VersionTurn.Ground(
                wanted, sync, request(wanted, repository, writesSince(since)), reader));
  }

  /**
   * The writes of orgami since an instant, asked for when a commit needs them, or now if the
   * session ends: the coordinator answers nothing once it is shut down.
   */
  private Supplier<Optional<List<JournaledWrite>>> writesSince(Optional<Instant> since) {
    Optional<WriteCoordinator> coordinator = opened.coordinator;
    if (since.isEmpty() || coordinator.isEmpty()) {
      return Optional::empty;
    }
    Supplier<CompletableFuture<Optional<List<JournaledWrite>>>> ask =
        () -> coordinator.get().writesSince(since.get());
    CompletableFuture<Optional<List<JournaledWrite>>> asked = ending ? ask.get() : null;
    return () -> {
      try {
        return (asked == null ? ask.get() : asked)
            .get(LONGEST_ANSWER.toMillis(), TimeUnit.MILLISECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (ExecutionException | TimeoutException e) {
        LOG.warning("The writes are not known: {0}", LogValue.type(e));
      }
      return Optional.empty();
    };
  }

  private SyncRequest request(
      GitPreferences wanted,
      Path repository,
      Supplier<Optional<List<JournaledWrite>>> writesSinceTheLast) {
    WritePolicy policy = environment.writing().policy().apply(opened.preferences);
    return new SyncRequest(
        repository,
        wanted.pull(),
        wanted.push(),
        new CommitMessage(
            wanted.commitMessage(),
            () -> LocalDateTime.now(environment.writing().clock()),
            environment.hostName(),
            writesSinceTheLast),
        opened.workspace.settings(),
        opened.preferences.safety().dryRun(),
        files -> refused(policy, files));
  }

  /**
   * Looks at what an exchange with the remote of the preferences needs, if they turn git on and no
   * other check runs. It only reads. {@link #connectionProperty} has what it finds.
   */
  public void checkConnection() {
    post(() -> {
      GitPreferences wanted = latest.preferences().git();
      if (!wanted.enabled() || latest.hasInvalidPreferences()) {
        return;
      }
      GitEnvironment asked = gitEnvironment(wanted);
      connection.check(
          new Connection.Subject(
              wanted,
              environment.expanded(wanted.repository()),
              opened == null || !opened.writes || opened.preferences.safety().dryRun()
                  ? List.of()
                  : opened.workspace.settings().roots(),
              environment.git().runner(asked),
              asked));
    });
  }

  /**
   * Makes a repository, with one commit of the files of the workspace, in the folder of the
   * preferences; only if it is one of the workspace and in no repository. Only the user asks for
   * it.
   *
   * @param done called on the JavaFX Application Thread with the end; with nothing if the
   *     preferences do not allow a start, or if orgami made an error
   */
  public void createRepository(Consumer<Optional<NewRepository.Outcome>> done) {
    Consumer<Optional<NewRepository.Outcome>> end =
        outcome -> Platform.runLater(() -> done.accept(outcome));
    boolean asked =
        post(() -> {
          if (opened == null
              || opened.shown == null
              || !opened.writes
              || latest.hasInvalidPreferences()
              || !opened.preferences.git().enabled()) {
            end.accept(Optional.empty());
            return;
          }
          GitPreferences wanted = opened.preferences.git();
          Path folder = environment.expanded(wanted.repository());
          if (!folder.isAbsolute()
              || !Connection.isOneOf(folder, opened.workspace.settings().roots())) {
            end.accept(
                Optional.of(
                    new NewRepository.Outcome.Failed(false, SyncFailure.OUTSIDE_WORKSPACE)));
            return;
          }
          NewRepository maker = new NewRepository(environment.git().runner(gitEnvironment(wanted)));
          SyncRequest request = request(wanted, folder, Optional::empty);
          boolean started =
              synchronisation.run(
                  Optional.of(SyncStep.COMMIT),
                  listener -> maker.make(request, listener),
                  outcome -> {
                    synchronisation.publish(synchronisation.state().idle());
                    end.accept(outcome.result());
                    // What the last check found is no longer so, nor what the last look did.
                    checkConnection();
                    versions.forget();
                    versions.freed();
                    versions.check();
                  });
          if (!started) {
            end.accept(
                Optional.of(new NewRepository.Outcome.Failed(false, SyncFailure.ALREADY_RUNNING)));
          }
        });
    if (!asked) {
      end.accept(Optional.empty());
    }
  }

  /**
   * The one of every run of git, with what asks for ssh. The same as long as its two preferences
   * are, so that the shell is asked once. From any thread: what reads the versions of a note asks
   * for it too, and waits if the shell is being asked.
   */
  private synchronized GitEnvironment gitEnvironment(GitPreferences wanted) {
    GitEnvironment.Source source =
        switch (wanted.environment()) {
          case SHELL -> GitEnvironment.Source.SHELL;
          case INHERIT -> GitEnvironment.Source.INHERIT;
        };
    Optional<Path> executable =
        wanted.executable().isEmpty()
            ? Optional.empty()
            : Optional.of(environment.expanded(wanted.executable()));
    if (git == null || git.source() != source || !git.executable().equals(executable)) {
      GitEnvironment found = environment.gitPlaces().of(source, executable);
      git = new Git(source, executable, questions().map(found::with).orElse(found));
    }
    return git.environment();
  }

  /** The files that the preferences do not let anybody write now: a merge of git neither. */
  private static Set<Path> refused(WritePolicy policy, List<Path> files) {
    return files.stream()
        .filter(file -> policy.mayWrite(file, real(file)) instanceof WritePolicy.Answer.Refuse)
        .collect(Collectors.toSet());
  }

  /** With its links resolved; one that is not there yet has none. */
  private static Path real(Path file) {
    try {
      return file.toRealPath();
    } catch (IOException e) {
      return file;
    }
  }

  /**
   * Writes the calendar of the preferences, if they turn that on. Only the user asks for it.
   *
   * @param done called on the JavaFX Application Thread with the end, whatever it is
   */
  public void exportCalendar(Consumer<CalendarOutcome> done) {
    Consumer<CalendarOutcome> end = outcome -> Platform.runLater(() -> done.accept(outcome));
    if (!post(() -> export(end))) {
      end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.CLOSED));
    }
  }

  /**
   * Writes a report to a file that the user has just chosen.
   *
   * @param replace whether the user agreed to lose the file that is there
   * @param done called on the JavaFX Application Thread with the end, whatever it is
   */
  public void exportReport(
      Path file, boolean replace, byte[] content, Consumer<ReportOutcome> done) {
    Consumer<ReportOutcome> end = outcome -> Platform.runLater(() -> done.accept(outcome));
    if (!post(() -> exportReportNow(file, replace, content, end))) {
      end.accept(new ReportOutcome.NotStarted(ReportOutcome.Reason.CLOSED));
    }
  }

  /**
   * Writes every setting to a settings file that the user has just chosen. It is also possible
   * without a folder that is open, and in a dry run: no Org file is concerned.
   *
   * @param replace whether the user agreed to lose the file that is there
   * @param keeper that of the window, if there is one: it writes what waits first
   * @param done called on the JavaFX Application Thread with the end, whatever it is
   */
  public void exportSettings(
      Path file, boolean replace, Optional<Keeper> keeper, Consumer<SettingsOutcome> done) {
    aboutSettings(
        new SettingsOutcome.NotStarted(ReportOutcome.Reason.CLOSED),
        new SettingsOutcome.NotStarted(ReportOutcome.Reason.DEFECT),
        end -> exportSettingsNow(file, replace, keeper, end),
        done);
  }

  /**
   * Reads a settings file that the user has chosen, with the settings of this computer that it
   * would replace. Nothing is changed.
   *
   * @param done called on the JavaFX Application Thread, whatever is found
   */
  public void lookAtSettings(Path file, Consumer<SettingsLook> done) {
    aboutSettings(
        new SettingsLook.Refused(Phrase.of(Phrase.Kind.SESSION_CLOSED), List.of()),
        new SettingsLook.Refused(Phrase.of(Phrase.Kind.DEFECT), List.of()),
        end -> end.accept(settings.look(file)),
        done);
  }

  /**
   * Finds out what an import would change. Nothing is changed, and nothing is read: the disk is
   * only asked which paths are there. Calls are answered in their order.
   *
   * @param choice the parts that are wanted
   * @param roots the new place of folders of the workspace, by their path as the file has it
   * @param done receives the answer on the JavaFX Application Thread. Never called if the session
   *     is closed meanwhile
   */
  public void planImport(
      SettingsLook.Readable look,
      Set<SettingsPart> choice,
      Map<String, String> roots,
      Consumer<ImportPlan.Result> done) {
    Set<SettingsPart> parts = Set.copyOf(choice);
    Map<String, String> answers = Map.copyOf(roots);
    post(() -> {
      ImportPlan.Result result = settings.plan(look, parts, answers);
      Platform.runLater(() -> done.accept(result));
    });
  }

  /**
   * Replaces settings of this computer, and keeps those in force first. What the preferences then
   * say applies as after a change by hand. Nothing is written if the preferences are other ones
   * than when the file was looked at.
   *
   * @param keeper that of the window, if there is one; without it the files are changed themselves
   * @param done called on the JavaFX Application Thread with the end, whatever it is, after {@link
   *     #documentProperty} has changed
   */
  public void importSettings(
      ImportPlan plan, Optional<Keeper> keeper, Consumer<SettingsOutcome> done) {
    replaceSettings(keeper, () -> settings.carryOut(plan, keeper), done);
  }

  /**
   * Puts back the settings of before the last import, which it undoes: it is an import of the
   * newest copy that can be read, so that it can be undone in the same way. A palette that came
   * since stays.
   *
   * @param keeper as for {@link #importSettings}
   * @param done as for {@link #importSettings}
   */
  public void restoreSettings(Optional<Keeper> keeper, Consumer<SettingsOutcome> done) {
    replaceSettings(keeper, () -> settings.restore(keeper), done);
  }

  /**
   * Tells when the settings were kept that {@link #restoreSettings} would put back.
   *
   * @param done called on the JavaFX Application Thread; with nothing if there is no copy that can
   *     be read, or if the session is closed
   */
  public void formerSettings(Consumer<Optional<Instant>> done) {
    aboutSettings(
        Optional.empty(), Optional.empty(), end -> end.accept(settings.formerInstant()), done);
  }

  private void replaceSettings(
      Optional<Keeper> keeper,
      Supplier<SettingsOutcome> replacement,
      Consumer<SettingsOutcome> done) {
    aboutSettings(
        new SettingsOutcome.NotStarted(ReportOutcome.Reason.CLOSED),
        new SettingsOutcome.NotStarted(ReportOutcome.Reason.DEFECT),
        end -> replaceSettingsNow(keeper, replacement, end),
        done);
  }

  /**
   * Does work that concerns the settings on the thread of the session, and tells its end once on
   * the JavaFX Application Thread.
   *
   * @param defect told in place of an end if the work throws before it has said one
   */
  private <T> void aboutSettings(T closed, T defect, Consumer<Consumer<T>> work, Consumer<T> done) {
    AtomicBoolean told = new AtomicBoolean();
    Consumer<T> end =
        outcome -> {
          if (!told.getAndSet(true)) {
            Platform.runLater(() -> done.accept(outcome));
          }
        };
    boolean taken =
        post(() -> {
          try {
            work.accept(end);
          } catch (RuntimeException e) {
            end.accept(defect);
            throw e;
          }
        });
    if (!taken) {
      end.accept(closed);
    }
  }

  /**
   * Creates a folder for notes that is missing, once the user has agreed, with what is missing on
   * the way to it. The preferences must name it at the moment of the creation, whatever they said
   * when the user was asked.
   *
   * @param day the day that a daily note is for: the name of its file may have folders
   * @param done called on the JavaFX Application Thread with the end, whatever it is
   */
  public void createFolder(Path folder, LocalDate day, Consumer<FolderOutcome> done) {
    folder(folder, Optional.of(day), true, done);
  }

  /**
   * Creates a folder in one that is there, because the user wants it and whatever the preferences
   * name.
   *
   * @param done called on the JavaFX Application Thread with the end, whatever it is
   */
  public void newFolder(Path folder, Consumer<FolderOutcome> done) {
    folder(folder, Optional.empty(), true, done);
  }

  /**
   * Has a folder for notes that is there kept by the drive, before a note is made in it: an attempt
   * to create it may have failed halfway. As {@link #createFolder}, but creates nothing.
   */
  public void keepFolder(Path folder, LocalDate day, Consumer<FolderOutcome> done) {
    folder(folder, Optional.of(day), false, done);
  }

  /**
   * @param day what the preferences may name the folder for; nothing for a new one of any name
   */
  private void folder(
      Path folder, Optional<LocalDate> day, boolean creates, Consumer<FolderOutcome> done) {
    Consumer<FolderOutcome> end = outcome -> Platform.runLater(() -> done.accept(outcome));
    if (!post(() -> folderNow(folder, day, creates, end))) {
      end.accept(new FolderOutcome.NotStarted(ReportOutcome.Reason.CLOSED));
    }
  }

  /**
   * The file of the preferences as it was last read or written, valid or not; nothing as long as it
   * could not be read. To be read and listened to on the JavaFX Application Thread.
   */
  public ReadOnlyObjectProperty<Optional<PreferencesDocument>> documentProperty() {
    return document.getReadOnlyProperty();
  }

  /**
   * Changes the file of the preferences and nothing else in it than what is asked for; what it then
   * says applies as after a change by hand.
   *
   * @param seen the document that the changes refer to. If the file is another one by now, nothing
   *     is written.
   * @param done is told the outcome on the JavaFX Application Thread, after {@link
   *     #documentProperty} has changed
   */
  public void edit(
      PreferencesDocument seen, List<PreferencesChange> changes, Consumer<EditOutcome> done) {
    List<PreferencesChange> all = List.copyOf(changes);
    boolean taken =
        post(() -> {
          // Told whatever happens: the window of the preferences waits for it to close.
          EditOutcome outcome = new EditOutcome.Failed(Phrase.of(Phrase.Kind.DEFECT));
          try {
            outcome = edit(seen, all);
          } catch (IOException e) {
            LOG.warning("The preferences were not written: {0}", LogValue.type(e));
            outcome =
                new EditOutcome.Failed(
                    Phrase.of(
                        Phrase.Kind.FILE_FAILED,
                        Objects.requireNonNullElse(e.getMessage(), e.getClass().getSimpleName())));
          } finally {
            EditOutcome told = outcome;
            Platform.runLater(() -> done.accept(told));
          }
        });
    if (!taken) {
      Platform.runLater(
          () -> done.accept(new EditOutcome.Failed(Phrase.of(Phrase.Kind.SESSION_CLOSED))));
    }
  }

  /** Reads the preferences, then the files of the folders that they name. To be called once. */
  public void start() {
    start(CompletableFuture.completedStage(null));
  }

  /**
   * Does the same while JavaFX starts.
   *
   * @param toolkit completes when JavaFX can be used; nothing is published before
   */
  public void start(CompletionStage<?> toolkit) {
    post(() -> {
      this.toolkit = toolkit;
      begin();
    });
    thread.scheduleWithFixedDelay(
        () -> guarded(this::checkDay),
        DAY_CHECK.toMillis(),
        DAY_CHECK.toMillis(),
        TimeUnit.MILLISECONDS);
    long poll = poll().toMillis();
    thread.scheduleWithFixedDelay(
        () -> guarded(this::checkPreferences), poll, poll, TimeUnit.MILLISECONDS);
  }

  /**
   * Opens folders in place of those that are open, and writes them in the preferences. If that is
   * not possible, or if the application was started on a folder of its own, they are open until the
   * application stops.
   */
  public void open(List<Path> folders) {
    List<Path> roots = folders.stream().map(path -> path.toAbsolutePath().normalize()).toList();
    post(() -> choose(roots));
  }

  /**
   * Adds a view to the preferences, after those that the file has now. A state that has it follows,
   * once the files are read with it. To be called on the JavaFX Application Thread.
   *
   * @param done receives, on the same thread, why nothing was written, or nothing
   */
  public void saveView(ViewPreferences view, Consumer<Optional<Phrase>> done) {
    saveView(view, document.get().orElse(PreferencesDocument.EMPTY), true, done);
  }

  /**
   * @param again whether to add it to the other document if the file has changed: the end of the
   *     list is a place in any
   */
  private void saveView(
      ViewPreferences view,
      PreferencesDocument seen,
      boolean again,
      Consumer<Optional<Phrase>> done) {
    edit(
        seen,
        List.of(SavedView.added(seen, view)),
        outcome -> {
          switch (outcome) {
            case EditOutcome.Written _ -> done.accept(Optional.empty());
            case EditOutcome.Outdated(PreferencesDocument now) when again ->
                saveView(view, now, false, done);
            case EditOutcome.Outdated _ ->
                done.accept(Optional.of(Phrase.of(Phrase.Kind.CHANGED_MEANWHILE)));
            case EditOutcome.Refused(Phrase reason, _) -> done.accept(Optional.of(reason));
            case EditOutcome.Failed(Phrase reason) -> done.accept(Optional.of(reason));
          }
        });
  }

  /** Gives the time that changes record. */
  public Clock clock() {
    return environment.writing().clock();
  }

  /** Returns what a leading {@code ~} stands for in the preferences and in the files. */
  public Path home() {
    return environment.home();
  }

  /** Looks for changes now, for instance because the window received the focus. */
  public void refresh() {
    post(() -> {
      checkDay();
      checkPreferences();
      reminders.wake();
      if (opened != null) {
        opened.detector.rescan();
      }
      versions.wake();
    });
  }

  /** Looks for changes after a problem, whether or not something seems to have changed. */
  public void retry() {
    post(() -> {
      boolean unusable = latest.hasInvalidPreferences() || has(Kind.PREFERENCES_UNREADABLE);
      if (opened == null) {
        begin();
        return;
      }
      if (unusable) {
        readPreferences();
      }
      opened.detector.rescan();
    });
  }

  /**
   * Stops following the files. Nothing is published any more. What was submitted to the coordinator
   * is still written; then the last version is made and sent, as far as the preferences want that
   * by itself and in the time that they give (CONFIG.md §17). What is not sent waits for the next
   * start.
   */
  @Override
  public void close() {
    post(() -> {
      reminders.close();
      // Nobody is there to answer, and git would wait.
      questions().ifPresent(Questions::close);
      connection.close();
      ending = true;
      Optional<Versions.Farewell> last = versions.close();
      leave();
      CompletableFuture.allOf(released, synchronisation.close().toCompletableFuture())
          .handle((_, _) -> last)
          .thenCompose(farewell ->
              farewell
                  .map(Versions.Farewell::begin)
                  .orElseGet(() -> CompletableFuture.completedStage(null)))
          .whenComplete((_, _) -> {
            writes.shutdown();
            // What was to be done later is cancelled by now, but would keep the thread until then.
            thread.shutdown();
            closed.complete(null);
          });
    });
    thread.shutdown();
  }

  /** Completes once the session is closed and another one may use the application directory. */
  public CompletionStage<Void> closed() {
    return closed.copy();
  }

  // --- On the thread of the session ------------------------------------------

  private EditOutcome edit(PreferencesDocument seen, List<PreferencesChange> changes)
      throws IOException {
    if (!preferencesFile.isKnown(preferencesFile.peek())) {
      readPreferences();
      return new EditOutcome.Outdated(preferencesFile.document());
    }
    if (!preferencesFile.document().equals(seen)) {
      return new EditOutcome.Outdated(preferencesFile.document());
    }
    return switch (preferencesFile.edit(changes)) {
      case PreferencesEdit.Refused(Phrase reason, List<PreferenceProblem> problems) ->
          new EditOutcome.Refused(reason, problems);
      case PreferencesEdit.Done done -> {
        publishDocument();
        if (opened == null) {
          begin();
        } else {
          apply(preferencesFile.loaded(done));
        }
        yield new EditOutcome.Written(preferencesFile.document());
      }
    };
  }

  private void publishDocument() {
    Optional<PreferencesDocument> known = Optional.of(preferencesFile.document());
    toolkit.toCompletableFuture().join();
    Platform.runLater(() -> document.set(known));
  }

  private void begin() {
    // Folders chosen while the preferences could not be used stay open.
    Optional<List<Path>> named =
        environment
            .workspace()
            .map(List::of)
            .or(() -> Optional.ofNullable(opened).map(current -> current.roots));
    PreferencesFile.Loaded loaded;
    try {
      loaded = preferencesFile.read();
      publishDocument();
    } catch (IOException e) {
      SessionState failed =
          latest.with(List.of(new SessionProblem(Kind.PREFERENCES_UNREADABLE, e.getMessage())));
      named.ifPresentOrElse(
          roots -> openFolders(roots, failed), () -> publish(failed.with(new NoWorkspace())));
      return;
    }
    SessionState known = with(loaded.result(), List.of(), false);
    if (environment.workspace().isPresent()) {
      openFolders(named.get(), known);
    } else if (loaded.roots().isPresent()) {
      openFolders(loaded.roots().get().stream().map(environment::expanded).toList(), known);
    } else if (named.isPresent()) {
      openFolders(named.get(), known);
    } else {
      publish(known.with(new NoWorkspace()));
    }
  }

  private void choose(List<Path> roots) {
    boolean first = opened == null;
    SessionState known = latest.with(List.of());
    if (environment.workspace().isEmpty()) {
      try {
        known = with(preferencesFile.saveRoots(roots).result(), List.of(), first);
        publishDocument();
      } catch (IOException e) {
        LOG.warning("The preferences were not written: {0}", LogValue.type(e));
        known = latest.with(List.of(new SessionProblem(Kind.NOT_SAVED, e.getMessage())));
      }
    }
    openFolders(
        roots,
        new SessionState(
            known.phase(),
            known.preferences(),
            known.preferenceProblems(),
            known.problems(),
            known.content(),
            known.today(),
            first,
            known.palettes()));
  }

  private SessionState with(
      PreferencesResult result, List<SessionProblem> problems, boolean firstLaunch) {
    return new SessionState(
        latest.phase(),
        result.preferences(),
        result.problems(),
        problems,
        latest.content(),
        latest.today(),
        firstLaunch,
        latest.palettes());
  }

  private void openFolders(List<Path> roots, SessionState known) {
    boolean unread =
        has(known, Kind.PREFERENCES_UNREADABLE)
            || has(Kind.PREFERENCES_UNREADABLE) && has(known, Kind.NOT_SAVED);
    leave();
    writer.forgetSteps();
    reminders.forget();
    opened =
        new Opened(
            roots,
            known.preferences(),
            known.preferenceProblems(),
            !unread && !known.hasInvalidPreferences());
    prepareWrites(opened);
    publish(known.with(new Loading(0, 0), WorkspaceContent.EMPTY));
    startReading();
  }

  private void startReading() {
    opened.detector.start();
    // The detector keeps trying and tells nobody.
    Opened current = opened;
    current
        .workspace
        .refresh()
        .whenComplete((_, failure) -> {
          if (failure != null) {
            post(() -> {
              if (current == opened) {
                fail(failure instanceof CompletionException ? failure.getCause() : failure);
              }
            });
          }
        });
  }

  /** Whoever turns them on again asks for what was given up, too. A dry run has them as well. */
  private WakeUpSource wakeUps(boolean wanted) {
    boolean again = unwatched;
    unwatched = !wanted;
    return wanted ? environment.wakeUps().source(again) : WakeUpSource.NONE;
  }

  /** Closes what is open. */
  private void leave() {
    writer.close();
    reminders.pause();
    if (opened != null) {
      opened.detector.close();
      opened.coordinator.ifPresent(coordinator -> released = coordinator.shutDown());
      opened = null;
      history = null;
    }
  }

  // --- Preferences that change while the application runs ---------------------

  private void checkPreferences() {
    if (settling || latest.phase() instanceof SessionState.Starting) {
      return;
    }
    try {
      Optional<byte[]> content = preferencesFile.peek();
      if (!preferencesFile.isKnown(content)) {
        settling = true;
        applyWhenSettled(content);
      } else if (has(Kind.PREFERENCES_UNREADABLE)) {
        readPreferences();
      } else {
        PreferencesFile.Looks looks = preferencesFile.look();
        if (preferencesFile.isOther(looks)) {
          settling = true;
          followWhenSettled(looks);
        }
      }
    } catch (IOException e) {
      unreadable(e);
    }
  }

  /**
   * What the preferences say of a palette and of the user's stylesheet, and how these look, comes
   * with them.
   */
  private void followWhenSettled(PreferencesFile.Looks seen) {
    thread.schedule(
        () ->
            guarded(() -> {
              settling = false;
              PreferencesFile.Looks now = preferencesFile.look();
              if (!now.equals(seen)) {
                settling = true;
                followWhenSettled(now);
              } else if (preferencesFile.isOther(now)) {
                readPreferences();
              }
            }),
        SETTLED.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  private void applyWhenSettled(Optional<byte[]> seen) {
    thread.schedule(
        () ->
            guarded(() -> {
              settling = false;
              try {
                Optional<byte[]> now = preferencesFile.peek();
                if (!PreferencesFile.same(seen, now)) {
                  settling = true;
                  applyWhenSettled(now);
                } else if (!preferencesFile.isKnown(now)) {
                  readPreferences();
                }
              } catch (IOException e) {
                unreadable(e);
              }
            }),
        SETTLED.toMillis(),
        TimeUnit.MILLISECONDS);
  }

  private void readPreferences() {
    if (opened == null) {
      begin();
      return;
    }
    try {
      PreferencesFile.Loaded loaded = preferencesFile.read();
      publishDocument();
      apply(loaded);
    } catch (IOException e) {
      unreadable(e);
    }
  }

  /**
   * Goes on with other preferences. What is shown stays in sight until the files are read with
   * them. A file with errors changes nothing but the list of its problems, and nothing is written
   * until they are corrected (plan/CONFIG.md §1).
   */
  private void apply(PreferencesFile.Loaded loaded) {
    latest =
        latest.with(
            latest.problems().stream()
                .filter(problem ->
                    problem.kind() != Kind.PREFERENCES_UNREADABLE
                        && problem.kind() != Kind.NOT_SAVED)
                .toList());
    PreferencesResult result = loaded.result();
    List<Path> roots =
        environment
            .workspace()
            .map(List::of)
            .or(() ->
                loaded.roots().map(named -> named.stream().map(environment::expanded).toList()))
            .orElse(opened.roots);
    if (result.hasErrors()
        || opened.writes
            && roots.equals(opened.roots)
            && result.preferences().equals(opened.preferences)) {
      opened.preferenceProblems = result.problems();
      writer.obstruct(
          result.hasErrors()
              ? Optional.of(Outcome.Obstacle.INVALID_PREFERENCES)
              : Optional.empty());
      publish(latest.with(latest.preferences(), result.problems()));
      versions.check();
      return;
    }
    if (opened.writes
        && opened.shown != null
        && roots.equals(opened.roots)
        && forFiles(result.preferences()).equals(forFiles(opened.preferences))) {
      // What was made of the files stands, and so does what writes them.
      opened.preferences = result.preferences();
      opened.preferenceProblems = result.problems();
      writer.obstruct(Optional.empty());
      writer.follow(result.preferences().edit());
      publish(latest.with(result.preferences(), result.problems()));
      return;
    }
    boolean elsewhere = !roots.equals(opened.roots);
    leave();
    if (elsewhere) {
      writer.forgetSteps();
      reminders.forget();
    }
    opened = new Opened(roots, result.preferences(), result.problems(), true);
    prepareWrites(opened);
    startReading();
  }

  /** Returns the preferences without those of the interface, which change nothing in a file. */
  private static Preferences forFiles(Preferences preferences) {
    Preferences none = Preferences.DEFAULTS;
    return new Preferences(
        preferences.workspace(),
        preferences.todo(),
        preferences.checkboxes(),
        preferences.tags(),
        preferences.priorities(),
        preferences.log(),
        preferences.clock(),
        preferences.format(),
        preferences.durations(),
        preferences.ids(),
        preferences.startup(),
        none.dates(),
        preferences.properties(),
        preferences.agenda(),
        preferences.views(),
        none.lists(),
        ofQueries(preferences.search()),
        none.commandPalette(),
        none.edit(),
        preferences.projects(),
        forFiles(preferences.capture()),
        preferences.refile(),
        preferences.archive(),
        none.attach(),
        preferences.notes(),
        none.links(),
        preferences.reminders(),
        preferences.notifications(),
        none.menuBar(),
        preferences.git(),
        none.history(),
        preferences.ical(),
        none.report(),
        none.calendar(),
        preferences.safety(),
        preferences.emacs(),
        none.ui(),
        none.editor(),
        preferences.diagnostics(),
        none.shortcuts());
  }

  /**
   * Returns the preferences of capture with those that say what a new entry is and where it goes. A
   * capture that was rehearsed with others must not be written (plan/SAFETY.md §1), so a key is
   * left out here only if it never reaches a file.
   */
  private static CapturePreferences forFiles(CapturePreferences capture) {
    CapturePreferences none = CapturePreferences.DEFAULTS;
    return new CapturePreferences(
        capture.position(),
        capture.askedPosition(),
        capture.defaultTemplate(),
        capture.defaultKeyword(),
        capture.defaultTags(),
        // These two choose the file of an entry whose place the user has not said.
        capture.suggest(),
        capture.recentCount(),
        none.after(),
        none.keepDraft(),
        none.showPreview(),
        capture.templates());
  }

  /** What counts in a text is said of every query: of the reminders and the calendar as well. */
  private static SearchPreferences ofQueries(SearchPreferences search) {
    SearchPreferences none = SearchPreferences.DEFAULTS;
    return new SearchPreferences(
        none.groupBy(), none.kind(), none.preview(), search.letterCase(), search.ignoreAccents());
  }

  private boolean has(Kind kind) {
    return has(latest, kind);
  }

  private static boolean has(SessionState state, Kind kind) {
    return state.problems().stream().anyMatch(problem -> problem.kind() == kind);
  }

  private void unreadable(IOException e) {
    if (!has(Kind.PREFERENCES_UNREADABLE)) {
      List<SessionProblem> problems = new ArrayList<>(latest.problems());
      problems.add(new SessionProblem(Kind.PREFERENCES_UNREADABLE, e.getMessage()));
      publish(latest.with(problems));
    }
  }

  // --- Writing ----------------------------------------------------------------

  /**
   * Without valid preferences nothing is written, and no coordinator is opened: it would remove
   * backups that the user may have asked to keep for longer than the defaults say.
   */
  private void prepareWrites(Opened current) {
    // The versions are read with the git that the exchanges use; it is looked for at the first
    // read.
    GitPreferences ofGit = current.preferences.git();
    history =
        new HistoryAccess(
            directory -> environment.history().apply(directory, gitEnvironment(ofGit)),
            new BackupReader(current.workspace, Optional.of(environment.dataDirectory())),
            new VersionNames(ofGit.commitMessage()));
    Preferences preferences = current.preferences;
    Environment.Writing writing = environment.writing();
    writer.prepare(
        preferences,
        new OperationRequests(
            preferences,
            writing.clock(),
            new EntryIdentifiers(
                UUID::randomUUID,
                preferences,
                id -> !latest.content().index().withId(id).isEmpty())),
        current.writes ? Optional.empty() : Optional.of(Outcome.Obstacle.INVALID_PREFERENCES));
    if (!current.writes) {
      return;
    }
    // One coordinator at a time has the application directory.
    released.whenComplete((_, _) ->
        post(() -> {
          if (current != opened) {
            return;
          }
          SafetyPreferences safety = preferences.safety();
          WriteCoordinator coordinator =
              WriteCoordinator.open(
                  current.workspace,
                  environment.dataDirectory(),
                  new Retention(safety.backupKeepDays(), safety.backupKeepCount()),
                  writing.policy().apply(preferences),
                  writes);
          current.coordinator = Optional.of(coordinator);
          coordinator.setOnOpenCases(cases ->
              post(() -> {
                if (current == opened) {
                  follow(cases);
                }
              }));
          writer.open(coordinator);
          coordinator
              .started()
              .thenAccept(found ->
                  post(() -> {
                    if (current == opened) {
                      report(found);
                    }
                  }));
        }));
  }

  /**
   * Tells what the coordinator has found, in place of what one before it had. A crash may damage
   * the end of the journal: no news.
   */
  private void report(StartUp found) {
    // What was lost is on record as such from now on, and so is told once.
    List<SessionProblem> problems =
        new ArrayList<>(
            latest.problems().stream()
                .filter(problem -> !problem.kind().isOfWrites() || problem.kind().isToldOnce())
                .toList());
    found
        .obstacle()
        .ifPresent(obstacle ->
            problems.add(
                switch (obstacle) {
                  case Refusal.OtherInstance(OptionalLong process) ->
                      new SessionProblem(
                          Kind.OTHER_INSTANCE,
                          process.isPresent() ? Long.toString(process.getAsLong()) : "?");
                  case Refusal.WorkspaceReadOnly(_, String detail) ->
                      new SessionProblem(Kind.WRITES_BLOCKED, detail);
                  default ->
                      new SessionProblem(Kind.WRITES_BLOCKED, obstacle.getClass().getSimpleName());
                }));
    found.interrupted().stream().flatMap(write -> problem(write).stream()).forEach(problems::add);
    found.halfPairs().stream().map(Session::problem).forEach(problems::add);
    for (StartUp.Stopped command : found.stopped()) {
      // Of one that this run has begun, in a folder that was closed since, the writer tells.
      if (!writer.hasBegun(command.command())) {
        String files =
            command.files().stream()
                .map(file -> file.file().toString())
                .collect(Collectors.joining(", "));
        problems.add(
            new SessionProblem(
                Kind.COMMAND_STOPPED, files, Optional.of(command), Optional.empty()));
      }
    }
    found
        .lostRecord()
        .ifPresent(
            file -> problems.add(new SessionProblem(Kind.COMMAND_UNREADABLE, file.toString())));
    found
        .problems()
        .forEach(problem -> problems.add(new SessionProblem(Kind.SAFETY_FILES, problem)));
    if (!problems.equals(latest.problems())) {
      publish(latest.with(problems));
    }
  }

  /**
   * Tells what waits for the word of the user, by whatever write it was left. What is told already
   * stays where it is, and what has ended otherwise goes.
   */
  private void follow(OpenCases cases) {
    List<SessionProblem> open =
        Stream.concat(
                cases.interrupted().stream().flatMap(write -> problem(write).stream()),
                cases.halfPairs().stream().map(Session::problem))
            .toList();
    List<SessionProblem> problems =
        new ArrayList<>(
            latest.problems().stream()
                .filter(problem -> problem.open().isEmpty() || open.contains(problem))
                .toList());
    open.stream().filter(problem -> !problems.contains(problem)).forEach(problems::add);
    if (!problems.equals(latest.problems())) {
      publish(latest.with(problems));
    }
  }

  private static Optional<SessionProblem> problem(StartUp.Interrupted write) {
    String file = write.file().toString();
    return switch (write.conclusion()) {
      case WRITTEN -> Optional.empty();
      case NOT_WRITTEN -> Optional.of(new SessionProblem(Kind.WRITE_LOST, file));
      case CHANGED_ELSEWHERE ->
          Optional.of(
              SessionProblem.open(
                  Kind.WRITE_CHANGED_ELSEWHERE,
                  named(write) + write.backup().map(backup -> " (" + backup + ")").orElse(""),
                  write.transaction()));
      case IN_BOTH_PLACES ->
          Optional.of(
              SessionProblem.open(Kind.FILE_IN_BOTH_PLACES, named(write), write.transaction()));
      case UNDETERMINED -> Optional.of(new SessionProblem(Kind.WRITE_UNDETERMINED, file));
    };
  }

  private static SessionProblem problem(StartUp.HalfPair pair) {
    return SessionProblem.open(
        half(pair.operation()), pair.first() + ", " + pair.second(), pair.pair());
  }

  private static String named(StartUp.Interrupted write) {
    return write.file() + write.to().map(to -> ", " + to).orElse("");
  }

  /** Tells the pairs apart by the name of one of their two changes. */
  private static Kind half(String operation) {
    if (operation.startsWith("clock-")) {
      return Kind.HALF_CLOCKED;
    }
    return switch (operation) {
      case "ensure-id", "edit-body", "set-title" -> Kind.HALF_LINKED;
      case "undo" -> Kind.HALF_UNDONE;
      default -> Kind.HALF_MOVED;
    };
  }

  // --- The calendar -----------------------------------------------------------

  private void export(Consumer<CalendarOutcome> end) {
    if (opened == null || opened.shown == null || !opened.preferences.ical().enabled()) {
      end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.CLOSED));
      return;
    }
    if (!opened.writes || latest.hasInvalidPreferences()) {
      end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.INVALID_PREFERENCES));
      return;
    }
    Preferences preferences = opened.preferences;
    if (preferences.safety().dryRun()) {
      end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.DRY_RUN));
      return;
    }
    Path file = environment.expanded(preferences.ical().output());
    if (!file.isAbsolute() || file.getFileName() == null) {
      end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.INCOMPLETE_PATH));
      return;
    }
    List<FileOutline> files = latest.content().listedFiles();
    List<Path> roots = opened.roots;
    Workspace workspace = opened.workspace;
    CompletableFuture.supplyAsync(
            () -> CalendarExport.of(files, roots, preferences, environment.writing().clock()),
            environment.loader())
        .whenComplete((export, failure) -> {
          if (failure != null) {
            end.accept(defect(failure));
            return;
          }
          switch (export) {
            case CalendarExport.Disabled _ ->
                end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.CLOSED));
            case CalendarExport.InvalidQuery(var error) ->
                end.accept(new CalendarOutcome.InvalidQuery(error));
            case CalendarExport.Calendar calendar -> {
              if (!post(() -> write(calendar, file, workspace, end))) {
                end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.CLOSED));
              }
            }
          }
        });
  }

  private void write(
      CalendarExport.Calendar calendar,
      Path file,
      Workspace workspace,
      Consumer<CalendarOutcome> end) {
    writer.besides(
        () -> {
          CompletableFuture<ExportFile.Outcome> written;
          try {
            written =
                CompletableFuture.supplyAsync(
                    () -> new CalendarFile(file).write(calendar, workspace.current()), writes);
          } catch (RejectedExecutionException e) {
            end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.CLOSED));
            return CompletableFuture.completedFuture(null);
          }
          return written.handle((outcome, failure) -> {
            end.accept(failure != null ? defect(failure) : ended(calendar, file, outcome));
            return null;
          });
        },
        () -> end.accept(new CalendarOutcome.NotStarted(CalendarOutcome.Reason.SYNCHRONISING)));
  }

  private static CalendarOutcome ended(
      CalendarExport.Calendar calendar, Path file, ExportFile.Outcome outcome) {
    return switch (outcome) {
      case ExportFile.Outcome.Written _ ->
          new CalendarOutcome.Exported(file, calendar.events(), calendar.unevaluated());
      case ExportFile.Outcome.Refused(var reason) -> new CalendarOutcome.Refused(file, reason);
      case ExportFile.Outcome.NotWritten _ -> new CalendarOutcome.Failed(file, true);
      case ExportFile.Outcome.NotConfirmed _ -> new CalendarOutcome.Failed(file, false);
    };
  }

  /** The message of an exception may hold content. */
  private static CalendarOutcome defect(Throwable failure) {
    Throwable cause = failure.getCause() == null ? failure : failure.getCause();
    LOG.error("The calendar was not exported: {0}", LogValue.type(cause));
    return new CalendarOutcome.NotStarted(CalendarOutcome.Reason.DEFECT);
  }

  // --- Reports and folders ----------------------------------------------------

  /** What keeps orgami from writing something else than an Org file. */
  private Optional<ReportOutcome.Reason> obstacle() {
    return opened == null || opened.shown == null
        ? Optional.of(ReportOutcome.Reason.CLOSED)
        : !opened.writes || latest.hasInvalidPreferences()
            ? Optional.of(ReportOutcome.Reason.INVALID_PREFERENCES)
            : opened.preferences.safety().dryRun()
                ? Optional.of(ReportOutcome.Reason.DRY_RUN)
                : Optional.empty();
  }

  private void folderNow(
      Path folder, Optional<LocalDate> day, boolean creates, Consumer<FolderOutcome> end) {
    Optional<ReportOutcome.Reason> obstacle = obstacle();
    if (obstacle.isPresent()) {
      end.accept(new FolderOutcome.NotStarted(obstacle.get()));
      return;
    }
    List<Path> roots = opened.workspace.settings().roots();
    NotePreferences notes = opened.preferences.notes();
    if (day.isPresent() && !NoteFolders.named(roots, notes, day.get()).contains(folder)) {
      end.accept(new FolderOutcome.NotNamed());
      return;
    }
    writer.besides(
        () -> {
          CompletableFuture<FolderOutcome> made;
          try {
            made =
                CompletableFuture.supplyAsync(
                    () ->
                        day.isEmpty() && isTaken(folder)
                            ? new FolderOutcome.Taken()
                            : makeFolder(folder, roots, creates),
                    writes);
          } catch (RejectedExecutionException e) {
            end.accept(new FolderOutcome.NotStarted(ReportOutcome.Reason.CLOSED));
            return CompletableFuture.completedFuture(null);
          }
          return made.handle((outcome, failure) -> {
            if (failure != null) {
              // The message of an exception may hold a path.
              Throwable cause = failure.getCause() == null ? failure : failure.getCause();
              LOG.error("The folder was not created: {0}", LogValue.type(cause));
            }
            end.accept(
                failure == null
                    ? outcome
                    : new FolderOutcome.NotStarted(ReportOutcome.Reason.DEFECT));
            return null;
          });
        },
        () -> end.accept(new FolderOutcome.NotStarted(ReportOutcome.Reason.SYNCHRONISING)));
  }

  /** Whether a folder, which may not exist, is or would be in the folder of orgami itself. */
  private boolean isInOwnFolder(Path folder) {
    try {
      Path own = environment.dataDirectory().toRealPath();
      for (Path at = folder; at != null; at = at.getParent()) {
        try {
          return at.toRealPath().startsWith(own);
        } catch (NoSuchFileException e) {
          // The first that exists on the way up tells where the others would be.
        }
      }
    } catch (IOException e) {
      // The store tells what is wrong with the folder.
    }
    return false;
  }

  /** What cannot be looked into is refused, or not, by the creation itself. */
  private static boolean isTaken(Path folder) {
    try (Stream<Path> beside = Files.list(folder.getParent())) {
      return beside.anyMatch(one -> PortableName.alike(one, folder));
    } catch (IOException | UncheckedIOException e) {
      return false;
    }
  }

  private FolderOutcome makeFolder(Path folder, List<Path> roots, boolean creates) {
    if (isInOwnFolder(folder)) {
      return new FolderOutcome.NotStarted(ReportOutcome.Reason.OWN_FOLDER);
    }
    WorkspaceFolder store = new WorkspaceFolder(roots);
    Optional<WorkspaceFolder.Outcome> end =
        creates ? Optional.of(store.create(folder)) : store.keep(folder);
    if (end.isEmpty()) {
      return new FolderOutcome.Missing();
    }
    return switch (end.get()) {
      case WorkspaceFolder.Outcome.Present _ -> new FolderOutcome.Present(folder);
      case WorkspaceFolder.Outcome.Refused(var reason) -> new FolderOutcome.Refused(reason);
      case WorkspaceFolder.Outcome.Failed _ -> new FolderOutcome.Failed();
    };
  }

  private void exportReportNow(
      Path file, boolean replace, byte[] content, Consumer<ReportOutcome> end) {
    Optional<ReportOutcome.Reason> obstacle = obstacle();
    if (obstacle.isPresent()) {
      end.accept(new ReportOutcome.NotStarted(obstacle.get()));
      return;
    }
    Workspace workspace = opened.workspace;
    writer.besides(
        () -> {
          CompletableFuture<ReportOutcome> written;
          try {
            written =
                CompletableFuture.supplyAsync(
                    () -> writeReport(file, replace, content, workspace), writes);
          } catch (RejectedExecutionException e) {
            end.accept(new ReportOutcome.NotStarted(ReportOutcome.Reason.CLOSED));
            return CompletableFuture.completedFuture(null);
          }
          return written.handle((outcome, failure) -> {
            if (failure != null) {
              // The message of an exception may hold a path.
              Throwable cause = failure.getCause() == null ? failure : failure.getCause();
              LOG.error("The report was not exported: {0}", LogValue.type(cause));
            }
            end.accept(
                failure == null
                    ? outcome
                    : new ReportOutcome.NotStarted(ReportOutcome.Reason.DEFECT));
            return null;
          });
        },
        () -> end.accept(new ReportOutcome.NotStarted(ReportOutcome.Reason.SYNCHRONISING)));
  }

  private ReportOutcome writeReport(
      Path file, boolean replace, byte[] content, Workspace workspace) {
    if (isOwn(file)) {
      return new ReportOutcome.NotStarted(ReportOutcome.Reason.OWN_FOLDER);
    }
    return switch (ExportFile.chosen(file, replace, workspace.settings())
        .write(content, workspace.current())) {
      case ExportFile.Outcome.Written _ -> new ReportOutcome.Exported(file);
      case ExportFile.Outcome.Refused(var reason) -> new ReportOutcome.Refused(file, reason);
      case ExportFile.Outcome.NotWritten _ -> new ReportOutcome.Failed(file, true);
      case ExportFile.Outcome.NotConfirmed _ -> new ReportOutcome.Failed(file, false);
    };
  }

  // --- The settings as a whole -------------------------------------------------

  private void exportSettingsNow(
      Path file, boolean replace, Optional<Keeper> keeper, Consumer<SettingsOutcome> end) {
    keeper.ifPresent(Keeper::writeWhatWaits);
    SettingsFolder.Found found;
    switch (settings.collect()) {
      case SettingsFolder.NotCollected why -> {
        end.accept(new SettingsOutcome.Refused(why.phrase(), why.problems()));
        return;
      }
      case SettingsFolder.Found good -> found = good;
    }
    byte[] content = SettingsWriter.write(found.file()).getBytes(StandardCharsets.UTF_8);
    Workspace workspace = opened == null ? noWorkspace() : opened.workspace;
    writer.besides(
        () -> {
          CompletableFuture<SettingsOutcome> written;
          try {
            written =
                CompletableFuture.supplyAsync(
                    () -> writeSettings(file, replace, content, found, workspace), writes);
          } catch (RejectedExecutionException e) {
            end.accept(new SettingsOutcome.NotStarted(ReportOutcome.Reason.CLOSED));
            return CompletableFuture.completedFuture(null);
          }
          return written.handle((outcome, failure) -> {
            if (failure != null) {
              // The message of an exception may hold a path.
              Throwable cause = failure.getCause() == null ? failure : failure.getCause();
              LOG.error("The settings were not exported: {0}", LogValue.type(cause));
            }
            end.accept(
                failure == null
                    ? outcome
                    : new SettingsOutcome.NotStarted(ReportOutcome.Reason.DEFECT));
            return null;
          });
        },
        () -> end.accept(new SettingsOutcome.NotStarted(ReportOutcome.Reason.SYNCHRONISING)));
  }

  /** One without a folder, which takes no file. */
  private Workspace noWorkspace() {
    return Workspace.open(
        new WorkspaceSettings(List.of(), List.of(), List.of(), List.of(), 0),
        new SettingsReader(latest.preferences())::syntax,
        environment.loader());
  }

  private SettingsOutcome writeSettings(
      Path file, boolean replace, byte[] content, SettingsFolder.Found found, Workspace workspace) {
    if (isOwn(file)) {
      return new SettingsOutcome.NotStarted(ReportOutcome.Reason.OWN_FOLDER);
    }
    return switch (ExportFile.chosen(file, replace, workspace.settings())
        .write(content, workspace.current())) {
      case ExportFile.Outcome.Written _ -> {
        Map<SettingsPart, Integer> counts = SettingsTransfer.counts(found.file());
        LOG.info("The settings were exported: {0} parts", LogValue.number(counts.size()));
        yield new SettingsOutcome.Exported(counts, found.palettes(), found.stylesheet());
      }
      case ExportFile.Outcome.Refused(var reason) -> new SettingsOutcome.NotExported(reason);
      case ExportFile.Outcome.NotWritten _ -> new SettingsOutcome.ExportFailed(true);
      case ExportFile.Outcome.NotConfirmed _ -> new SettingsOutcome.ExportFailed(false);
    };
  }

  private void replaceSettingsNow(
      Optional<Keeper> keeper,
      Supplier<SettingsOutcome> replacement,
      Consumer<SettingsOutcome> end) {
    // The copy of the settings in force is made from the files.
    keeper.ifPresent(Keeper::writeWhatWaits);
    try {
      // A change by hand that nobody has looked at yet may be what the user has seen.
      if (!preferencesFile.isKnown(preferencesFile.peek())) {
        readPreferences();
      }
    } catch (IOException e) {
      // The import finds out the same, and says so.
      LOG.warning("The preferences were not read: {0}", LogValue.type(e));
    }
    SettingsOutcome outcome = replacement.get();
    boolean changed =
        switch (outcome) {
          case SettingsOutcome.Imported(ImportOutcome all, _) -> all.hasChanged();
          case SettingsOutcome.Failed(_, ImportOutcome soFar) -> soFar.hasChanged();
          default -> false;
        };
    try {
      if (changed) {
        // The palettes and the stylesheet come with the preferences.
        readPreferences();
      }
    } finally {
      end.accept(outcome);
    }
  }

  /** Whether a file is under the data directory, where a backup must not become a report. */
  private boolean isOwn(Path file) {
    try {
      Path folder = file.toAbsolutePath().getParent();
      return folder != null
          && folder.toRealPath().startsWith(environment.dataDirectory().toRealPath());
    } catch (IOException e) {
      // One of them does not exist; the write tells if it is the folder of the file.
      return false;
    }
  }

  // --- After a synchronisation ------------------------------------------------

  /** Reads and shows what git has left, then lets the writer write again. */
  private CompletionStage<Void> readAgain() {
    CompletableFuture<Void> done = new CompletableFuture<>();
    CompletableFuture<?> scan =
        opened == null ? CompletableFuture.completedFuture(null) : opened.detector.rescan();
    scan.whenComplete((_, _) ->
        post(() -> {
          try {
            if (opened != null && opened.shown != null) {
              show(opened);
            }
          } finally {
            writer.release();
            done.complete(null);
          }
        }));
    return done;
  }

  // --- The files -------------------------------------------------------------

  private void showProgress(Opened from) {
    Optional<Loading> next = from.count.next(latest.phase());
    if (from == opened) {
      next.ifPresent(loading -> publish(latest.with(loading)));
    }
  }

  /** Publishes the files as the workspace has them now, which may be later than its news. */
  private void show(Opened from) {
    from.news.set(false);
    WorkspaceSnapshot snapshot = from.workspace.current();
    if (from != opened || snapshot == from.shown) {
      return;
    }
    boolean first = from.shown == null;
    from.shown = snapshot;
    try {
      WorkspaceContent content = content(from, snapshot);
      publish(
          latest
              .with(from.preferences, from.preferenceProblems)
              .with(new Ready(), content)
              .with(
                  latest.problems().stream()
                      .filter(problem -> problem.kind() != Kind.DEFECT)
                      .toList()));
    } catch (RuntimeException e) {
      // Its message may hold content.
      LOG.error("The files could not be indexed: {0}", LogValue.type(e));
      publish(
          latest
              .with(new Ready())
              .with(List.of(new SessionProblem(Kind.DEFECT, e.getClass().getSimpleName()))));
      return;
    }
    // The files are in sight, whatever becomes of the reminders.
    reminders.follow(from.preferences, latest.content());
    if (first) {
      versions.check();
    } else {
      versions.changed();
    }
  }

  /** Makes the content of a snapshot, from what is known of the files that did not change. */
  private WorkspaceContent content(Opened from, WorkspaceSnapshot snapshot) {
    Map<Path, CompletableFuture<FileIndex>> toRead = new HashMap<>();
    Map<Path, Indexed> files = new HashMap<>();
    for (FileSnapshot file : snapshot.files().values()) {
      Indexed known = from.files.get(file.path());
      if (known != null && known.content() == file.content()) {
        files.put(file.path(), known);
      } else if (file.content() instanceof OrgText text) {
        toRead.put(
            file.path(),
            CompletableFuture.supplyAsync(
                () ->
                    FileIndex.of(
                        new OrgFile(
                            file.path(), text.document(), from.reader.settings(text.document()))),
                environment.loader()));
      }
    }
    toRead.forEach((path, index) ->
        files.put(path, new Indexed(snapshot.files().get(path).content(), index.join())));
    Set<Path> reread = new HashSet<>(toRead.keySet());

    WorkspaceIndex index = WorkspaceIndex.of(files.values().stream().map(Indexed::index).toList());
    WorkspaceDiagnostics diagnostics =
        from.diagnostics
            .map(known -> known.update(index))
            .orElseGet(() -> WorkspaceDiagnostics.of(index, from.preferences));
    WorkspaceIndex listed = from.places.listed(snapshot.files(), index);
    List<FileOutline> listedFiles = from.places.inOrder(listed);
    WorkspaceAgenda dates =
        from.agenda
            .map(known -> known.update(listedFiles))
            .orElseGet(() -> WorkspaceAgenda.of(listedFiles, from.preferences.agenda()));
    from.files = files;
    from.diagnostics = Optional.of(diagnostics);
    from.agenda = Optional.of(dates);
    AgendaSource agenda = dates;
    if (from.preferences.notes().daily().tasks() == NotePreferences.DayTasks.SHOW) {
      DayNoteAgenda withTasks =
          from.dayNotes
              .map(known -> known.update(dates, listedFiles))
              .orElseGet(() ->
                  DayNoteAgenda.of(
                      dates,
                      DayNotes.of(from.preferences.notes(), from.places.roots()),
                      from.preferences.agenda().untimedLast(),
                      listedFiles));
      from.dayNotes = Optional.of(withTasks);
      agenda = withTasks;
    }
    return new WorkspaceContent(
        from.places,
        WorkspaceContent.sorted(snapshot.files()),
        snapshot.problems(),
        index,
        diagnostics.all(),
        listed,
        listedFiles,
        agenda,
        reread);
  }

  private void checkDay() {
    LocalDate today = environment.today().get();
    if (!today.equals(latest.today())) {
      if (latest.phase() instanceof SessionState.Starting) {
        latest = latest.with(today);
      } else {
        publish(latest.with(today));
      }
    }
  }

  /** The only way of a state to the interface; in order, as there is one thread. */
  private void publish(SessionState next) {
    latest = next.with(preferencesFile.palettes());
    SessionState shown = latest;
    toolkit.toCompletableFuture().join();
    Platform.runLater(() -> state.set(shown));
  }

  /** Returns whether the work will be done: not once the session is closed. */
  private boolean post(Runnable work) {
    try {
      thread.execute(() -> guarded(work));
      return true;
    } catch (RejectedExecutionException e) {
      return false;
    }
  }

  /** Does work after a delay, if the session is still open then. */
  private Runnable later(Runnable work, Duration delay) {
    try {
      return Scheduler.on(thread).schedule(() -> guarded(work), delay);
    } catch (RejectedExecutionException e) {
      return () -> {};
    }
  }

  /** What this thread throws would vanish. */
  private void guarded(Runnable work) {
    try {
      work.run();
    } catch (RuntimeException e) {
      fail(e);
    }
  }

  /**
   * The window comes with the first state and waits for the files, so a failure before they are
   * read has to be a state too.
   */
  private void fail(Throwable cause) {
    // Its message may hold content.
    LOG.error("The session failed: {0}", LogValue.type(cause));
    if (!(latest.phase() instanceof Ready)) {
      publish(
          latest
              .with(new NoWorkspace())
              .with(List.of(new SessionProblem(Kind.DEFECT, cause.getClass().getSimpleName()))));
    } else if (opened != null && opened.shown == null && !has(Kind.DEFECT)) {
      // Other preferences could not be applied: what is shown is that of the former ones.
      publish(
          latest.with(List.of(new SessionProblem(Kind.DEFECT, cause.getClass().getSimpleName()))));
    }
  }
}
