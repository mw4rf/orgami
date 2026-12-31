package orgami.app.shell;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableValue;
import javafx.util.Duration;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemNotifications;
import orgami.app.platform.SystemNotifications.Note;
import orgami.app.platform.SystemNotifications.State;
import orgami.app.session.ReminderState;
import orgami.app.session.ReminderState.Due;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Starting;
import orgami.app.views.ReminderTexts;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.NotificationPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.reminders.ReminderId;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The reminders as notifications of the system (DEC-033), beside those in the window, which do not
 * depend on them. Each one is shown once, when it falls due: one that was due before the
 * notifications were turned on or allowed is in the window only. Used on the JavaFX Application
 * Thread.
 */
final class NotificationActions {
  private static final Log LOG = Log.of(NotificationActions.class);

  /** How long after a notification the process must still be there for the trial to end. */
  private static final Duration SETTLING = Duration.seconds(1);

  /** How many seconds the end of the window may wait for the system. */
  private static final long LONGEST_END = 1;

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final ReminderTexts texts;
  private final SystemNotifications system;
  private final NativeTrials trials;
  private final Consumer<EntryInfo> openEntry;
  private final Runnable openList;

  /** One thread of its own, for what the system may take its time with. */
  private final ExecutorService thread =
      Executors.newSingleThreadExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-notifications").unstarted(work));

  private final Background background = new Background(thread);
  private final ReadOnlyObjectWrapper<State> state =
      new ReadOnlyObjectWrapper<>(this, "state", State.OFF);

  /** A reminder at the time it falls due: at another time it is another one. */
  private record Told(ReminderId id, LocalDateTime came) {
    static Told of(Due due) {
      return new Told(due.reminder().id(), due.came());
    }
  }

  /** Those that fell due since the start, whether or not the system was told. */
  private final Set<Told> told = new HashSet<>();

  /** Those that each notification is about, by its key, as long as one of them is due. */
  private final Map<String, List<Due>> posted = new HashMap<>();

  /** Those that wait for the icon of the tray, which comes a little after the start. */
  private List<Note> waiting = List.of();

  /** How many notifications were made. */
  private int count;

  /** Whether they are wanted and may be shown. */
  private boolean on;

  /** Whether the preference had them the last time; nothing before the first time. */
  private Optional<Boolean> wished = Optional.empty();

  /** Tells an answer that nobody waits for any more. */
  private int request;

  /** How many times the system is being called: the record of the trial is there until none is. */
  private int trying;

  /** Whether the system was called, so that there is something to let go of. */
  private boolean used;

  private boolean closed;

