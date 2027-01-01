package orgami.app.shell;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.Observable;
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
import orgami.app.model.CalendarNames;
import orgami.app.model.DayReminders;
import orgami.app.model.EventSource;
import orgami.app.model.SameItems;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.FileCalendar;
import orgami.app.platform.LinkOpener;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminders;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Starting;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.CalendarReminders;
import orgami.engine.preferences.CalendarSubscription;
import orgami.engine.preferences.Holiday;
import orgami.engine.preferences.Preferences;

/**
 * The events and the reminders of other calendars in the window (DEC-052): those of the system
 * (DEC-040), those of calendar files (DEC-041) and those of published addresses. Each source is
 * read while the preferences ask for it, kept in memory, and shown by the pages, which never wait
 * for it. None depends on another: one that is not there, that refuses or that fails leaves the
 * others as they are. What several calendars have is one item if the preferences want it so
 * (DEC-053). Nothing of them goes into a file or a log. Used on the JavaFX Application Thread.
 */
final class OtherCalendars implements EventSource {
  /** For how many days back what was done is known, whatever the days in sight. */
  private static final int LATELY = 7;

  /**
   * Days before those in sight from which the done reminders are read: the days before are there at
   * once, and one that was done some days before it was due is not missed.
   */
  private static final int MARGIN = 31;

  private final MainWindow window;
  private final Messages messages;
  private final Runnable changed;
  private final CalendarFileNotice files;
  private final SubscriptionNotice subscriptions;
  private final FileCalendar fileCalendar;
  private final AddressCalendar addresses;

  /** In the order in which an item that several have takes its calendar. */
  private final List<RunningSource<?>> sources;

  private final WakeWatch wake;
  private final ReadOnlyBooleanWrapper on = new ReadOnlyBooleanWrapper(this, "on");

  /** Whether one is on that is there on every system. */
  private final ReadOnlyBooleanWrapper plainOn = new ReadOnlyBooleanWrapper(this, "plainOn");

  private final ReadOnlyObjectWrapper<List<CalendarInfo>> calendars =
      new ReadOnlyObjectWrapper<>(this, "calendars", List.of());

  private CalendarNames names = CalendarNames.ALL;
  private boolean allDayEvents = true;
  private boolean merges = true;
  private DayReminders.Rule rule = DayReminders.Rule.DEFAULT;

  /** Those of the preferences, which are shown whether or not the events are. */
  private List<Holiday> holidays = List.of();

  private LocalDate today = LocalDate.EPOCH;

  /** Null before the first one. */
  private EventPopover popover;

  /** Opens the address of an event or of a reminder. */
  private LinkOpener opener = LinkOpener.NONE;

