package orgami.app.shell;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.animation.PauseTransition;
import javafx.scene.Node;
import orgami.app.calendar.EntryColors;
import orgami.app.calendar.MonthGridRequest;
import orgami.app.calendar.MonthGridView;
import orgami.app.calendar.TimeGridRequest;
import orgami.app.calendar.TimeGridView;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.editor.EditorControl;
import orgami.app.editor.org.OrgMode;
import orgami.app.i18n.Messages;
import orgami.app.model.Filter;
import orgami.app.session.Environment;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.app.write.Capture;
import orgami.app.write.Outcome;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.NewEntry;
import orgami.engine.settings.SettingsReader;
import orgami.store.FileSnapshot;
import orgami.store.OrgText;
import orgami.store.Preview;

/**
 * The run during which the JVM records what the application loads, for its cache of the next starts
 * (plan/PACKAGING.md §3). It shows each main view once, rehearses one change without writing it,
 * and ends. Every place that it reads or writes is in its {@link Area}. For the JavaFX Application
 * Thread.
 */
final class AotTraining {
  private static final javafx.util.Duration LOOK = javafx.util.Duration.millis(50);

  /**
   * The directory of a run, prepared by the build: {@code data} with the preferences, {@code home}
   * in place of the home directory of the user, with the Org files in {@code home/org}. The
   * preferences name that folder {@code ~/org}, and the run fails if anything else is opened. Also
   * for the runs of ./og package measure, see {@link SmokeCheck#reportLoading}.
   */
  record Area(Path directory) {
    /**
     * Checks a directory. One that was not made for a run is refused, as files are written in it.
     *
     * @throws IllegalArgumentException if something is missing
     */
    static Area of(Path directory) {
      Area area = new Area(directory.toAbsolutePath().normalize());
      if (!Files.isDirectory(area.workspace())
          || !Files.isRegularFile(area.data().resolve("preferences.toml"))) {
        throw new IllegalArgumentException(
            "Not the directory of a run, which has home/org/ and data/preferences.toml: "
                + area.directory());
      }
      return area;
    }

    /** Preferences, state of the window, journal and backups. */
    Path data() {
      return directory.resolve("data");
    }

    /** The folder of the Org files. */
    Path workspace() {
      return home().resolve("org");
    }

    /** What {@code ~} stands for. */
    Path home() {
      return directory.resolve("home");
    }

    /** What the session of the run takes from the machine: no place outside the directory. */
    Environment environment() {
      return Environment.of(data(), home(), Optional.empty());
    }
  }

  /**
   * One thing to show or to do.
   *
   * @param done asked until it says yes
   */
  private record Step(String name, Runnable start, BooleanSupplier done) {}

  private final Path workspace;
  private final MainWindow window;
  private final Session session;
  private final Workbench workbench;
  private final Messages messages;
  private final Background.Slot slot;

  private Consumer<String> onProblem;

  /** Whether the step that computes something has its result. */
  private boolean arrived;

  private boolean ended;

  /**
   * @param workspace the only folder that the session may have open
   */
  AotTraining(
      Path workspace,
      MainWindow window,
      Session session,
      Workbench workbench,
      Background background,
      Messages messages) {
    this.workspace = workspace;
    this.window = window;
    this.session = session;
    this.workbench = workbench;
    this.messages = messages;
    this.slot = background.slot();
  }

  /**
   * Starts the run; the window is shown next. One of the two others is called once, at the end.
   *
   * @param onEnd receives the names of what was done
   * @param onProblem receives what went wrong, without any text of the files
   */
  void start(Consumer<String> onEnd, Consumer<String> onProblem) {
    this.onProblem = onProblem;
    List<Step> steps =
        List.of(
            new Step("list", () -> {}, workbench::isComplete),
            new Step("inspector", this::select, () -> workbench.inspector().model().isPresent()),
            new Step("day", () -> window.commands().get(CommandId.GO_TODAY).run(), this::listed),
            new Step("outline", () -> workbench.goTo(firstEntry()), workbench::isComplete),
            new Step("week", this::showWeek, () -> arrived),
            new Step("month", this::showMonth, () -> arrived),
            new Step("editor", this::showEditor, () -> true),
            new Step("dry-run", this::rehearse, () -> arrived));
    Iterator<Step> rest = steps.iterator();
    next(rest, () -> onEnd.accept(steps.stream().map(Step::name).collect(Collectors.joining(" "))));
  }

