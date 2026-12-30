package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import orgami.app.command.CommandId;
import orgami.app.controls.EventPopover;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.EventSource;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Starting;
import orgami.app.work.Background;
import orgami.engine.preferences.CalendarPreferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The events of the calendar of the system in the window (DEC-040): they are read while the
 * preferences ask for them, kept in memory for the days in sight, and shown by the pages, which
 * never wait for them. Nothing of them goes into a file or a log. Used on the JavaFX Application
 * Thread.
 */
final class SystemEventActions implements EventSource {
  private static final Log LOG = Log.of(SystemEventActions.class);

  /** Days read on each side of those in sight, so that the next page is there at once. */
  private static final int MARGIN = 31;

  /** Some days, both included. */
  private record Days(LocalDate first, LocalDate last) {
    boolean contains(Days other) {
      return !other.first.isBefore(first) && !other.last.isAfter(last);
    }
  }

  private final MainWindow window;
  private final Messages messages;
  private final SystemCalendar calendar;
  private final Runnable changed;

  /** One thread of its own: the system may take its time, and no other work has to wait for it. */
  private final Background background =
      new Background(
          Executors.newSingleThreadExecutor(
              work -> Thread.ofPlatform().daemon().name("orgami-calendar").unstarted(work)));

  private final Background.Slot access = background.slot();
  private final Background.Slot reading = background.slot();
  private final ReadOnlyObjectWrapper<State> state =
      new ReadOnlyObjectWrapper<>(this, "state", State.OFF);
  private final ReadOnlyBooleanWrapper asked = new ReadOnlyBooleanWrapper(this, "asked");

  /** Whether the preferences were followed once: from then on, the user has turned them on. */
  private boolean started;

  private List<String> calendars = List.of();
  private LocalDate today = LocalDate.EPOCH;

  /** Null without any. */
  private Days known;

  /** What is on its way, or was read last; null if nothing was asked for. */
  private Days wanted;

  private List<SystemEvent> events = List.of();

  /** Null before the first one. */
  private EventPopover popover;

  /**
   * @param ready whether a folder is open
   * @param changed draws the page in sight again
   */
  SystemEventActions(
      MainWindow window,
      Messages messages,
      SystemCalendar calendar,
      ObservableBooleanValue ready,
      Runnable changed) {
    this.window = window;
    this.messages = messages;
    this.calendar = calendar;
    this.changed = changed;
    calendar.setOnChange(() -> Platform.runLater(this::changedOutside));
    BooleanProperty shown = window.systemEventsProperty();
    window.commands().presentWhile(CommandId.TOGGLE_SYSTEM_EVENTS, asked);
    window
        .commands()
        .on(
            CommandId.TOGGLE_SYSTEM_EVENTS,
            () -> {
              shown.set(!shown.get());
              refresh();
            },
            Bindings.and(ready, asked),
            messages.text("palette.reason.no-folder"));
    window.commands().checkedWhile(CommandId.TOGGLE_SYSTEM_EVENTS, shown);
  }

  ReadOnlyObjectProperty<State> stateProperty() {
    return state.getReadOnlyProperty();
  }

  /** Whether the preferences ask for events. */
  ReadOnlyBooleanProperty askedProperty() {
    return asked.getReadOnlyProperty();
  }

  /** What the preferences window says of the state; empty if there is nothing to say. */
  ObservableValue<String> words() {
    return state.map(now ->
        switch (now) {
          case OFF -> "";
          case ALLOWED -> messages.text("calendar.system.allowed");
          default -> messages.text(key(now) + ".title") + " " + messages.text(key(now) + ".text");
        });
  }

  /** Follows the preferences, before the page is drawn. */
  void follow(SessionState after) {
    today = after.today();
    if (after.phase() instanceof Starting || after.hasInvalidPreferences()) {
      return;
    }
    CalendarPreferences wish = after.preferences().calendar();
    boolean launch = !started;
    started = true;
    calendars = wish.systemCalendars();
    if (wish.systemEvents() && !asked.get()) {
      asked.set(true);
      open(!launch);
    } else if (!wish.systemEvents() && asked.get()) {
      asked.set(false);
      turnOff();
    }
  }

