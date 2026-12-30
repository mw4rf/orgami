package orgami.engine.ical;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A time zone as a file defines it (RFC 5545 §3.6.5): its parts for standard and for daylight time,
 * each with the times from which it is in force. Outlook and other programs of Windows name their
 * zones in a way of their own, and only this says what they are.
 */
final class ZoneDefinition {
  /** Changes that are repeated without an end are followed in these years. */
  private static final LocalDate FIRST = LocalDate.of(1899, 1, 1);

  private static final LocalDate LAST = LocalDate.of(2200, 12, 31);

  /** Two changes that are closer make no sense. */
  private static final long CLOSEST_SECONDS = 86_400;

  private static final Pattern OFFSET = Pattern.compile("([+-])(\\d\\d)(\\d\\d)(\\d\\d)?");

  /** From when on, and what the clock changes from and to. */
  private record Onset(ZoneOffset from, ZoneOffset to) {}

  private final List<List<CalendarLine>> parts = new ArrayList<>();

  /** Starts another part, for standard or for daylight time, whose lines are to be added. */
  List<CalendarLine> part() {
    parts.add(new ArrayList<>());
    return parts.getLast();
  }

  /** Returns the zone; nothing if any part of the definition is not understood. */
  Optional<Zone> zone() {
    TreeMap<Instant, Onset> onsets = new TreeMap<>();
    for (List<CalendarLine> part : parts) {
      if (!add(part, onsets)) {
        return Optional.empty();
      }
    }
    if (onsets.isEmpty()) {
      return Optional.empty();
    }
    ZoneOffset first = onsets.firstEntry().getValue().from;
    ZoneOffset offset = first;
    List<ZoneOffsetTransition> changes = new ArrayList<>();
    for (var onset : onsets.entrySet()) {
      ZoneOffset next = onset.getValue().to;
      if (next.equals(offset)) {
        continue;
      }
      long time = onset.getKey().getEpochSecond();
      if (!changes.isEmpty() && time - changes.getLast().toEpochSecond() < CLOSEST_SECONDS) {
        return Optional.empty();
      }
      changes.add(
          ZoneOffsetTransition.of(LocalDateTime.ofEpochSecond(time, 0, offset), offset, next));
      offset = next;
    }
    return Optional.of(new Zone(ZoneRules.of(first, first, List.of(), changes, List.of())));
  }

  private static boolean add(List<CalendarLine> part, TreeMap<Instant, Onset> onsets) {
    Optional<ZoneOffset> from = Optional.empty();
    Optional<ZoneOffset> to = Optional.empty();
    Optional<String> start = Optional.empty();
    List<String> rules = new ArrayList<>();
    List<String> dates = new ArrayList<>();
    for (CalendarLine line : part) {
      switch (line.name()) {
        case "TZOFFSETFROM" -> from = offset(line.value());
        case "TZOFFSETTO" -> to = offset(line.value());
        case "DTSTART" -> start = Optional.of(line.value());
        case "RRULE" -> rules.add(line.value());
        case "RDATE" -> dates.addAll(List.of(line.value().split(",")));
        // They take changes away: rather no zone than a wrong one.
        case "EXRULE", "EXDATE" -> {
          return false;
        }
        default -> {}
      }
    }
    if (from.isEmpty() || to.isEmpty() || rules.size() > 1) {
      return false;
    }
    // The clock shows the time of before when it changes.
    Optional<Zone> before = from.map(Zone::of);
    Optional<Moment> first =
        start.flatMap(text -> Moment.of(text, before)).filter(time -> !time.wholeDay());
    if (first.isEmpty()) {
      return false;
    }
    List<Moment> times = new ArrayList<>();
    if (rules.isEmpty()) {
      times.add(first.get());
    } else if (!repeat(rules.getFirst(), first.get(), before.get(), times)) {
      return false;
    }
    for (String date : dates) {
      Optional<Moment> time = Moment.of(date, before).filter(moment -> !moment.wholeDay());
      if (time.isEmpty()) {
        return false;
      }
      times.add(time.get());
    }
    Onset onset = new Onset(from.get(), to.get());
    for (Moment time : times) {
      Onset other = onsets.put(time.clock().at(time.time()).toInstant(), onset);
      if (other != null && !other.to.equals(onset.to)) {
        return false;
      }
    }
    return true;
  }

  private static boolean repeat(String written, Moment first, Zone before, List<Moment> times) {
    Optional<RepeatRule> rule = RepeatRule.of(written);
    LocalDate start = first.time().toLocalDate();
    Optional<LocalDate> last = rule.flatMap(one -> one.last(start));
    if (last.isEmpty()) {
      return false;
    }
    RepeatRule repeats = rule.get();
    // Outlook starts both parts on the first day of 1601, which is no change of clock.
    if (repeats.has(start)) {
      times.add(first);
    }
    LocalDate from = repeats.isEndless() && start.isBefore(FIRST) ? FIRST : start;
    for (LocalDate day :
        repeats.between(start, from, last.get().isAfter(LAST) ? LAST : last.get())) {
      LocalDateTime time = day.atTime(first.time().toLocalTime());
      if (repeats.isInTime(time, first, before)) {
        times.add(new Moment(time, false, first.zone()));
      }
    }
    return true;
  }

  private static Optional<ZoneOffset> offset(String written) {
    Matcher matcher = OFFSET.matcher(written.strip());
    if (!matcher.matches()) {
      return Optional.empty();
    }
    int sign = matcher.group(1).equals("-") ? -1 : 1;
    try {
      return Optional.of(
          ZoneOffset.ofHoursMinutesSeconds(
              sign * Integer.parseInt(matcher.group(2)),
              sign * Integer.parseInt(matcher.group(3)),
              matcher.group(4) == null ? 0 : sign * Integer.parseInt(matcher.group(4))));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }
}