  /**
   * @param events those of the system
   * @param reminders those of the system
   * @param trials empty if the two call nothing native
   * @param files that of the files that the preferences name
   * @param paths gives those files
   * @param addresses that of the addresses that the preferences name
   * @param noneNamed whether the file of the preferences was read, is valid and names no address.
   *     Other preferences than its own may be in force, and then no copy of a calendar is removed
   * @param clock tells when the machine has slept
   * @param ready whether a folder is open
   * @param changed draws the page in sight again
   */
  OtherCalendars(
      MainWindow window,
      Messages messages,
      SystemCalendar events,
      SystemReminders reminders,
      Optional<NativeTrials> trials,
      FileCalendar files,
      Function<Preferences, List<Path>> paths,
      AddressCalendar addresses,
      BooleanSupplier noneNamed,
      Clock clock,
      ObservableBooleanValue ready,
      Runnable changed) {
    this.window = window;
    this.messages = messages;
    this.changed = changed;
    this.fileCalendar = files;
    this.addresses = addresses;
    this.files = new CalendarFileNotice(window, messages, files);
    this.subscriptions =
        new SubscriptionNotice(
            window,
            messages,
            addresses,
            clock,
            () -> source(CalendarSource.Kind.SUBSCRIPTIONS).refresh());
    // One at a time: the second question of the system comes after the answer to the first.
    Semaphore questions = new Semaphore(1, true);
    this.sources =
        Stream.of(
                CalendarSource.systemEvents(
                    events, notice(Banner.Subject.Kind.SYSTEM_CALENDAR, "calendar.system")),
                CalendarSource.systemReminders(
                    reminders, notice(Banner.Subject.Kind.SYSTEM_REMINDERS, "calendar.reminders")),
                new CalendarSource<>(
                    CalendarSource.Kind.FILES,
                    Optional.of(files),
                    Optional.of(files),
                    all -> Optional.of(paths.apply(all)).filter(some -> !some.isEmpty()),
                    files::setPaths,
                    () -> {},
                    _ -> Optional.empty(),
                    Optional.empty(),
                    this.files),
                new CalendarSource<>(
                    CalendarSource.Kind.SUBSCRIPTIONS,
                    Optional.of(addresses),
                    Optional.of(addresses),
                    Subscribed::of,
                    wish -> addresses.update(wish.wanted(), wish.dryRun()),
                    addresses::refresh,
                    all ->
                        !all.safety().dryRun() && noneNamed.getAsBoolean()
                            ? Optional.of(() -> addresses.update(List.of(), false))
                            : Optional.empty(),
                    Optional.empty(),
                    subscriptions))
            .<RunningSource<?>>map(source -> run(source, trials, questions))
            .toList();
    sources.forEach(source -> source.calendarsProperty().addListener((_, _, _) -> listCalendars()));
    this.wake =
        new WakeWatch(
            clock,
            () -> Platform.runLater(this::refreshAll),
            () -> {
              if (!addresses.subscriptions().isEmpty()) {
                Platform.runLater(subscriptions::look);
              }
            });
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            close();
          }
        });
    BooleanProperty shown = window.systemEventsProperty();
    window.commands().presentWhile(CommandId.TOGGLE_SYSTEM_EVENTS, on);
    window
        .commands()
        .on(
            CommandId.TOGGLE_SYSTEM_EVENTS,
            () -> {
              shown.set(!shown.get());
              refresh();
            },
            Bindings.and(ready, on),
            messages.text("palette.reason.no-folder"));
    window.commands().checkedWhile(CommandId.TOGGLE_SYSTEM_EVENTS, shown);
    window.commands().presentWhile(CommandId.REFRESH_CALENDARS, on);
    window
        .commands()
        .on(
            CommandId.REFRESH_CALENDARS,
            this::refreshAll,
            Bindings.and(ready, on),
            messages.text("palette.reason.no-folder"));
  }

  /** What the preferences say of the addresses. */
  private record Subscribed(List<CalendarSubscription> wanted, boolean dryRun) {
    static Optional<Subscribed> of(Preferences all) {
      return Optional.of(new Subscribed(all.calendar().subscriptions(), all.safety().dryRun()))
          .filter(one -> !one.wanted.isEmpty());
    }
  }

  private SourceNotice notice(Banner.Subject.Kind kind, String prefix) {
    return new SystemNotice(window, messages, kind, prefix, plainOn);
  }

  private <T> RunningSource<T> run(
      CalendarSource<T> source, Optional<NativeTrials> trials, Semaphore questions) {
    return new RunningSource<>(
        source,
        trials,
        questions,
        () -> doneSince(Optional.empty()),
        this::refresh,
        this::closePopover);
  }

  // --- The sources -------------------------------------------------------------

  /** Whether any source is on. */
  ReadOnlyBooleanProperty onProperty() {
    return on.getReadOnlyProperty();
  }

  /** Returns a source, for its state and for what the user can ask of it. */
  RunningSource<?> source(CalendarSource.Kind kind) {
    return sources.stream().filter(one -> one.kind() == kind).findFirst().orElseThrow();
  }

  /** Every source, in the order of the preferences of an item. */
  List<RunningSource<?>> sources() {
    return sources;
  }

  /** Reads every source that is on again. The user is asked nothing. */
  void refreshAll() {
    sources.forEach(RunningSource::refresh);
  }

  /** Tells when the machine has slept. */
  WakeWatch wake() {
    return wake;
  }

  /** What was read of the calendar files. */
  FileCalendar.Report files() {
    return files.report();
  }

  /**
   * How each calendar that is published at an address stood when it was last told, in the order of
   * the preferences; none while there is none. {@link orgami.app.model.SubscriptionWords} says it.
   */
  List<SubscribedCalendar> subscriptions() {
    return subscriptions.subscriptionsProperty().get();
  }

  /** Follows {@link #subscriptions}. */
  ReadOnlyObjectProperty<List<SubscribedCalendar>> subscriptionsProperty() {
    return subscriptions.subscriptionsProperty();
  }

  /** What was found at each place of the calendar files; on any thread, and it may wait. */
  List<FileCalendar.Finding> findings() {
    return fileCalendar.findings();
  }

  /** The calendars of the addresses, as they are now and not as they were last told. */
  AddressCalendar addresses() {
    return addresses;
  }

  /** Whether what several calendars have is one item, by the preferences followed last. */
  boolean merges() {
    return merges;
  }

  /** Whether the window shows what other calendars have. */
  boolean shows() {
    return isShown();
  }

  /** What the preferences window says of all the sources; empty if there is nothing to say. */
  ObservableValue<String> words() {
    return Bindings.createStringBinding(
        () ->
            sources.stream()
                .map(source -> source.words().getValue())
                .filter(words -> !words.isEmpty())
                .collect(Collectors.joining(" ")),
        sources.stream().map(RunningSource::words).toArray(Observable[]::new));
  }

  /** Which reminders a day shows, by the preferences followed last. */
  DayReminders.Rule rule() {
    return rule;
  }

  /** Follows the preferences, before the page is drawn. */
  void follow(SessionState after) {
    today = after.today();
    if (after.phase() instanceof Starting || after.hasInvalidPreferences()) {
      return;
    }
    Preferences preferences = after.preferences();
    holidays = preferences.agenda().holidays();
    CalendarPreferences wish = preferences.calendar();
    names = new CalendarNames(wish.systemCalendars(), wish.hiddenCalendars());
    allDayEvents = wish.allDayEvents();
    merges = wish.mergeDuplicates();
    CalendarReminders shown = wish.reminders();
    rule = new DayReminders.Rule(shown.showDone(), shown.lateDays());
    sources.forEach(source -> source.follow(preferences));
    plainOn.set(sources.stream().anyMatch(source -> source.isOn() && !source.needsPermission()));
    on.set(sources.stream().anyMatch(RunningSource::isOn));
    wake.setOn(on.get());
    if (!on.get()) {
      closePopover();
    }
  }

  /**
   * Ends with the window what looks at files and addresses by itself. The sources of the system are
   * left as they are: nothing native is called at the end.
   */
  private void close() {
    wake.setOn(false);
    sources.stream().filter(source -> !source.needsPermission()).forEach(RunningSource::close);
  }

  private void listCalendars() {
    calendars.set(
        sources.stream().flatMap(source -> source.calendarsProperty().get().stream()).toList());
  }

  // --- What they have ----------------------------------------------------------

  /** The holidays of the preferences are in no calendar, and so never one with an event. */
  @Override
  public List<SystemEvent> between(LocalDate first, LocalDate last) {
    String word = messages.text("calendar.holiday");
    List<SystemEvent> all = new ArrayList<>();
    for (Holiday holiday : holidays) {
      holiday
          .between(first, last)
          .forEach(day -> all.add(SystemEvent.holiday(holiday.name(), day, word)));
    }
    if (isShown()) {
      List<List<SystemEvent>> found = shownEvents(source -> source.events(first, last));
      all.addAll(merges ? SameItems.events(found) : together(found));
    }
    return List.copyOf(all);
  }

  @Override
  public List<SystemReminder> reminders(LocalDate first, LocalDate last) {
    return remindersOf(
        doneSince(Optional.of(first)),
        reminder ->
            reminder.due().filter(day -> !day.isBefore(first) && !day.isAfter(last)).isPresent());
  }

  /** Those that are done are among them only if the preferences show them. */
  @Override
  public List<SystemReminder> allReminders() {
    return remindersOf(doneSince(Optional.empty()), _ -> true);
  }

  private List<SystemReminder> remindersOf(LocalDate done, Predicate<SystemReminder> wanted) {
    if (!isShown()) {
      return List.of();
    }
    List<List<SystemReminder>> found =
        shownReminders(source -> source.reminders(done)).stream()
            .map(some -> some.stream().filter(wanted).toList())
            .toList();
    return merges ? SameItems.reminders(found) : together(found);
  }

  @Override
  public List<CalendarInfo> calendars() {
    return calendars.get();
  }

  /** Follows {@link #calendars}. */
  ReadOnlyObjectProperty<List<CalendarInfo>> calendarsProperty() {
    return calendars.getReadOnlyProperty();
  }

  /**
   * Returns how many items fewer there are to show because what several calendars have is one. It
   * counts what is in memory now: the events of the days that were read, which are about a month on
   * each side of those in sight, and every reminder. An event that is repeated counts each time. It
   * is counted when it is asked for, and reads nothing. 0 while nothing is merged or shown.
   */
  int merged() {
    if (!merges || !isShown()) {
      return 0;
    }
    List<List<SystemEvent>> events = shownEvents(RunningSource::knownEvents);
    List<List<SystemReminder>> reminders = shownReminders(RunningSource::knownReminders);
    return together(events).size()
        - SameItems.events(events).size()
        + together(reminders).size()
        - SameItems.reminders(reminders).size();
  }

  private boolean isShown() {
    return window.systemEventsProperty().get();
  }

  /** Returns, for each source that has events, those of the calendars that are shown. */
  private List<List<SystemEvent>> shownEvents(
      Function<RunningSource<?>, List<SystemEvent>> events) {
    return sources.stream()
        .filter(RunningSource::hasEvents)
        .map(source ->
            events.apply(source).stream()
                .filter(event -> names.shows(event) && (allDayEvents || !event.allDay()))
                .toList())
        .toList();
  }

  private List<List<SystemReminder>> shownReminders(
      Function<RunningSource<?>, List<SystemReminder>> reminders) {
    return sources.stream()
        .filter(RunningSource::hasReminders)
        .map(source ->
            reminders.apply(source).stream()
                .filter(reminder -> names.shows(reminder) && (rule.showDone() || !reminder.done()))
                .toList())
        .toList();
  }

  private static <T> List<T> together(List<List<T>> sources) {
    return sources.stream().flatMap(List::stream).toList();
  }

  /**
   * From which day on the reminders that are done are needed; none is done on the last day there
   * is.
   *
   * @param first the first day in sight, if it matters
   */
  private LocalDate doneSince(Optional<LocalDate> first) {
    if (!rule.showDone()) {
      return LocalDate.MAX;
    }
    LocalDate lately = today.minusDays(LATELY);
    return first
        .map(day -> day.minusDays(MARGIN))
        .filter(day -> day.isBefore(lately))
        .orElse(lately);
  }

  private void refresh() {
    if (!isShown()) {
      closePopover();
    }
    changed.run();
  }

  // --- One event or reminder ---------------------------------------------------

  /** Sets what opens the address that one of them has. */
  void setLinkOpener(LinkOpener value) {
    opener = value;
  }

  /** Shows what there is to know of an event, beside where it is. */
  void show(SystemEvent event, Node beside) {
    show(new EventPopover(messages, window.overlay(), event, today), beside);
  }

  /** Shows what there is to know of a reminder, beside where it is. */
  void show(SystemReminder reminder, Node beside) {
    show(new EventPopover(messages, window.overlay(), reminder, today), beside);
  }

  /** In the place of the one before: there is one at a time. */
  private void show(EventPopover next, Node beside) {
    closePopover();
    next.setLinkOpener(opener);
    popover = next;
    popover.show(beside);
  }

  private void closePopover() {
    if (popover != null) {
      popover.close();
      popover = null;
    }
  }
}
