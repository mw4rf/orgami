package orgami.app.platform;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.DoubleStream;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.EventKit.Entity;
import orgami.app.platform.EventKit.Found;
import orgami.app.platform.EventKit.Rgb;

/** The calendar of macOS (DEC-040): what is asked of {@link EventKit}, and when. */
final class MacCalendar implements SystemCalendar {
  /** Why the application reads calendars, on macOS 14 or later. */
  static final String FULL_ACCESS_USAGE = "NSCalendarsFullAccessUsageDescription";

  /** The same, before macOS 14. */
  static final String USAGE = "NSCalendarsUsageDescription";

  /** How long the user may think before the thread is free again. A later answer is a change. */
  private static final Duration LONGEST_QUESTION = Duration.ofMinutes(2);

  /**
   * EventKit cuts what is longer than four years, without a word. Four years of 365 days are not
   * longer, whatever it takes for a year.
   */
  private static final int LONGEST_READING = 4 * 365;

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

  MacCalendar(EventKit kit, Supplier<ZoneId> zone) {
    this.kit = kit;
    this.zone = zone;
  }

  @Override
  public State open(boolean mayAsk) {
    if (!mayAskTheSystem(kit.info(FULL_ACCESS_USAGE), kit.info(USAGE))) {
      return State.NOT_AVAILABLE;
    }
    if (missing == null) {
      missing = EventKitNames.code(kit.missing());
    }
    if (missing.isPresent()) {
      return State.NOT_AVAILABLE;
    }
    State state = state(kit.status(Entity.EVENTS));
    if (state == State.NOT_ASKED && !mayAsk) {
      return state;
    }
    boolean known = isOpen();
    watch();
    if (state == State.NOT_ASKED) {
      known = true;
      kit.ask(Entity.EVENTS, LONGEST_QUESTION);
      state = state(kit.status(Entity.EVENTS));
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
  public List<SystemEvent> events(LocalDate first, LocalDate last) throws IOException {
    ZoneId here = zone.get();
    List<SystemEvent> events = new ArrayList<>();
    try {
      for (Days days : pieces(first, last)) {
        kit.read(
            days.first.atStartOfDay(here).toInstant(),
            days.last.plusDays(1).atStartOfDay(here).toInstant(),
            found -> {
              SystemEvent event = event(found, here);
              if (days.has(event)) {
                events.add(event);
              }
            });
      }
    } catch (RuntimeException | Error e) {
      throw new IOException("the calendar of the system was not read", e);
    }
    return events;
  }

  @Override
  public List<CalendarInfo> calendars() {
    if (!allowed) {
      return List.of();
    }
    try {
      return kit.calendars(Entity.EVENTS).stream()
          .map(calendar ->
              new CalendarInfo(
                  calendar.name(),
                  calendar.account(),
                  calendar.color().flatMap(MacCalendar::color),
                  Kind.EVENTS,
                  Origin.SYSTEM))
          .toList();
    } catch (RuntimeException | Error e) {
      // The events are there without them.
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

  /**
   * Whether EventKit may be called at all: macOS ends a process that asks for the calendars and
   * does not say why. The application says it if it is packaged, for the old systems and the new.
   */
  static boolean mayAskTheSystem(Optional<String> fullAccessUsage, Optional<String> usage) {
    return fullAccessUsage.filter(text -> !text.isBlank()).isPresent()
        && usage.filter(text -> !text.isBlank()).isPresent();
  }

  /** What an {@code EKAuthorizationStatus} means here; one that is not known allows nothing. */
  static State state(long status) {
    return switch (Math.clamp(status, -1, 5)) {
      case 0 -> State.NOT_ASKED;
      // Full access; before macOS 14, access.
      case 3 -> State.ALLOWED;
      // Restricted, denied, for writing only.
      default -> State.REFUSED;
    };
  }

  /**
   * Some days that are read at once, both included.
   *
   * @param isFirst whether nothing was read before them
   */
  record Days(LocalDate first, LocalDate last, boolean isFirst) {
    /**
     * Whether an event is one of them. One that began before was read with the days before; and the
     * system may add those that only touch the ends.
     */
    boolean has(SystemEvent event) {
      return !event.firstDay().isAfter(last)
          && !(isFirst ? event.lastDay() : event.firstDay()).isBefore(first);
    }
  }

  static List<Days> pieces(LocalDate first, LocalDate last) {
    List<Days> pieces = new ArrayList<>();
    for (LocalDate next = first; !next.isAfter(last); next = next.plusDays(LONGEST_READING)) {
      LocalDate end = next.plusDays(LONGEST_READING - 1);
      pieces.add(new Days(next, end.isAfter(last) ? last : end, next.equals(first)));
    }
    return pieces;
  }

  static SystemEvent event(Found found, ZoneId zone) {
    return withoutTheRest(found, zone)
        .withAccount(found.account())
        .withNotes(found.notes())
        .withAddress(found.address());
  }

  private static SystemEvent withoutTheRest(Found found, ZoneId zone) {
    LocalDateTime start = time(found.start(), zone);
    LocalDateTime end = time(Math.max(found.start(), found.end()), zone);
    Optional<String> color = found.color().flatMap(MacCalendar::color);
    if (!found.allDay()) {
      return SystemEvent.timed(found.title(), start, end, found.calendar(), color, found.place());
    }
    // It ends in the last second of its last day; one that ends at midnight does not touch the day.
    LocalDate first = start.toLocalDate();
    LocalDate last = end.minusNanos(1).toLocalDate();
    return SystemEvent.allDay(
        found.title(),
        first,
        last.isBefore(first) ? first : last,
        found.calendar(),
        color,
        found.place());
  }

  private static LocalDateTime time(double seconds, ZoneId zone) {
    return LocalDateTime.ofInstant(Instant.ofEpochMilli(Math.round(seconds * 1000)), zone);
  }

  /** Returns {@code #rrggbb}, or nothing for what is no colour. */
  static Optional<String> color(Rgb color) {
    if (!DoubleStream.of(color.red(), color.green(), color.blue()).allMatch(Double::isFinite)) {
      return Optional.empty();
    }
    return Optional.of(
        String.format("#%02x%02x%02x", part(color.red()), part(color.green()), part(color.blue())));
  }

  private static int part(double value) {
    return (int) Math.round(Math.clamp(value, 0.0, 1.0) * 255);
  }
}