  /**
   * @param openEntry brings the window to the front, and goes to an entry
   * @param openList brings the window to the front, and shows the list of the reminders
   */
  NotificationActions(
      MainWindow window,
      Session session,
      Messages messages,
      SystemNotifications system,
      NativeTrials trials,
      Consumer<EntryInfo> openEntry,
      Runnable openList) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.texts = new ReminderTexts(messages);
    this.system = system;
    this.trials = trials;
    this.openEntry = openEntry;
    this.openList = openList;
    system.setOnClick(key -> Platform.runLater(() -> clicked(key)));
    system.setOnChange(() -> Platform.runLater(this::changedOutside));
    session.stateProperty().subscribe(this::follow);
    session.remindersProperty().subscribe(this::show);
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            close();
          }
        });
  }

  /** What the preferences window says of them; empty if there is nothing to say. */
  ObservableValue<String> words() {
    return Bindings.createStringBinding(
        () ->
            switch (state.get()) {
              case OFF -> "";
              case ALLOWED -> messages.text("notifications.allowed");
              default ->
                  messages.text(key(state.get()) + ".title")
                      + " "
                      + messages.text(key(state.get()) + ".text");
            },
        state);
  }

  // --- The preferences ---------------------------------------------------------

  private void follow(SessionState now) {
    if (closed || now.phase() instanceof Starting || now.hasInvalidPreferences()) {
      return;
    }
    Preferences preferences = now.preferences();
    boolean wish = preferences.ui().notifications();
    boolean turnedOn = wish && wished.filter(before -> !before).isPresent();
    wished = Optional.of(wish);
    // Without a rule there is nothing to show, so nobody is asked for anything. A dry run writes
    // nothing, and without the record of a trial the system is not called.
    boolean wanted = wish && !preferences.reminders().isEmpty() && !preferences.safety().dryRun();
    if (wanted && !on) {
      on = true;
      call(turnedOn, false, List.of());
    } else if (!wanted && on) {
      turnOff();
    }
  }

  private void turnOff() {
    on = false;
    request++;
    posted.clear();
    waiting = List.of();
    state.set(State.OFF);
    window.banners().clear(Banner.Subject.Kind.NOTIFICATIONS);
    if (used) {
      used = false;
      background.slot().submit(this::letGo, _ -> {}, NotificationActions::log);
    }
  }

  private boolean letGo() {
    system.close();
    return true;
  }

  private void changedOutside() {
    if (on && isOpen()) {
      List<Note> late = waiting;
      waiting = List.of();
      call(false, false, late);
    }
  }

  /** What went wrong is not tried again until the user wants it. */
  private boolean isOpen() {
    return state.get() != State.FAILED && state.get() != State.ENDED_THE_APPLICATION;
  }

  // --- The reminders -----------------------------------------------------------

  private void show(ReminderState reminders) {
    if (closed) {
      return;
    }
    if (reminders.quiet()) {
      holdBack();
    }
    Set<ReminderId> now = new HashSet<>();
    List<Due> fresh = new ArrayList<>();
    for (Due due : reminders.due()) {
      now.add(due.reminder().id());
      if (!reminders.quiet() && told.add(Told.of(due))) {
        fresh.add(due);
      }
    }
    List<String> gone =
        posted.entrySet().stream()
            .filter(
                one -> one.getValue().stream().noneMatch(due -> now.contains(due.reminder().id())))
            .map(Map.Entry::getKey)
            .toList();
    gone.forEach(this::remove);
    if (!fresh.isEmpty() && on && isOpen()) {
      call(false, false, notes(fresh));
    }
  }

  /** Tells what still waits for the icon after the quiet hours, as if it had come in them. */
  private void holdBack() {
    for (Note note : waiting) {
      List<Due> due = posted.remove(note.key());
      if (due != null) {
        due.forEach(one -> told.remove(Told.of(one)));
      }
    }
    waiting = List.of();
  }

  private void remove(String key) {
    posted.remove(key);
    background
        .slot()
        .submit(
            () -> {
              system.remove(key);
              return true;
            },
            _ -> {},
            NotificationActions::log);
  }

  /**
   * Makes one notification for each reminder, or one for all of them if they are many, as after a
   * week without orgami. Without titles nothing of an entry goes to the system, not even its date.
   *
   * @param fresh the latest first
   */
  private List<Note> notes(List<Due> fresh) {
    LocalDate today = session.stateProperty().get().today();
    NotificationPreferences wanted = preferences();
    if (fresh.size() > wanted.mostAtOnce()) {
      return List.of(
          note(
              fresh,
              messages.count("reminders.due", fresh.size()),
              wanted.showTitle()
                  ? texts.summary(fresh, today)
                  : messages.text("notifications.without-title")));
    }
    return fresh.reversed().stream()
        .map(due ->
            wanted.showTitle()
                ? note(
                    List.of(due),
                    texts.title(due),
                    due.missed()
                        ? texts.date(due, today) + "\n" + texts.when(due, today)
                        : texts.date(due, today))
                : note(
                    List.of(due),
                    messages.count("reminders.due", 1),
                    messages.text("notifications.without-title")))
        .toList();
  }

  private NotificationPreferences preferences() {
    return session.stateProperty().get().preferences().notifications();
  }

  private Note note(List<Due> about, String title, String body) {
    String key = "reminder-" + ++count;
    posted.put(key, List.copyOf(about));
    return new Note(key, title, body, preferences().sound());
  }

  private void clicked(String key) {
    List<Due> about = posted.get(key);
    if (closed || about == null) {
      return;
    }
    if (about.size() > 1) {
      openList.run();
      return;
    }
    // The files may have changed since.
    Due due = about.getFirst();
    openEntry.accept(
        session.remindersProperty().get().due().stream()
            .filter(now -> now.reminder().id().equals(due.reminder().id()))
            .findFirst()
            .orElse(due)
            .reminder()
            .entry());
  }

  // --- The system --------------------------------------------------------------

  /**
   * Asks the system for the state, and shows notifications if it allows them, after a record on
   * disk that this is tried. The record goes when the process has survived it. No call is told to
   * {@link NativeTrials#call}: a question that the user has not answered when the application ends
   * is no reason to leave the notifications out the next time.
   *
   * @param again whether the user wants it although it has ended the application
   */
  private void call(boolean mayAsk, boolean again, List<Note> notes) {
    int now = request;
    trying++;
    trials.begin(
        NativePart.NOTIFICATIONS,
        again,
        verdict ->
            Platform.runLater(() -> {
              if (now != request) {
                finished();
                return;
              }
              switch (verdict) {
                case TRY -> begin(mayAsk, notes);
                case ENDED_THE_APPLICATION -> refused(State.ENDED_THE_APPLICATION, notes);
                case NOT_RECORDED -> refused(State.FAILED, notes);
              }
            }));
  }

  private void refused(State why, List<Note> notes) {
    notes.forEach(note -> posted.remove(note.key()));
    answered(why);
    finished();
  }

  private void begin(boolean mayAsk, List<Note> notes) {
    int now = request;
    used = true;
    // What was dismissed since is not shown any more.
    List<Note> due = notes.stream().filter(note -> posted.containsKey(note.key())).toList();
    background
        .slot()
        .submit(
            () -> {
              State answer = system.open(mayAsk);
              if (answer == State.ALLOWED) {
                due.forEach(system::post);
              }
              return answer;
            },
            answer -> {
              if (now == request) {
                if (answer == State.NO_ICON) {
                  waiting = Stream.concat(waiting.stream(), due.stream()).toList();
                } else if (answer != State.ALLOWED) {
                  due.forEach(note -> posted.remove(note.key()));
                }
                answered(answer);
              }
              if (answer == State.ALLOWED && !due.isEmpty()) {
                // The system shows it later, on its own.
                PauseTransition settling = new PauseTransition(SETTLING);
                settling.setOnFinished(_ -> finished());
                settling.play();
              } else {
                finished();
              }
            },
            failure -> {
              log(failure);
              if (now == request) {
                due.forEach(note -> posted.remove(note.key()));
                answered(State.FAILED);
              }
              finished();
            });
  }

  private void finished() {
    if (--trying == 0) {
      trials.end(NativePart.NOTIFICATIONS);
    }
  }

  /** The message of a failure is not trusted to say nothing of an entry. */
  private static void log(Throwable failure) {
    LOG.warning("The notifications of the system failed: {0}", LogValue.trace(failure));
  }

  private void answered(State answer) {
    if (state.get() == answer) {
      return;
    }
    state.set(answer);
    window.banners().clear(Banner.Subject.Kind.NOTIFICATIONS);
    // Those that the user has refused, or that cannot be, are told in the preferences only.
    switch (answer) {
      case NOT_ASKED -> tell(answer, "notifications.ask");
      case ENDED_THE_APPLICATION -> tell(answer, "presence.try-again");
      case FAILED -> tell(answer, null);
      default -> {}
    }
  }

  /**
   * @param action the key of what the user can do about it; null for nothing
   */
  private void tell(State now, String action) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.WARNING,
                Banner.Subject.of(Banner.Subject.Kind.NOTIFICATIONS),
                messages.text(key(now) + ".title"),
                messages.text(key(now) + ".text"),
                action == null
                    ? List.of()
                    : List.of(new Banner.Action(messages.text(action), () -> again(now)))));
  }

  /** Does what a notice offers, unless something else has happened since. */
  private void again(State said) {
    if (on && state.get() == said) {
      call(true, true, List.of());
    }
  }

  private static String key(State state) {
    return "notifications."
        + switch (state) {
          case NOT_ASKED -> "not-asked";
          case REFUSED -> "refused";
          case NOT_PACKAGED -> "not-packaged";
          case NO_ICON -> "no-icon";
          case FAILED -> "failed";
          case ENDED_THE_APPLICATION -> "ended";
          case OFF, ALLOWED -> throw new IllegalArgumentException(state.name());
        };
  }

  /** Takes the notifications away: a click on one that stays would start orgami again. */
  private void close() {
    if (closed) {
      return;
    }
    closed = true;
    request++;
    if (used) {
      try {
        CompletableFuture.runAsync(system::close, thread).get(LONGEST_END, TimeUnit.SECONDS);
      } catch (ExecutionException | TimeoutException e) {
        log(e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
    thread.shutdown();
  }
}