  private void next(Iterator<Step> rest, Runnable end) {
    if (!rest.hasNext()) {
      end.run();
      return;
    }
    Step step = rest.next();
    arrived = false;
    step.start().run();
    PauseTransition look = new PauseTransition(LOOK);
    look.setOnFinished(_ -> {
      if (ended) {
        return;
      }
      SessionState state = state();
      if (workbench.hasFailed()
          || state.hasInvalidPreferences()
          || !state.problems().isEmpty()
          || !state.content().problems().isEmpty()) {
        // The state describes itself by counts.
        fail(step.name() + " failed, " + state);
      } else if (step.done().getAsBoolean()) {
        if (!state.content().roots().equals(List.of(workspace))) {
          fail(step.name() + " has another folder open than that of the run");
          return;
        }
        SmokeCheck.onNextFrame(window.stage(), () -> next(rest, end));
      } else {
        look.playFromStart();
      }
    });
    look.play();
  }

  private void fail(String problem) {
    if (!ended) {
      ended = true;
      onProblem.accept(problem);
    }
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  private boolean listed() {
    return workbench.list().list().statusProperty().get() == AgendaListView.Status.READY;
  }

  private void select() {
    // The first view may have nothing for today.
    if (!workbench.list().list().select(_ -> true)) {
      workbench.goTo(firstEntry());
    }
  }

  private EntryInfo firstEntry() {
    return state().content().listedFiles().stream()
        .map(FileOutline::entries)
        .flatMap(List::stream)
        .findFirst()
        .orElseThrow();
  }

  // --- Views that the window has no command for yet -------------------------

  private void showWeek() {
    LocalDate first = state().today().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    TimeGridRequest request =
        TimeGridRequest.of(first, TimeGridRequest.MAX_DAYS, Filter.NONE, state());
    slot.submit(
        () -> request.evaluate(messages, EntryColors.byCategory()),
        model -> {
          TimeGridView view = new TimeGridView(messages, () -> LocalDateTime.now(session.clock()));
          show(view);
          view.show(model);
          arrived = true;
        },
        this::fail);
  }

  private void showMonth() {
    MonthGridRequest request =
        MonthGridRequest.of(YearMonth.from(state().today()), Filter.NONE, state());
    slot.submit(
        () -> request.evaluate(messages, EntryColors.byCategory()),
        model -> {
          MonthGridView view = new MonthGridView(messages);
          show(view);
          view.show(model);
          arrived = true;
        },
        this::fail);
  }

  private void showEditor() {
    EditorControl editor = new EditorControl(messages);
    OrgMode.install(editor, new SettingsReader(state().preferences())::settings);
    show(editor);
    editor.load(firstText().source().text());
  }

  private void show(Node view) {
    window.showContent("", null, view);
  }

  private OrgText firstText() {
    return state().content().files().values().stream()
        .map(FileSnapshot::writable)
        .flatMap(Optional::stream)
        .findFirst()
        .orElseThrow();
  }

  // --- A change that is not written ------------------------------------------

  private void rehearse() {
    Capture capture =
        new Capture(
            firstEntry().file().path(),
            Optional.empty(),
            false,
            new CaptureEntry(
                new CaptureEntry.Target.TopLevel(),
                CaptureEntry.Position.LAST,
                NewEntry.titled("orgami")));
    session
        .writer()
        .rehearse(
            capture,
            rehearsal -> {
              if (rehearsal.outcome() instanceof Outcome.Rehearsed(_, _, Preview.Change _)) {
                arrived = true;
              } else {
                fail("dry-run gave " + rehearsal.outcome().getClass().getSimpleName());
              }
            });
  }

  /** The message of an exception may contain a text of a file. */
  private void fail(Throwable failure) {
    fail(failure.getClass().getName());
  }
}
