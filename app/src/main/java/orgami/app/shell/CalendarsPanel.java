package orgami.app.shell;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.controls.CalendarsPopover;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.Banner;
import orgami.app.model.CalendarLines;
import orgami.app.model.CalendarLines.Group;
import orgami.app.model.CalendarLines.Id;
import orgami.app.model.CalendarLines.Reading;
import orgami.app.model.CalendarNames;
import orgami.app.model.SubscriptionWords;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.session.EditOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Starting;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;

/**
 * The panel Calendars (plan/UI.md §16): what the boxes of the other calendars show, in the sidebar
 * and in the popover, and what a click on one writes. The boxes change at once; the preference is
 * written after it, one change at a time, and the pages follow the file. No source is read for it.
 * Used on the JavaFX Application Thread.
 */
final class CalendarsPanel {
  private static final PreferencePath ONLY = PreferencePath.of("calendar", "system_calendars");
  private static final PreferencePath HIDDEN = PreferencePath.of("calendar", "hidden_calendars");

  /** What the user wants of a calendar. */
  private record Choice(CalendarInfo calendar, boolean shown) {}

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final OtherCalendars others;
  private final Runnable preferences;
  private final ReadOnlyObjectWrapper<CalendarLines> lines =
      new ReadOnlyObjectWrapper<>(this, "lines", CalendarLines.NONE);

  /** What the boxes show: the preferences, with what is not written yet. */
  private CalendarNames names = CalendarNames.ALL;

  /** What is not in the file yet, in the order of the clicks. */
  private final List<Choice> waiting = new ArrayList<>();

  private boolean writing;
  private Optional<CalendarsPopover> popover = Optional.empty();

