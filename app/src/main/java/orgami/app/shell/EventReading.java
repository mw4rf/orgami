package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemEvent;
import orgami.app.work.Background;

/**
 * The events of one calendar for the days in sight, kept in memory and read in the background. Used
 * on the JavaFX Application Thread.
 */
final class EventReading {
  /** Days read on each side of those in sight, so that the next page is there at once. */
  private static final int MARGIN = 31;

  /** Some days, both included. */
  private record Days(LocalDate first, LocalDate last) {
    boolean contains(Days other) {
      return !other.first.isBefore(first) && !other.last.isAfter(last);
    }
  }

  private final Background.Slot slot;
  private final SystemCalendar calendar;
  private final Consumer<Boolean> onRead;
  private final Consumer<Throwable> onFailure;

  /** Null without any. */
  private Days known;

  /** What is on its way, or was read last; null if nothing was asked for. */
  private Days wanted;

  private List<SystemEvent> events = List.of();

  /**
   * @param onRead told whether anything is different
   */
  EventReading(
      Background background,
      SystemCalendar calendar,
      Consumer<Boolean> onRead,
      Consumer<Throwable> onFailure) {
    this.slot = background.slot();
    this.calendar = calendar;
    this.onRead = onRead;
    this.onFailure = onFailure;
  }

  /** Returns the events of some days that are known, and reads them if they are not. */
  List<SystemEvent> between(LocalDate first, LocalDate last) {
    if (wanted == null || !wanted.contains(new Days(first, last))) {
      read(new Days(first.minusDays(MARGIN), last.plusDays(MARGIN)));
    }
    return events.stream()
        .filter(event -> !event.lastDay().isBefore(first) && !event.firstDay().isAfter(last))
        .toList();
  }

  /** Returns all the events in memory. */
  List<SystemEvent> all() {
    return events;
  }

  /** Reads the same days again; returns whether any were wanted. */
  boolean again() {
    if (wanted == null) {
      return false;
    }
    read(wanted);
    return true;
  }

  void cancel() {
    slot.cancel();
  }

  void forget() {
    slot.cancel();
    known = null;
    wanted = null;
    events = List.of();
  }

  private void read(Days days) {
    wanted = days;
    slot.submit(
        () -> List.copyOf(calendar.events(days.first(), days.last())),
        found -> {
          boolean same = days.equals(known) && found.equals(events);
          known = days;
          events = found;
          onRead.accept(!same);
        },
        onFailure);
  }
}
