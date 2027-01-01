package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminders;
import orgami.app.work.Background;
import orgami.engine.preferences.Preferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * One source of {@link OtherCalendars} while the application runs: it is open as long as the
 * preferences ask for it, and what it has is kept in memory. It has a thread of its own: it may
 * take its time, and nothing else has to wait for it. Used on the JavaFX Application Thread.
 *
 * @param <T> what the preferences say of it
 */
final class RunningSource<T> {
  private static final Log LOG = Log.of(RunningSource.class);

  /** What an opening has found. */
  private record Opened(State state, Runnable gathered) {}

  private final CalendarSource<T> source;
  private final Optional<NativeTrials> trials;
  private final Semaphore questions;
  private final Supplier<LocalDate> doneSince;
  private final Runnable changed;
  private final Runnable gone;

  private final ExecutorService thread;
  private final Background.Slot access;
  private final Background.Slot listing;
  private final Optional<EventReading> events;
  private final Optional<ReminderReading> reminders;
  private final ReadOnlyObjectWrapper<State> state =
      new ReadOnlyObjectWrapper<>(this, "state", State.OFF);
  private final ReadOnlyBooleanWrapper on = new ReadOnlyBooleanWrapper(this, "on");
  private final ReadOnlyObjectWrapper<List<CalendarInfo>> calendars =
      new ReadOnlyObjectWrapper<>(this, "calendars", List.of());

  /** What it reads; nothing while it is off. */
  private Optional<T> wanted = Optional.empty();

  /** Whether {@link CalendarSource#leave} was done since the preferences asked for it last. */
  private boolean left;

  /** Whether the window is gone. */
  private boolean closed;

  /** Whether the preferences were followed once: from then on, the user has turned them on. */
  private boolean started;

  /** Whether the preferences had it the last time, in a dry run too. */
  private boolean wished;

  /** Whether the system may be called: the record of the trial was written before it was. */
  private boolean mayCall;

  /** Whether it is being opened with a question to the user, which has no answer yet. */
  private boolean asking;

  /**
   * Tells an answer of the trials, or a question that waits for its turn, that nobody waits for any
   * more. Written on the JavaFX thread only.
   */
  private volatile int request;

  /**
   * @param trials empty if nothing native is called
   * @param questions is held while the system may ask the user something: one at a time
   * @param doneSince from which day on the reminders that are done are needed
   * @param changed something else is to be drawn
   * @param gone what was known is not there any more
   */
  RunningSource(
      CalendarSource<T> source,
      Optional<NativeTrials> trials,
      Semaphore questions,
      Supplier<LocalDate> doneSince,
      Runnable changed,
      Runnable gone) {
    this.source = source;
    this.trials = trials;
    this.questions = questions;
    this.doneSince = doneSince;
    this.changed = changed;
    this.gone = gone;
    // Its thread lives on, and must not keep the window of the source: it is given a name only.
    String name = source.kind().thread();
    this.thread =
        Executors.newSingleThreadExecutor(
            work -> Thread.ofPlatform().daemon().name(name).unstarted(work));
    Background background = new Background(thread);
    this.access = background.slot();
    this.listing = background.slot();
    this.events =
        source
            .events()
            .map(calendar -> new EventReading(background, calendar, this::read, this::failed));
    this.reminders =
        source
            .reminders()
            .map(all -> new ReminderReading(background, all, this::read, this::failed));
    Runnable told = () -> Platform.runLater(() -> openAgain(false));
    source
        .events()
        .ifPresentOrElse(
            calendar -> calendar.setOnChange(told),
            () -> source.reminders().orElseThrow().setOnChange(told));
  }

  // --- What there is to know of it ---------------------------------------------

  CalendarSource.Kind kind() {
    return source.kind();
  }

  /** Whether the preferences ask for it, and no dry run keeps it from being read. */
  ReadOnlyBooleanProperty onProperty() {
    return on.getReadOnlyProperty();
  }

  boolean isOn() {
    return on.get();
  }

  /** {@link State#OFF} also as long as it has not answered. */
  ReadOnlyObjectProperty<State> stateProperty() {
    return state.getReadOnlyProperty();
  }