  /**
   * @param ready whether a folder is open
   * @param preferences opens the page Other calendars of the preferences
   */
  CalendarsPanel(
      MainWindow window,
      Session session,
      Messages messages,
      OtherCalendars others,
      ObservableBooleanValue ready,
      Runnable preferences) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.others = others;
    this.preferences = preferences;
    others.calendarsProperty().addListener((_, _, _) -> update());
    others.subscriptionsProperty().addListener((_, _, _) -> update());
    for (RunningSource<?> source : others.sources()) {
      source.onProperty().addListener((_, _, _) -> update());
      source.stateProperty().addListener((_, _, _) -> update());
      source.words().addListener((_, _, _) -> update());
    }
    lines.addListener((_, _, now) -> popover.ifPresent(open -> open.show(now)));
    window
        .commands()
        .on(CommandId.CALENDARS, this::open, ready, messages.text("palette.reason.no-folder"));
    window
        .commands()
        .refuseWhile(
            CommandId.CALENDARS,
            window.sheets().openProperty(),
            messages.text("palette.reason.sheet"));
  }

  /** The calendars with their boxes, of every source that is on. */
  ReadOnlyObjectProperty<CalendarLines> linesProperty() {
    return lines.getReadOnlyProperty();
  }

  /** Follows the preferences. */
  void follow(SessionState after) {
    // What is being written is newer than what was read.
    if (!writing && !(after.phase() instanceof Starting) && !after.hasInvalidPreferences()) {
      names = names(after.preferences());
      update();
    }
  }

  private static CalendarNames names(Preferences preferences) {
    CalendarPreferences calendar = preferences.calendar();
    return new CalendarNames(calendar.systemCalendars(), calendar.hiddenCalendars());
  }

  /** What a file says; if it has errors, it says nothing, and what was read before it applies. */
  private CalendarNames names(PreferencesDocument document) {
    return names(
        document.result().hasErrors()
            ? session.stateProperty().get().preferences()
            : document.result().preferences());
  }

  private void update() {
    Map<Group, Reading> on = new EnumMap<>(Group.class);
    for (RunningSource<?> source : others.sources()) {
      if (source.isOn()) {
        on.put(
            group(source.kind()),
            new Reading(source.stateProperty().get(), source.words().getValue()));
      }
    }
    lines.set(CalendarLines.of(others.calendars(), names, on, this::unread, messages));
  }

  /** Every source is named, so that a new one has to say where its calendars are. */
  private static Group group(CalendarSource.Kind kind) {
    return switch (kind) {
      case SYSTEM_EVENTS -> Group.SYSTEM;
      case SYSTEM_REMINDERS -> Group.REMINDERS;
      case FILES -> Group.FILES;
      case SUBSCRIPTIONS -> Group.ADDRESSES;
    };
  }

  /**
   * Says in a few words that a calendar by address is not read, at the right of its line. The other
   * sources have no calendar while they are not read: their title says it.
   */
  private Optional<String> unread(Id id) {
    if (id.group() != Group.ADDRESSES) {
      return Optional.empty();
    }
    // Of those that look the same, the lines are in the order of the preferences, as these are.
    return AddressCalendar.listed(others.subscriptions()).stream()
        .filter(one -> one.calendars().contains(id.calendar()))
        .skip(id.nth())
        .findFirst()
        .flatMap(one ->
            new SubscriptionWords(messages, ZoneId.systemDefault(), session.clock().instant())
                .unread(one.subscription()));
  }

  // --- What the user asks for --------------------------------------------------

  /** Opens the popover at the button of the header in sight, or in the middle of the window. */
  void open() {
    popover.ifPresent(CalendarsPopover::close);
    CalendarsPopover opened =
        new CalendarsPopover(
            messages,
            window.overlay(),
            new CalendarsPopover.Owner() {
              @Override
              public void toggle(Id calendar) {
                CalendarsPanel.this.toggle(calendar);
              }

              @Override
              public void refresh() {
                others.refreshAll();
              }

              @Override
              public void ask(Group source) {
                CalendarsPanel.this.ask(source);
              }

              @Override
              public void showReminders() {
                CalendarsPanel.this.showReminders();
              }

              @Override
              public void openPreferences() {
                preferences.run();
              }
            });
    popover = Optional.of(opened);
    opened.show(lines.get());
    opened.open(window.calendarsButton());
  }

  /** The popover, if it is open. */
  Optional<CalendarsPopover> popover() {
    return popover.filter(CalendarsPopover::isOpen);
  }

  private void showReminders() {
    window.commands().get(CommandId.SHOW_SYSTEM_REMINDERS).run();
  }

  /** Makes the menu of the title in the sidebar: the foot of the popover. */
  ContextMenu menu() {
    MenuItem refresh = new MenuItem(messages.text("command.refresh-calendars"));
    refresh.setOnAction(_ -> others.refreshAll());
    Command command = window.commands().get(CommandId.SHOW_SYSTEM_REMINDERS);
    MenuItem reminders = new MenuItem(messages.text("system-reminders.title"));
    reminders.setVisible(command.present().get());
    reminders.setDisable(command.disabled().get());
    reminders.setOnAction(_ -> showReminders());
    MenuItem page = new MenuItem(messages.text("calendars.preferences"));
    page.setOnAction(_ -> preferences.run());
    return new ContextMenu(refresh, reminders, page);
  }

  /** Has the system ask for the access to a source, if it never did, or tries it again. */
  void ask(Group group) {
    others.sources().stream()
        .filter(source -> group(source.kind()) == group)
        .forEach(RunningSource::ask);
  }

  /** Shows a calendar that is hidden, or hides one that is shown, and writes it. */
  void toggle(Id id) {
    Optional<Choice> choice =
        lines
            .get()
            .line(id)
            .filter(CalendarLines.Line::named)
            .map(line -> new Choice(line.calendar(), !line.shown()));
    Optional<PreferencesDocument> document = session.documentProperty().get();
    if (choice.isEmpty() || document.isEmpty()) {
      return;
    }
    waiting.add(choice.get());
    names = with(names, List.of(choice.get()));
    update();
    if (!writing) {
      write(document.get(), true);
    }
  }

  private CalendarNames with(CalendarNames before, List<Choice> choices) {
    CalendarNames after = before;
    for (Choice choice : choices) {
      after = after.with(choice.calendar(), choice.shown(), others.calendars());
    }
    return after;
  }

  /**
   * @param again whether to change the other document if the file has changed meanwhile
   */
  private void write(PreferencesDocument seen, boolean again) {
    List<Choice> sent = List.copyOf(waiting);
    CalendarNames before = names(seen);
    CalendarNames after = with(before, sent);
    List<PreferencesChange> changes = new ArrayList<>();
    change(ONLY, before.only(), after.only()).ifPresent(changes::add);
    change(HIDDEN, before.hidden(), after.hidden()).ifPresent(changes::add);
    if (changes.isEmpty()) {
      written(seen, sent.size());
      return;
    }
    writing = true;
    session.edit(
        seen,
        changes,
        outcome -> {
          switch (outcome) {
            case EditOutcome.Written(PreferencesDocument now) -> {
              window.banners().clear(Banner.Subject.Kind.PREFERENCES);
              written(now, sent.size());
            }
            case EditOutcome.Outdated(PreferencesDocument now) when again -> write(now, false);
            case EditOutcome.Outdated(PreferencesDocument now) ->
                refuse(now, Phrase.of(Phrase.Kind.CHANGED_MEANWHILE));
            case EditOutcome.Refused(Phrase reason, _) -> refuse(seen, reason);
            case EditOutcome.Failed(Phrase reason) -> refuse(seen, reason);
          }
        });
  }

  private static Optional<PreferencesChange> change(
      PreferencePath path, List<String> before, List<String> after) {
    return after.equals(before)
        ? Optional.empty()
        : Optional.of(
            after.isEmpty()
                ? new PreferencesChange.Remove(path)
                : new PreferencesChange.Set(path, after));
  }

  private void written(PreferencesDocument now, int sent) {
    waiting.subList(0, sent).clear();
    if (waiting.isEmpty()) {
      settle(now);
    } else {
      write(now, true);
    }
  }

  private void settle(PreferencesDocument now) {
    writing = false;
    names = names(now);
    update();
  }

  /** The boxes are again as what applies. */
  private void refuse(PreferencesDocument now, Phrase reason) {
    waiting.clear();
    settle(now);
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.REFUSAL,
                new Banner.Subject(Banner.Subject.Kind.PREFERENCES, Optional.empty(), ""),
                messages.text("calendars.not-changed"),
                Phrases.text(reason, messages),
                List.of()));
  }
}
