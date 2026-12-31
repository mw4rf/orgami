package orgami.app.shell;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ClockIndicator;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.RunningClockSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.ClockState;
import orgami.app.model.ClockWords;
import orgami.app.model.FileNames;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.ClockChanges;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.PairOutcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.clock.RunningClock;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.ClockOut;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.preferences.ClockPreferences;
import orgami.engine.report.DurationStyle;
import orgami.engine.write.OperationRequests;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Starts and stops clocks, and shows the one that runs. Never two run: before one starts, the files
 * are looked at once every change that is on its way has ended, and again after each question. The
 * clock that runs, be it in another file, is stopped first. Used on the JavaFX Application Thread.
 */
final class ClockActions {
  private static final Log LOG = Log.of(ClockActions.class);

  /** What the files say when a clock is to start. */
  private record Found(SelectedEntry entry, List<RunningClock> running) {}

  /**
   * What is known before one clock takes the place of another.
   *
   * @param answer what becomes of the one that runs, with its note if it wants one
   * @param asked which note that is
   * @param first the note of the entry whose clock starts, if it is in another file
   */
  private record Switch(ClockIn.Answer answer, Question asked, NoteInput first) {
    private Switch(ClockIn.Answer answer) {
      this(answer, Question.CLOCK_NOTE, new NoteInput.Unasked());
    }

    private Switch with(NoteInput note) {
      ClockIn.Answer noted =
          answer instanceof ClockIn.Answer.Close(ClockOut stop)
              ? new ClockIn.Answer.Close(new ClockOut(stop.end(), note))
              : answer;
      return new Switch(noted, asked, first);
    }

    private Switch withFirst(NoteInput note) {
      return new Switch(answer, asked, note);
    }

    private Optional<NoteInput.Text> typed() {
      return answer instanceof ClockIn.Answer.Close(ClockOut stop)
          ? typed(stop.note())
          : Optional.empty();
    }

    private static Optional<NoteInput.Text> typed(NoteInput note) {
      return note instanceof NoteInput.Text text && !text.text().isBlank()
          ? Optional.of(text)
          : Optional.empty();
    }
  }

  /** The name of the operation that starts a clock. */
  private static final String START = "clock-in";

  private final MainWindow window;
  private final Session session;
  private final Writer writer;
  private final Messages messages;
  private final EntryActions actions;
  private final ObservableValue<List<EntryInfo>> selected;
  private final ClockIndicator indicator;
  private final Background.Slot watching;
  private final Background.Slot looking;
  private final Background.Slot ending;

  /** Whether a clock is being started or stopped: another one waits for the end of it. */
  private final BooleanProperty busy = new SimpleBooleanProperty();

  /** Whether the end of the application waits for an answer about a clock. */
  private boolean asking;

  private WorkspaceIndex watched;

