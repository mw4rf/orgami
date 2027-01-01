package orgami.engine.ical;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import orgami.engine.query.Days;

/** An event of a calendar that is read, with its repeats. */
final class ReadEvent {
  /** What there is of an event at most, however many days are asked for. */
  static final int MOST = 10_000;

  /** Two clocks are never as far from each other. */
  private static final int ZONES_APART = 2;

  final String uid;
  final String title;
  final Optional<String> place;
  final Optional<String> notes;
  final Optional<String> address;
  final Moment start;
  final Length length;

  /** What it takes the place of, among the times of the event that has the same identity. */
  final Optional<Moment> replaced;

  final int revision;
  final boolean cancelled;
  private final Zone local;
  private final Optional<RepeatRule> rule;
  private final LocalDate last;

  /** More times, on the clock of the event, each with its own length if it has one. */
  private final Map<LocalDateTime, Length> more;

  private final Set<LocalDateTime> leftOut = new HashSet<>();
  private final Set<LocalDate> daysLeftOut = new HashSet<>();

  /**
   * @param last the last day of the rule
   * @param local the zone of the user
   */
  ReadEvent(
      String uid,
      String title,
      Optional<String> place,
      Optional<String> notes,
      Optional<String> address,
      Moment start,
      Length length,
      Optional<Moment> replaced,
      int revision,
      boolean cancelled,
      Optional<RepeatRule> rule,
      LocalDate last,
      Map<LocalDateTime, Length> more,
      Zone local) {
    this.uid = uid;
    this.title = title;
    this.place = place;
    this.notes = notes;
    this.address = address;
    this.start = start;
    this.length = length;
    this.replaced = replaced;
    this.revision = revision;
    this.cancelled = cancelled;
    this.rule = rule;
    this.last = last;
    this.more = Map.copyOf(more);
    this.local = local;
  }

  /** Leaves out the times that are written as exceptions, or that another event replaces. */
  void leaveOut(Collection<Moment> times) {
    for (Moment time : times) {
      if (time.wholeDay() || start.wholeDay()) {
        daysLeftOut.add(time.time().toLocalDate());
      } else {
        leftOut.add(time.on(start, local));
      }
    }
  }

  /** Adds the times that touch some days, each once. */
  void addTo(Collection<Occurrence> found, Days days) {
    Map<LocalDateTime, Occurrence> own = new TreeMap<>();
    add(own, start.on(start, local), length, days);
    more.forEach((time, lasting) -> add(own, time, lasting, days));
    rule.ifPresent(repeats -> {
      LocalDate first = start.time().toLocalDate();
      LocalDate from = days.first().minusDays(length.inDays() + ZONES_APART);
      LocalDate to = days.last().plusDays(ZONES_APART);
      if (to.isAfter(last)) {
        to = last;
      }
      for (LocalDate day : repeats.between(first, from.isBefore(first) ? first : from, to)) {
        LocalDateTime time = day.atTime(start.time().toLocalTime());
        if (own.size() == MOST || !repeats.isInTime(time, start, local)) {
          break;
        }
        add(own, time, length, days);
      }
    });
    found.addAll(own.values());
  }

  private void add(
      Map<LocalDateTime, Occurrence> own, LocalDateTime time, Length lasting, Days days) {
    OffsetDateTime begins = start.clock().at(time);
    if (leftOut.contains(begins.toLocalDateTime()) || daysLeftOut.contains(time.toLocalDate())) {
      return;
    }
    LocalDateTime from = shown(begins.toInstant());
    LocalDateTime to = shown(lasting.after(begins, start.clock()));
    // By the clock on the wall, the hour that comes twice may end before it starts.
    Occurrence occurrence =
        new Occurrence(
            title, place, from, to.isBefore(from) ? from : to, start.wholeDay(), notes, address);
    if (days.overlaps(occurrence.days())) {
      own.putIfAbsent(occurrence.start(), occurrence);
    }
  }

  private LocalDateTime shown(Instant time) {
    return (start.zone().isEmpty() ? start.clock() : local).at(time).toLocalDateTime();
  }
}