  /** What the preferences say of it; empty for nothing. */
  ObservableValue<String> words() {
    return source.notice().words();
  }

  /** Its calendars and lists, those that are hidden too; none while it cannot be read. */
  ReadOnlyObjectProperty<List<CalendarInfo>> calendarsProperty() {
    return calendars.getReadOnlyProperty();
  }

  /** Whether the system keeps it behind a permission; the others are there on every system. */
  boolean needsPermission() {
    return source.question().isPresent();
  }

  /** Whether it can have events; not whether it has. */
  boolean hasEvents() {
    return events.isPresent();
  }

  /** Whether it can have reminders; not whether it has. */
  boolean hasReminders() {
    return reminders.isPresent();
  }

  /** Returns the events known on some days, and has them read if they are not. */
  List<SystemEvent> events(LocalDate first, LocalDate last) {
    return state.get() == State.ALLOWED
        ? events.map(all -> all.between(first, last)).orElse(List.of())
        : List.of();
  }

  /** Returns all the events in memory: those of more days than were asked for. */
  List<SystemEvent> knownEvents() {
    return events.map(EventReading::all).orElse(List.of());
  }

  /** Returns the reminders known, and has those read that were done since a day if need be. */
  List<SystemReminder> reminders(LocalDate done) {
    if (state.get() != State.ALLOWED) {
      return List.of();
    }
    reminders.ifPresent(all -> all.need(done));
    return knownReminders();
  }

  List<SystemReminder> knownReminders() {
    return reminders.map(ReminderReading::all).orElse(List.of());
  }

  // --- What can be asked of it -------------------------------------------------

  /** Follows the preferences. */
  void follow(Preferences preferences) {
    if (closed) {
      return;
    }
    boolean wish = source.question().filter(asked -> asked.key().test(preferences)).isPresent();
    boolean turnedOn = started && wish && !wished;
    started = true;
    wished = wish;
    Optional<T> now = source.wish().apply(preferences);
    Optional<Runnable> last = Optional.empty();
    if (now.isPresent()) {
      left = false;
    } else if (!left) {
      last = source.leave().apply(preferences);
      left = last.isPresent();
    }
    if (now.equals(wanted)) {
      last.ifPresent(this::shut);
      return;
    }
    wanted = now;
    on.set(now.isPresent());
    if (now.isPresent()) {
      open(turnedOn, false, false);
    } else {
      turnOff(last.orElse(() -> {}));
    }
  }

  /** Ends with the window: it is closed, its thread ends, and it follows nothing any more. */
  void close() {
    if (closed) {
      return;
    }
    closed = true;
    request++;
    asking = false;
    wanted = Optional.empty();
    on.set(false);
    state.set(State.OFF);
    shut(() -> {});
    thread.shutdown();
  }

  /** Reads it again, if it is on. The user is asked nothing. */
  void refresh() {
    openAgain(true);
  }

  /**
   * Has the system ask the user for the access if it never did, or tries again what has ended the
   * application. In any other state it does nothing: a button may be older than the state.
   */
  void ask() {
    if (isOn()
        && !asking
        && (state.get() == State.NOT_ASKED || state.get() == State.ENDED_THE_APPLICATION)) {
      open(true, true, false);
    }
  }

  // --- Opening and closing -----------------------------------------------------

  private void openAgain(boolean renew) {
    // While the user is asked, the answer brings everything.
    if (isOn() && !asking) {
      open(false, false, renew);
    }
  }

  /**
   * Opens the source, after a record on disk that this is tried if it is native. The record goes
   * when something was read, or when the system gives another answer than that it may be: nothing
   * more is called then. No call is told to {@link NativeTrials#call}: one that does not come back
   * keeps no other thread than that of the source, so it is no reason to leave it out the next
   * time, and neither is a question that the user has not answered when the application ends.
   *
   * @param again whether the user wants it although it has ended the application
   * @param renew whether what is fetched from far is fetched now
   */
  private void open(boolean mayAsk, boolean again, boolean renew) {
    int now = ++request;
    asking = mayAsk;
    if (mayCall || trials.isEmpty() || source.question().isEmpty()) {
      submit(now, mayAsk, renew);
      return;
    }
    trials
        .get()
        .begin(
            source.question().get().part(),
            again,
            verdict ->
                Platform.runLater(() -> {
                  if (now == request) {
                    begin(verdict, mayAsk, renew);
                  }
                }));
  }