  /**
   * @param selected the entries that the commands are for
   * @param goTo shows an entry where it is in its file
   */
  ClockActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      ObservableValue<List<EntryInfo>> selected,
      Consumer<EntryInfo> goTo) {
    this.window = window;
    this.session = session;
    this.writer = session.writer();
    this.messages = messages;
    this.actions = actions;
    this.selected = selected;
    this.watching = background.slot();
    this.looking = background.slot();
    this.ending = background.slot();
    this.indicator =
        new ClockIndicator(
            messages,
            this::now,
            this::style,
            clock -> goTo.accept(clock.entry()),
            clock -> stop(clock.entry()));
    BooleanBinding free = actions.available().and(busy.not());
    indicator.stop().disableProperty().bind(free.not());
    window.showClock(indicator);
    writer.setOnHalfUndone(this::tellHalfUndone);
    actions.setOverriding(this::override);

    Commands commands = window.commands();
    commands.on(
        CommandId.CLOCK_IN,
        () -> start(selected.getValue().getFirst()),
        free.and(whenSelected(this::canStart)),
        messages.text("palette.reason.clock-in"));
    commands.on(
        CommandId.CLOCK_OUT,
        () -> stop(selected.getValue().getFirst()),
        free.and(whenSelected(entry -> runs(entry, now()))),
        messages.text("palette.reason.no-clock"));
    commands.on(
        CommandId.CLOCK_CANCEL,
        () -> change(selected.getValue().getFirst(), ClockChanges::cancel),
        free.and(whenSelected(entry -> runs(entry, LocalDateTime.MAX))),
        messages.text("palette.reason.no-clock"));
    session.stateProperty().subscribe(this::watch);
  }

  private LocalDateTime now() {
    return LocalDateTime.now(session.clock());
  }

  // --- The clock that runs ---------------------------------------------------

  private void watch(SessionState state) {
    WorkspaceIndex index = state.content().index();
    if (index == watched) {
      return;
    }
    watched = index;
    watching.submit(
        () -> RunningClocks.of(index),
        indicator::show,
        failure ->
            LOG.error("The clock that runs could not be found: {0}", LogValue.type(failure)));
  }

  private BooleanBinding whenSelected(Predicate<EntryInfo> condition) {
    return Bindings.createBooleanBinding(
        () -> selected.getValue().size() == 1 && condition.test(selected.getValue().getFirst()),
        selected,
        indicator.stateProperty());
  }

  /** What is known of the clocks, which changes a moment after the files. */
  ObservableValue<ClockState> stateProperty() {
    return indicator.stateProperty();
  }

  /**
   * Whether the command that stops a clock is the one for an entry, and not the one that starts.
   */
  boolean isRunning(EntryInfo entry) {
    return runs(entry, now());
  }

  boolean canStart(EntryInfo entry) {
    return switch (indicator.stateProperty().get()) {
      case ClockState.None _ -> true;
      case ClockState.Running(RunningClock clock, _) -> clock.entry() != entry;
      case ClockState.Future(RunningClock clock) -> clock.entry() != entry;
      case ClockState.Several _ -> false;
    };
  }

  /** Whether the clock of an entry, and only one, runs since some time before the latest one. */
  private boolean runs(EntryInfo entry, LocalDateTime latest) {
    List<RunningClock> clocks =
        switch (indicator.stateProperty().get()) {
          case ClockState.None _ -> List.of();
          case ClockState.Running(RunningClock clock, _) -> List.of(clock);
          case ClockState.Future(RunningClock clock) -> List.of(clock);
          case ClockState.Several(List<RunningClock> several) -> several;
        };
    List<RunningClock> own = clocks.stream().filter(clock -> clock.entry() == entry).toList();
    return own.size() == 1 && !own.getFirst().start().isAfter(latest);
  }

  // --- Stopping --------------------------------------------------------------

  private void stop(EntryInfo entry) {
    change(entry, ClockChanges::out);
  }

  // --- The end of the application --------------------------------------------

  /** What becomes of a clock that runs when the application ends. */
  private enum AtQuit {
    STOP,
    KEEP,
    STAY
  }

  /** Whether the preferences want a question before the application ends with a clock that runs. */
  boolean asksAtQuit() {
    SessionState state = session.stateProperty().get();
    return state.phase() instanceof SessionState.Ready
        && state.preferences().clock().atQuit() == ClockPreferences.AtQuit.ASK;
  }

  /**
   * Asks about each clock that runs, if the preferences want it, once every change that is on its
   * way has ended. While a question is open another call does nothing.
   *
   * @param end runs unless the user stays, or a clock that was to stop still runs
   */
  void beforeQuit(Runnable end) {
    if (!asksAtQuit()) {
      end.run();
      return;
    }
    if (asking) {
      return;
    }
    asking = true;
    writer.alone(release -> {
      WorkspaceIndex index = session.stateProperty().get().content().index();
      ending.submit(
          () -> RunningClocks.of(index),
          running -> {
            release.run();
            LocalDateTime now = now();
            // One that starts later cannot stop yet.
            askAtQuit(running.stream().filter(clock -> !clock.start().isAfter(now)).toList(), end);
          },
          failure -> {
            LOG.error("The clocks at the end could not be found: {0}", LogValue.type(failure));
            release.run();
            askAtQuit(List.of(), end);
          });
    });
  }

  private void askAtQuit(List<RunningClock> running, Runnable end) {
    if (running.isEmpty()) {
      asking = false;
      end.run();
      return;
    }
    RunningClock clock = running.getFirst();
    Runnable next = () -> askAtQuit(running.subList(1, running.size()), end);
    actions.<AtQuit>open(
        answer -> {
          switch (answer) {
            case STAY -> asking = false;
            case KEEP -> next.run();
            case STOP ->
                begin(
                    clock.entry(),
                    (found, over) ->
                        actions.submit(
                            ClockChanges.out(found.entry()),
                            outcome -> {
                              over.run();
                              if (outcome instanceof Outcome.Finished && outcome.goesOn()) {
                                next.run();
                              } else {
                                // The window says why it runs on, or what a dry run would do.
                                asking = false;
                              }
                            }));
          }
        },
        given -> atQuit(clock, given));
  }

  private ConfirmSheet atQuit(RunningClock clock, Consumer<AtQuit> given) {
    LocalDateTime now = now();
    ConfirmSheet sheet =
        new ConfirmSheet(
            messages.text("clock.at-quit.title"),
            title(clock),
            messages.text(
                "clock.at-quit.text",
                new ClockWords(messages, now.toLocalDate()).when(clock.start()),
                ClockWords.duration(
                    messages, style(), Duration.between(clock.start(), now).toMinutes())),
            messages.text("clock.at-quit.stop"),
            messages.text("clock.at-quit.stay"),
            stop -> given.accept(stop ? AtQuit.STOP : AtQuit.STAY));
    sheet.setOther(messages.text("clock.at-quit.keep"), () -> given.accept(AtQuit.KEEP));
    return sheet;
  }

  private void change(EntryInfo shown, Function<SelectedEntry, Change> maker) {
    begin(shown, (found, over) -> actions.submit(maker.apply(found.entry()), _ -> over.run()));
  }

  // --- Starting --------------------------------------------------------------

  private void start(EntryInfo shown) {
    begin(shown, this::decide);
  }

  /**
   * Does something with an entry once every other change has ended.
   *
   * @param work receives what the files then have, and what it must run once it is over
   */
  private void begin(EntryInfo shown, BiConsumer<Found, Runnable> work) {
    busy.set(true);
    actions.whenSettled(
        shown,
        entry ->
            writer.alone(release -> {
              Runnable over =
                  () -> {
                    release.run();
                    busy.set(false);
                  };
              look(entry, new SelectedEntry(shown), over, found -> work.accept(found, over));
            }));
  }

  /** Reads what the files have now. */
  private void look(SelectedEntry entry, SelectedEntry shown, Runnable over, Consumer<Found> next) {
    WorkspaceIndex index = session.stateProperty().get().content().index();
    inBackground(
        () -> new Found(ClockChanges.now(index, entry, shown), RunningClocks.of(index)),
        over,
        next);
  }

  private <T> void inBackground(Callable<T> work, Runnable over, Consumer<T> next) {
    looking.submit(
        work,
        next,
        failure -> {
          LOG.error("A clock could not be started: {0}", LogValue.type(failure));
          over.run();
        });
  }

  private void decide(Found found, Runnable over) {
    if (found.running().isEmpty()) {
      submit(found.entry(), new ClockIn.Answer.Unasked(), over);
      return;
    }
    if (found.running().size() > 1) {
      actions.refuse(START, found.entry(), messages.text("operation.several-running-clocks"));
      over.run();
      return;
    }
    RunningClock running = found.running().getFirst();
    if (running.entry() == found.entry().info()) {
      over.run();
      return;
    }
    switch (session.stateProperty().get().preferences().clock().whenAnotherRuns()) {
      case STOP -> askNote(found.entry(), running, new ClockIn.Answer.Close(), over);
      case DISCARD -> askNote(found.entry(), running, new ClockIn.Answer.Cancel(), over);
      case ASK ->
          actions.<Optional<ClockIn.Answer>>open(
              answer -> {
                if (answer.isEmpty()) {
                  over.run();
                } else {
                  askNote(found.entry(), running, answer.get(), over);
                }
              },
              given -> new RunningClockSheet(messages, running, this::now, style(), given));
    }
  }

  private DurationStyle style() {
    return DurationStyle.of(session.stateProperty().get().preferences());
  }

  /** Asks for the notes that the clock that stops and the one that starts want, if they do. */
  private void askNote(
      SelectedEntry entry, RunningClock running, ClockIn.Answer answer, Runnable over) {
    inBackground(
        () ->
            requests()
                .question(
                    answer.operation().orElseThrow(),
                    running.entry().file(),
                    OptionalInt.of(running.index())),
        over,
        question -> {
          if (question.isEmpty() || !(answer instanceof ClockIn.Answer.Close)) {
            askFirst(entry, running, new Switch(answer), over);
            return;
          }
          actions.askNote(
              question.get(),
              new SelectedEntry(running.entry()),
              note ->
                  note.ifPresentOrElse(
                      given ->
                          askFirst(
                              entry,
                              running,
                              new Switch(answer, question.get(), new NoteInput.Unasked())
                                  .with(given),
                              over),
                      over));
        });
  }

  /** Two files are written together: what the second one wants is asked before. */
  private void askFirst(SelectedEntry entry, RunningClock running, Switch known, Runnable over) {
    if (running.file().equals(entry.path())) {
      replace(entry, running, known, false, over);
      return;
    }
    inBackground(
        () ->
            requests()
                .question(
                    new ClockIn(new ClockIn.Answer.Unasked()),
                    entry.file(),
                    OptionalInt.of(entry.index())),
        over,
        question -> {
          if (question.filter(Question.RUNNING_CLOCK::equals).isPresent() || question.isEmpty()) {
            replace(entry, running, known, false, over);
            return;
          }
          actions.askNote(
              question.get(),
              entry,
              note ->
                  note.ifPresentOrElse(
                      given -> replace(entry, running, known.withFirst(given), false, over), over));
        });
  }

  private OperationRequests requests() {
    return new OperationRequests(session.stateProperty().get().preferences(), session.clock());
  }

  /**
   * Stops one clock and starts the other, unless the files say something else by now.
   *
   * @param overriding whether to write against the advice of the policy
   */
  private void replace(
      SelectedEntry entry, RunningClock asked, Switch known, boolean overriding, Runnable over) {
    look(
        entry,
        entry,
        over,
        found -> {
          if (!isStill(found.running(), asked)) {
            decide(found, over);
            return;
          }
          RunningClock running = found.running().getFirst();
          Path file = found.entry().path();
          if (running.file().equals(file)) {
            Change change =
                new Change(
                    found.entry(),
                    answers -> new ClockIn(known.answer(), answers.note()),
                    overriding);
            actions.submit(
                change,
                outcome -> {
                  if (!keepNote(found.entry(), running, known, outcome, over)) {
                    over.run();
                  } else {
                    // The sheet says it, with the note.
                    writer.concerning(START, List.of(found.entry()), window.banners()::withdraw);
                  }
                });
            return;
          }
          SelectedEntry other = new SelectedEntry(running.entry());
          writer.submitPair(
              file,
              requests -> {
                OperationRequests.Pair pair =
                    requests.switchingClock(
                        known.answer(),
                        running.file(),
                        ClockChanges.reference(other),
                        file,
                        ClockChanges.reference(found.entry()),
                        known.first());
                return overriding
                    ? new OperationRequests.Pair(
                        pair.first().overridingPolicy(), pair.second().overridingPolicy())
                    : pair;
              },
              outcome -> {
                if (!(outcome instanceof PairOutcome.NotMade(Outcome cause, _))
                    || !keepNote(found.entry(), running, known, cause, over)) {
                  writer.concerning(
                      START,
                      List.of(found.entry()),
                      concern -> tell(outcome, running, known.answer(), concern));
                  over.run();
                }
              });
        });
  }

  /**
   * Asks again for a note that was typed, if its change was refused.
   *
   * @return whether it does, and so sees to {@code over}
   */
  private boolean keepNote(
      SelectedEntry entry, RunningClock running, Switch known, Outcome outcome, Runnable over) {
    if (!outcome.isRefusal()) {
      return false;
    }
    Optional<NoteInput.Text> stopping = known.typed();
    Optional<NoteInput.Text> starting = Switch.typed(known.first());
    if (stopping.isEmpty() && starting.isEmpty()) {
      return false;
    }
    actions.askAgain(
        stopping.isPresent() ? known.asked() : Question.STATE_NOTE,
        stopping.isPresent() ? new SelectedEntry(running.entry()) : entry,
        stopping.or(() -> starting).orElseThrow(),
        outcome,
        again -> {
          if (again.isEmpty()) {
            over.run();
          } else {
            NoteInput note = again.get().note();
            replace(
                asItIsNow(entry),
                running,
                stopping.isPresent() ? known.with(note) : known.withFirst(note),
                again.get().overriding(),
                over);
          }
        });
    return true;
  }

  private SelectedEntry asItIsNow(SelectedEntry entry) {
    return session
        .stateProperty()
        .get()
        .content()
        .index()
        .file(entry.path())
        .map(file -> entry.among(file.outline().entries()))
        .orElse(entry);
  }

  private static boolean isStill(List<RunningClock> now, RunningClock asked) {
    return now.size() == 1
        && now.getFirst().file().equals(asked.file())
        && now.getFirst().start().equals(asked.start())
        && now.getFirst().entry().title().equals(asked.entry().title());
  }

  private void submit(SelectedEntry entry, ClockIn.Answer answer, Runnable over) {
    actions.submit(ClockChanges.in(entry, answer), _ -> over.run());
  }

  // --- Against the advice of the policy --------------------------------------

  /** Another clock may have been started since the refusal. */
  private void override(Outcome.Finished refused, Concern concern) {
    if (!refused.operation().equals(START)) {
      writer.submitOverriding(refused, concern);
      return;
    }
    // One that runs in the same file is seen by the operation itself.
    afterAnotherLook(
        refused.file(),
        concern,
        running -> running.stream().allMatch(clock -> clock.file().equals(refused.file())),
        over -> {
          writer.submitOverriding(refused, concern);
          over.run();
        });
  }

  private void afterAnotherLook(
      Path file,
      Concern concern,
      Predicate<List<RunningClock>> condition,
      Consumer<Runnable> work) {
    if (busy.get()) {
      return;
    }
    busy.set(true);
    writer.alone(release -> {
      Runnable over =
          () -> {
            release.run();
            busy.set(false);
          };
      WorkspaceIndex index = session.stateProperty().get().content().index();
      inBackground(
          () -> RunningClocks.of(index),
          over,
          running -> {
            if (condition.test(running)) {
              work.accept(over);
            } else {
              refuse(file, messages.text("clock.changed"), concern);
              over.run();
            }
          });
    });
  }

  // --- What the window says --------------------------------------------------

  private void refuse(Path file, String reason, Concern concern) {
    window
        .banners()
        .show(new WriteBanners(messages, this::name, (_, _) -> {}).refused(file, reason, concern));
  }

  private void tell(
      PairOutcome outcome, RunningClock running, ClockIn.Answer answer, Concern concern) {
    switch (outcome) {
      case PairOutcome.Made _ -> actions.settled(concern);
      case PairOutcome.NotMade(Outcome cause, Optional<OperationRequests.Pair> overriding) ->
          new WriteBanners(
                  messages,
                  this::name,
                  (refused, _) ->
                      overriding.ifPresent(pair ->
                          afterAnotherLook(
                              refused.file(),
                              concern,
                              now -> isStill(now, running),
                              over ->
                                  writer.submitPair(
                                      refused.file(),
                                      _ -> pair,
                                      again -> {
                                        tell(again, running, answer, concern);
                                        over.run();
                                      }))))
              .of(cause, concern)
              .ifPresent(window.banners()::show);
      case PairOutcome.HalfMade half ->
          warn(
              messages.text("clock.half.title"),
              half.second().isEmpty()
                  ? messages.text("clock.half.uncertain", title(running), reason(half))
                  : messages.text(
                      answer instanceof ClockIn.Answer.Cancel
                          ? "clock.half.cancelled"
                          : "clock.half.stopped",
                      title(running),
                      reason(half)),
              window.toProblem(half.pair()));
    }
  }

  private void tellHalfUndone(String operation, PairOutcome.HalfMade half) {
    if (MentionActions.isOne(operation)) {
      MentionActions.tellHalfUndone(window, messages, this::name, half);
      return;
    }
    if (!operation.startsWith("clock-")) {
      StructureActions.tellHalfUndone(window, messages, this::name, half);
      return;
    }
    warn(
        messages.text("clock.half-undone.title"),
        messages.text("clock.half-undone.text", name(half.first().file()), reason(half)),
        window.toProblem(half.pair()));
  }

  private String name(Path file) {
    return FileNames.of(session.stateProperty().get().content().roots(), file);
  }

  private void warn(String title, String text, List<Banner.Action> buttons) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.UNCONFIRMED,
                new Banner.Subject(Banner.Subject.Kind.CLOCK, Optional.empty(), text),
                title,
                text,
                buttons));
  }

  private String title(RunningClock clock) {
    String title = clock.entry().title();
    return title.isBlank() ? messages.text("clock.untitled") : title;
  }

  /** Says why the second change was not made, or what is not certain of the first. */
  private String reason(PairOutcome.HalfMade half) {
    return new WriteBanners(messages, this::name, (_, _) -> {})
        .of(half.second().orElse(half.first()))
        .map(Banner::text)
        .orElse("");
  }
}