  // --- Access ------------------------------------------------------------------

  private void open(boolean mayAsk) {
    access.submit(() -> calendar.open(mayAsk), this::answered, this::failed);
  }

  private void answered(State answer) {
    tell(answer);
    if (answer == State.ALLOWED) {
      // The pages say which days they need.
      Days again = wanted;
      wanted = null;
      if (again == null) {
        refresh();
      } else {
        read(again);
      }
    } else {
      forget();
      refresh();
    }
  }

  private void failed(Throwable failure) {
    // Its message is not trusted to say nothing of the events.
    LOG.error("The calendar of the system could not be read: {0}", LogValue.type(failure));
    answered(State.FAILED);
  }

  private void turnOff() {
    reading.cancel();
    access.submit(
        () -> {
          calendar.close();
          return true;
        },
        _ -> {},
        failure ->
            LOG.warning("The calendar of the system was not closed: {0}", LogValue.type(failure)));
    state.set(State.OFF);
    window.banners().clear(Banner.Subject.Kind.SYSTEM_CALENDAR);
    forget();
    refresh();
  }

  private void changedOutside() {
    if (asked.get()) {
      open(false);
    }
  }

  private void forget() {
    reading.cancel();
    known = null;
    wanted = null;
    events = List.of();
    closePopover();
  }

  /** Says once what the user can do about it. */
  private void tell(State now) {
    if (state.get() == now) {
      return;
    }
    state.set(now);
    window.banners().clear(Banner.Subject.Kind.SYSTEM_CALENDAR);
    if (now == State.ALLOWED || now == State.OFF) {
      return;
    }
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.WARNING,
                Banner.Subject.of(Banner.Subject.Kind.SYSTEM_CALENDAR),
                messages.text(key(now) + ".title"),
                messages.text(key(now) + ".text"),
                now == State.NOT_ASKED
                    ? List.of(
                        new Banner.Action(messages.text("calendar.system.ask"), () -> open(true)))
                    : List.of()));
  }

  private static String key(State state) {
    return "calendar.system."
        + switch (state) {
          case NOT_ASKED -> "not-asked";
          case REFUSED -> "refused";
          case NOT_AVAILABLE -> "not-available";
          case FAILED -> "failed";
          case OFF, ALLOWED -> throw new IllegalArgumentException(state.name());
        };
  }

  // --- Events ------------------------------------------------------------------

  @Override
  public List<SystemEvent> between(LocalDate first, LocalDate last) {
    if (state.get() != State.ALLOWED || !window.systemEventsProperty().get()) {
      return List.of();
    }
    Days days = new Days(first, last);
    if (wanted == null || !wanted.contains(days)) {
      read(new Days(first.minusDays(MARGIN), last.plusDays(MARGIN)));
    }
    return known == null
        ? List.of()
        : events.stream()
            .filter(event -> !event.lastDay().isBefore(first) && !event.firstDay().isAfter(last))
            .filter(event -> calendars.isEmpty() || calendars.contains(event.calendar()))
            .toList();
  }

  private void read(Days days) {
    wanted = days;
    reading.submit(
        () -> List.copyOf(calendar.events(days.first(), days.last())),
        found -> {
          boolean same = days.equals(known) && found.equals(events);
          known = days;
          events = found;
          if (!same) {
            refresh();
          }
        },
        this::failed);
  }

  private void refresh() {
    if (!window.systemEventsProperty().get()) {
      closePopover();
    }
    changed.run();
  }

  // --- One event ---------------------------------------------------------------

  /** Shows what there is to know of an event, beside where it is. */
  void show(SystemEvent event, Node beside) {
    closePopover();
    popover = new EventPopover(messages, window.overlay(), event, today);
    popover.show(beside);
  }

  private void closePopover() {
    if (popover != null) {
      popover.close();
      popover = null;
    }
  }
}
