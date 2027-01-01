package orgami.app.shell;

import java.time.LocalDate;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Node;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.views.SystemRemindersPage;
import orgami.app.views.SystemRemindersPage.Action;
import orgami.app.views.SystemRemindersPage.Nothing;
import orgami.app.work.Background;

/**
 * The page of the reminders of the system in the window, with its command, which is there while any
 * other calendar is on: whether a file has reminders is known only once it is read, and the page
 * says what to connect if there are none. Used on the JavaFX Application Thread.
 */
final class SystemReminderActions {
  private final MainWindow window;
  private final Messages messages;
  private final OtherCalendars calendars;
  private final Runnable openPreferences;
  private final SystemRemindersPage page;
  private LocalDate today = LocalDate.EPOCH;

  /**
   * @param ready whether a folder is open
   * @param open goes to the page
   * @param openPreferences opens the preferences window on the page of the other calendars
   */
  SystemReminderActions(
      MainWindow window,
      Background background,
      Messages messages,
      OtherCalendars calendars,
      ObservableBooleanValue ready,
      Runnable open,
      Runnable openPreferences) {
    this.window = window;
    this.messages = messages;
    this.calendars = calendars;
    this.openPreferences = openPreferences;
    this.page =
        new SystemRemindersPage(background, messages, calendars, this::nothing, calendars::show);
    // The names of the lists come on their own, and give the order.
    calendars
        .calendarsProperty()
        .addListener((_, _, _) -> {
          if (page.node().getScene() != null) {
            refresh();
          }
        });
    window.commands().presentWhile(CommandId.SHOW_SYSTEM_REMINDERS, calendars.onProperty());
    window
        .commands()
        .on(
            CommandId.SHOW_SYSTEM_REMINDERS,
            open,
            Bindings.and(ready, calendars.onProperty()),
            messages.text("palette.reason.no-folder"));
  }

  SystemRemindersPage page() {
    return page;
  }

  Node node() {
    return page.node();
  }

  /** Shows the page on a day, by the preferences that the other calendars have followed. */
  void show(LocalDate day) {
    today = day;
    refresh();
  }

  /** What the other calendars have has changed. */
  void refresh() {
    page.show(today, calendars.rule().showDone());
  }

  // --- Nothing to show -----------------------------------------------------------

  private Nothing nothing() {
    RunningSource<?> system = calendars.source(CalendarSource.Kind.SYSTEM_REMINDERS);
    boolean anyList =
        calendars.calendars().stream()
            .anyMatch(calendar -> calendar.kind() == CalendarInfo.Kind.REMINDERS);
    if (calendars.sources().stream()
        .anyMatch(source ->
            source.isOn() && source.hasReminders() && source.stateProperty().get() == State.OFF)) {
      return new Nothing(messages.text("list.loading"), "", Optional.empty());
    }
    if (!system.isOn() && !anyList) {
      return new Nothing(
          messages.text("system-reminders.off.title"),
          messages.text("system-reminders.off.text"),
          Optional.of(new Action(messages.text("system-reminders.off.open"), openPreferences)));
    }
    if (!window.systemEventsProperty().get()) {
      return new Nothing(
          messages.text("system-reminders.hidden.title"),
          messages.text("system-reminders.hidden.text"),
          Optional.of(
              new Action(
                  messages.text("command.toggle-system-events"),
                  window.commands().get(CommandId.TOGGLE_SYSTEM_EVENTS)::run)));
    }
    return system.isOn() ? ofSystem(system, anyList) : none();
  }

  /** Those of the system are wanted: says what the system answers, as its notice does. */
  private Nothing ofSystem(RunningSource<?> system, boolean anyList) {
    return switch (system.stateProperty().get()) {
      case NOT_ASKED ->
          new Nothing(
              messages.text("calendar.reminders.not-asked.title"),
              // The words of the source send to its notice: here the button is under them.
              messages.text("system-reminders.not-asked.text"),
              Optional.of(new Action(messages.text("calendar.system.ask"), system::ask)));
      case ENDED_THE_APPLICATION ->
          said("ended", Optional.of(new Action(messages.text("presence.try-again"), system::ask)));
      case REFUSED -> said("refused", Optional.empty());
      case FAILED -> said("failed", Optional.empty());
      case NOT_AVAILABLE -> anyList ? none() : said("not-available", Optional.empty());
      case OFF, ALLOWED -> none();
    };
  }

  private Nothing said(String state, Optional<Action> action) {
    return new Nothing(
        messages.text("calendar.reminders." + state + ".title"),
        messages.text("calendar.reminders." + state + ".text"),
        action);
  }

  private Nothing none() {
    return new Nothing(
        messages.text("system-reminders.none.title"),
        messages.text("system-reminders.none.text"),
        Optional.empty());
  }
}
