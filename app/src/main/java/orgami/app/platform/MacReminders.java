package orgami.app.platform;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.EventKit.Due;
import orgami.app.platform.EventKit.Entity;
import orgami.app.platform.EventKit.FoundReminder;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemReminder.Priority;

/**
 * The reminders of macOS (DEC-052): what is asked of {@link EventKit}, and when. It decides as
 * {@link MacCalendar} does, with a permission and an {@link EventKit} of its own.
 */
final class MacReminders implements SystemReminders {
  /** Why the application reads reminders, on macOS 14 or later. */
  static final String FULL_ACCESS_USAGE = "NSRemindersFullAccessUsageDescription";

  /** The same, before macOS 14. */
  static final String USAGE = "NSRemindersUsageDescription";

  /** How long the user may think before the thread is free again. A later answer is a change. */
  private static final Duration LONGEST_QUESTION = Duration.ofMinutes(2);

  /** How long the system may take to give the reminders. It asks nobody then. */
  static final Duration LONGEST_READING = Duration.ofSeconds(30);

  private final EventKit kit;
  private final Supplier<ZoneId> zone;

  private volatile Runnable onChange = () -> {};

  /** Whether changes are told. Written and told under the lock of this object. */
  private boolean open;

  private boolean allowed;

  /** The code of the name that the system does not know; null until the system was asked. */
  private volatile OptionalInt missing;

  /** How often the calendars could not be read. */
  private final AtomicLong failedCalendars = new AtomicLong();

  MacReminders(EventKit kit, Supplier<ZoneId> zone) {
    this.kit = kit;
    this.zone = zone;
  }

  @Override
  public State open(boolean mayAsk) {
    if (!MacCalendar.mayAskTheSystem(kit.info(FULL_ACCESS_USAGE), kit.info(USAGE))) {
      return State.NOT_AVAILABLE;
    }
    if (missing == null) {
      missing = EventKitNames.code(kit.missing());
    }
    if (missing.isPresent()) {
      return State.NOT_AVAILABLE;
    }
    State state = MacCalendar.state(kit.status(Entity.REMINDERS));
    if (state == State.NOT_ASKED && !mayAsk) {
      return state;
    }
    boolean known = isOpen();
    watch();
    if (state == State.NOT_ASKED) {
      known = true;
      kit.ask(Entity.REMINDERS, LONGEST_QUESTION);
      state = MacCalendar.state(kit.status(Entity.REMINDERS));
    }
    if (known && !allowed && state == State.ALLOWED) {
      kit.renew();
    }
    allowed = state == State.ALLOWED;
    return state;
  }

  private synchronized boolean isOpen() {
    return open;
  }

  private void watch() {
    if (!isOpen()) {
      // Before the call: what it leaves behind if it fails halfway is for close().
      synchronized (this) {
        open = true;
      }
      kit.watch(this::changed);
    }
  }

  private synchronized void changed() {
    if (open) {
      onChange.run();
    }
  }

  @Override
  public List<SystemReminder> reminders(LocalDate doneSince) throws IOException {
    ZoneId here = zone.get();
    List<SystemReminder> reminders = new ArrayList<>();
    try {
      kit.readReminders(
          LONGEST_READING,
          found -> {
            SystemReminder reminder = reminder(found, here);
            if (!reminder.done() || reminder.isDoneSince(doneSince)) {
              reminders.add(reminder);
            }
          });
    } catch (RuntimeException | Error e) {
      throw new IOException("the reminders of the system were not read", e);
    }
    return reminders;
  }

  @Override
  public List<CalendarInfo> calendars() {
    if (!allowed) {
      return List.of();
    }
    try {
      return kit.calendars(Entity.REMINDERS).stream()
          .map(list ->
              new CalendarInfo(
                  list.name(),
                  list.account(),
                  list.color().flatMap(MacCalendar::color),
                  Kind.REMINDERS,
                  Origin.SYSTEM))
          .toList();
    } catch (RuntimeException | Error e) {
      // The reminders are there without them.
      failedCalendars.incrementAndGet();
      return List.of();
    }
  }

  @Override
  public OptionalInt missingName() {
    OptionalInt known = missing;
    return known == null ? OptionalInt.empty() : known;
  }

  @Override
  public Map<Integer, Long> unansweredNames() {
    return kit.unanswered();
  }

  @Override
  public long failedCalendarReadings() {
    return failedCalendars.get();
  }

  @Override
  public void setOnChange(Runnable action) {
    onChange = action;
  }

  @Override
  public void close() {
    synchronized (this) {
      if (!open) {
        return;
      }
      open = false;
    }
    allowed = false;
    kit.close();
  }

  // --- Without the system ----------------------------------------------------

  static SystemReminder reminder(FoundReminder found, ZoneId zone) {
    return new SystemReminder(
        found.title(),
        found.due().flatMap(MacReminders::day),
        found.due().flatMap(MacReminders::time),
        found.done(),
        found.doneAt().filter(Double::isFinite).map(seconds -> day(seconds, zone)),
        priority(found.priority()),
        found.calendar(),
        found.account(),
        found.color().flatMap(MacCalendar::color),
        found.notes(),
        found.address());
  }

  /**
   * Returns the day that the parts state, if they are those of one. They are read as the clock on
   * the wall shows them, in whatever time zone they say they are: a reminder set for another zone
   * is shown at the time that was written, not at the time that it is here.
   */
  private static Optional<LocalDate> day(Due due) {
    if (due.year() == Due.UNDEFINED || due.month() == Due.UNDEFINED || due.day() == Due.UNDEFINED) {
      return Optional.empty();
    }
    try {
      return Optional.of(
          LocalDate.of(
              Math.toIntExact(due.year()),
              Math.toIntExact(due.month()),
              Math.toIntExact(due.day())));
    } catch (ArithmeticException | DateTimeException e) {
      return Optional.empty();
    }
  }

  /** Returns the time of the parts; one that is due on a day only has no hour. */
  private static Optional<LocalTime> time(Due due) {
    if (due.hour() == Due.UNDEFINED || due.minute() == Due.UNDEFINED) {
      return Optional.empty();
    }
    try {
      return Optional.of(LocalTime.of(Math.toIntExact(due.hour()), Math.toIntExact(due.minute())));
    } catch (ArithmeticException | DateTimeException e) {
      return Optional.empty();
    }
  }

  private static LocalDate day(double seconds, ZoneId zone) {
    return LocalDate.ofInstant(Instant.ofEpochMilli(Math.round(seconds * 1000)), zone);
  }

  /** What an {@code EKReminderPriority} means here; one that is not known is none. */
  static Priority priority(long number) {
    if (number < 1 || number > 9) {
      return Priority.NONE;
    }
    return number < 5 ? Priority.HIGH : number == 5 ? Priority.MEDIUM : Priority.LOW;
  }
}