  private void begin(NativeTrials.Verdict verdict, boolean mayAsk, boolean renew) {
    switch (verdict) {
      case TRY -> {
        mayCall = true;
        submit(request, mayAsk, renew);
      }
      case ENDED_THE_APPLICATION -> answered(State.ENDED_THE_APPLICATION);
      case NOT_RECORDED -> answered(State.FAILED);
    }
  }

  private void submit(int now, boolean mayAsk, boolean renew) {
    T wish = wanted.orElseThrow();
    access.submit(
        () -> {
          source.give().accept(wish);
          if (renew) {
            source.renew().run();
          }
          State answer = mayAsk ? openInTurn(now) : open(false);
          return new Opened(answer, source.notice().gather());
        },
        opened -> {
          opened.gathered.run();
          answered(opened.state);
        },
        this::failed);
  }

  /** Two questions of the system are never there at once: this one waits for the answer before. */
  private State openInTurn(int now) throws InterruptedException {
    questions.acquire();
    try {
      // Turned off while it waited: nobody takes the answer, and the user is not asked.
      return now == request ? open(true) : State.NOT_ASKED;
    } finally {
      questions.release();
    }
  }

  private State open(boolean mayAsk) {
    return source
        .events()
        .map(calendar -> calendar.open(mayAsk))
        .orElseGet(() -> source.reminders().orElseThrow().open(mayAsk));
  }

  private void answered(State answer) {
    asking = false;
    state.set(answer);
    source.notice().tell(answer, this::ask);
    if (answer == State.ALLOWED) {
      // First of all, so that it is a part of the trial, which ends with what is read next.
      list();
      reminders.ifPresent(all -> all.read(doneSince.get()));
      // The pages say which days they need.
      if (events.isPresent() && !events.get().again()) {
        changed.run();
      }
    } else {
      mayCall = false;
      endTrial();
      forget();
      changed.run();
    }
  }

  private void list() {
    listing.submit(
        () ->
            List.copyOf(
                source
                    .events()
                    .map(SystemCalendar::calendars)
                    .orElseGet(
                        () -> source.reminders().map(SystemReminders::calendars).orElseThrow())),
        calendars::set,
        // It takes nothing from the events and the reminders.
        failure ->
            LOG.warning(
                "The names of other calendars could not be read: {0}, {1}",
                LogValue.code(kind()), LogValue.trace(failure)));
  }

  private void read(boolean different) {
    endTrial();
    if (different) {
      changed.run();
    }
  }

  private void failed(Throwable failure) {
    // Its message is not trusted to say nothing of the events.
    LOG.error(
        "The calendar of the system, or one beside it, could not be read: {0}, {1}",
        LogValue.code(kind()), LogValue.trace(failure));
    answered(State.FAILED);
  }

  private void endTrial() {
    Optional<NativePart> part = source.question().map(CalendarSource.Question::part);
    trials.ifPresent(all -> part.ifPresent(all::end));
  }

  private void turnOff(Runnable last) {
    request++;
    asking = false;
    mayCall = false;
    forget();
    shut(last);
    state.set(State.OFF);
    source.notice().tell(State.OFF, this::ask);
    changed.run();
  }

  /**
   * Closes the source on its thread.
   *
   * @param last is done before
   */
  private void shut(Runnable last) {
    access.submit(
        () -> {
          last.run();
          source
              .events()
              .ifPresentOrElse(
                  SystemCalendar::close, () -> source.reminders().orElseThrow().close());
          return true;
        },
        _ -> closed(),
        failure -> {
          LOG.warning(
              "A source of other calendars was not closed: {0}, {1}",
              LogValue.code(kind()), LogValue.trace(failure));
          closed();
        });
  }

  /** If it was turned on again since, the trial is another one. */
  private void closed() {
    if (!isOn()) {
      endTrial();
    }
  }

  private void forget() {
    listing.cancel();
    events.ifPresent(EventReading::forget);
    reminders.ifPresent(ReminderReading::forget);
    calendars.set(List.of());
    gone.run();
  }
}
