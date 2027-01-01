package orgami.engine.ical;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import orgami.engine.query.Days;

/**
 * The events and the tasks of an iCalendar file (RFC 5545) of another program. It is only read, and
 * only shown: nothing of its text goes into a log, a message or a file. What it says and is not
 * understood is counted and never guessed. Not changed after it is made.
 */
public final class ReadCalendar {
  private static final byte[] OWN = CalendarExport.MARKER.getBytes(StandardCharsets.UTF_8);
  private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?");

  private final Zone local;

  /** What the file defines, and what was made of it, by name. */
  private final Map<String, ZoneDefinition> definitions = new HashMap<>();

  private final Map<String, Optional<Zone>> zones = new HashMap<>();
  private Optional<String> name = Optional.empty();
  private Optional<String> color = Optional.empty();
  private List<ReadEvent> events = new ArrayList<>();
  private int unknownZones;
  private int unknownRules;
  private int undated;
  private List<ReadTask> tasks = List.of();
  private int undatedTasks;
  private int repeatedTasks;
  private int unknownTaskZones;

  private ReadCalendar(ZoneId local) {
    this.local = Zone.of(local);
  }

  /**
   * Reads a file.
   *
   * @param local the time zone of the user, which is also that of a time whose zone is not known
   * @return nothing if the bytes are no calendar, or not a whole one
   */
  public static Optional<ReadCalendar> of(byte[] bytes, ZoneId local) {
    ReadCalendar calendar = new ReadCalendar(local);
    return calendar.read(CalendarLine.of(bytes)) ? Optional.of(calendar) : Optional.empty();
  }

  /** Returns whether it is the export of orgami, whose events are those of the user's entries. */
  public static boolean isOwnExport(byte[] bytes) {
    return bytes.length >= OWN.length && Arrays.equals(bytes, 0, OWN.length, OWN, 0, OWN.length);
  }

  /** The name that the calendar gives itself. */
  public Optional<String> name() {
    return name;
  }

  /** Its colour: {@code #rrggbb}, or the name of one. */
  public Optional<String> color() {
    return color;
  }

  /** Returns the identity that all of its events have, if there is one event only. */
  public Optional<String> onlyIdentity() {
    Set<String> all = new HashSet<>();
    events.forEach(event -> all.add(event.uid));
    return all.size() == 1
        ? all.stream().filter(uid -> !uid.isEmpty()).findFirst()
        : Optional.empty();
  }

  /** Returns how many events there are, each counted once whatever its repeats. */
  public int events() {
    return events.size();
  }

  /**
   * How many events have a time zone that neither Java nor the file defines: they have that of the
   * user.
   */
  public int unknownZones() {
    return unknownZones;
  }

  /** How many events repeat in a way that is not understood: they are there the first time only. */
  public int unknownRules() {
    return unknownRules;
  }

  /** How many events are left out because their start cannot be read. */
  public int undated() {
    return undated;
  }

  /** Returns what takes place on some days, in no order. */
  public List<Occurrence> on(Days days) {
    List<Occurrence> found = new ArrayList<>();
    events.forEach(event -> event.addTo(found, days));
    return found;
  }

  /**
   * Returns the tasks (the {@code VTODO}s) in the order of the file, without those that are
   * cancelled. Of several with one identity there is one: that of the whole series before those
   * that stand for one of its times, then the latest revision.
   */
  public List<ReadTask> tasks() {
    return tasks;
  }

  /** How many of {@link #tasks} are without a day because the one they state cannot be read. */
  public int undatedTasks() {
    return undatedTasks;
  }

  /** How many of {@link #tasks} repeat: they are there once, at the date they state. */
  public int repeatedTasks() {
    return repeatedTasks;
  }

  /**
   * How many of {@link #tasks} have a time zone that neither Java nor the file defines: they have
   * that of the user. {@link #unknownZones} does not count them.
   */
  public int unknownTaskZones() {
    return unknownTaskZones;
  }

  // --- Reading -----------------------------------------------------------------

  private boolean read(List<CalendarLine> lines) {
    Deque<String> open = new ArrayDeque<>();
    // Those of components that are not read are dropped.
    List<List<CalendarLine>> found = new ArrayList<>();
    List<List<CalendarLine>> foundTasks = new ArrayList<>();
    List<CalendarLine> entry = new ArrayList<>();
    ZoneDefinition definition = new ZoneDefinition();
    List<CalendarLine> part = new ArrayList<>();
    boolean any = false;
    for (CalendarLine line : lines) {
      if (line.name().equals("BEGIN")) {
        String component = CalendarLine.upper(line.value());
        if (open.isEmpty() && !component.equals("VCALENDAR")) {
          return false;
        }
        any = true;
        open.push(component);
        if (isWithinCalendar(open, "VEVENT")) {
          entry = new ArrayList<>();
          found.add(entry);
        } else if (isWithinCalendar(open, "VTODO")) {
          entry = new ArrayList<>();
          foundTasks.add(entry);
        } else if (isWithinCalendar(open, "VTIMEZONE")) {
          definition = new ZoneDefinition();
        } else if (isPartOfZone(open)) {
          part = definition.part();
        }
      } else if (open.isEmpty()) {
        return false;
      } else if (line.name().equals("END")) {
        if (!open.peek().equals(CalendarLine.upper(line.value()))) {
          return false;
        }
        open.pop();
      } else if (isWithinCalendar(open, "VEVENT") || isWithinCalendar(open, "VTODO")) {
        entry.add(line);
      } else if (isPartOfZone(open)) {
        part.add(line);
      } else if (isWithinCalendar(open, "VTIMEZONE")) {
        if (line.name().equals("TZID")) {
          definitions.putIfAbsent(line.text(), definition);
        }
      } else if (open.size() == 1) {
        describe(line);
      }
    }
    if (!any || !open.isEmpty()) {
      return false;
    }
    // A zone may be defined after what has it.
    found.forEach(this::add);
    replace();
    addTasks(foundTasks);
    return true;
  }

  private static boolean isWithinCalendar(Deque<String> open, String component) {
    return open.size() == 2 && open.peek().equals(component);
  }

  private static boolean isPartOfZone(Deque<String> open) {
    if (open.size() != 3) {
      return false;
    }
    Iterator<String> names = open.iterator();
    String part = names.next();
    return names.next().equals("VTIMEZONE") && (part.equals("STANDARD") || part.equals("DAYLIGHT"));
  }

  /** Returns the zone of a name: that of Java if there is one, else what the file says of it. */
  private Optional<Zone> zone(String id) {
    // Some write the escapes of a text there too, where none belong.
    String name = id.replace("\\", "").strip();
    return zones.computeIfAbsent(
        name,
        _ ->
            TimeZones.of(name)
                .or(() ->
                    Optional.ofNullable(definitions.get(name)).flatMap(ZoneDefinition::zone)));
  }

  private void describe(CalendarLine line) {
    switch (line.name()) {
      case "X-WR-CALNAME" -> name = Optional.of(line.text()).filter(text -> !text.isEmpty());
      // The last two digits, if there are eight, say how opaque it is.
      case "X-APPLE-CALENDAR-COLOR" ->
          color =
              Optional.of(line.value().strip())
                  .filter(text -> COLOR.matcher(text).matches())
                  .map(text -> text.substring(0, 7))
                  .or(() -> color);
      case "COLOR" -> color = color.or(() -> Optional.of(line.text()));
      default -> {}
    }
  }

  /** What one event or task says, while its lines are read. */
  private final class Draft {
    final Map<String, CalendarLine> once = new HashMap<>();
    boolean zoneUnknown;
    boolean ruleUnknown;

    Optional<Moment> moment(CalendarLine line, String value) {
      return Moment.of(value, line.parameter("TZID").map(this::known));
    }

    Optional<Moment> moment(String property) {
      return Optional.ofNullable(once.get(property)).flatMap(line -> moment(line, line.value()));
    }

    private Zone known(String id) {
      Optional<Zone> known = zone(id);
      zoneUnknown |= known.isEmpty();
      return known.orElse(local);
    }
  }

  private void add(List<CalendarLine> lines) {
    Draft draft = new Draft();
    List<CalendarLine> rules = new ArrayList<>();
    List<CalendarLine> more = new ArrayList<>();
    List<Moment> leftOut = new ArrayList<>();
    for (CalendarLine line : lines) {
      switch (line.name()) {
        case "RRULE", "EXRULE" -> rules.add(line);
        case "RDATE" -> more.add(line);
        case "EXDATE" -> {
          for (String value : line.value().split(",")) {
            draft.moment(line, value).ifPresent(leftOut::add);
          }
        }
        default -> draft.once.putIfAbsent(line.name(), line);
      }
    }
    Optional<Moment> start = draft.moment("DTSTART");
    if (start.isEmpty()) {
      undated++;
      return;
    }
    Moment first = start.get();
    Length length = length(draft, first);
    Map<LocalDateTime, Length> times = new HashMap<>();
    for (CalendarLine line : more) {
      for (String value : line.value().split(",")) {
        draft.ruleUnknown |= !addTime(times, value, line, first, length, draft);
      }
    }
    Optional<RepeatRule> rule = Optional.empty();
    Optional<LocalDate> last = Optional.of(LocalDate.MAX);
    if (!rules.isEmpty()) {
      if (rules.size() == 1 && rules.getFirst().name().equals("RRULE")) {
        rule = RepeatRule.of(rules.getFirst().value());
      }
      last = rule.flatMap(one -> one.last(first.time().toLocalDate()));
      draft.ruleUnknown |= last.isEmpty();
    }
    if (draft.ruleUnknown) {
      rule = Optional.empty();
      times.clear();
    }
    // It changes all the times from there on, of which only the first is changed here.
    CalendarLine replaced = draft.once.get("RECURRENCE-ID");
    draft.ruleUnknown |= replaced != null && replaced.parameter("RANGE").isPresent();
    ReadEvent event =
        new ReadEvent(
            text(draft, "UID"),
            text(draft, "SUMMARY"),
            optional(draft, "LOCATION", CalendarLine::text),
            optional(draft, "DESCRIPTION", CalendarLine::notes),
            optional(draft, "URL", CalendarLine::address),
            first,
            length,
            draft.moment("RECURRENCE-ID"),
            revision(text(draft, "SEQUENCE")),
            isCancelled(draft),
            rule,
            last.orElse(LocalDate.MAX),
            times,
            local);
    event.leaveOut(leftOut);
    events.add(event);
    unknownZones += draft.zoneUnknown ? 1 : 0;
    unknownRules += draft.ruleUnknown ? 1 : 0;
  }

  private static String text(Draft draft, String property) {
    CalendarLine line = draft.once.get(property);
    return line == null ? "" : line.text();
  }

  /** Returns what a property says, if it is there and not empty. */
  private static Optional<String> optional(
      Draft draft, String property, Function<CalendarLine, String> value) {
    return Optional.ofNullable(draft.once.get(property)).map(value).filter(text -> !text.isEmpty());
  }

  private static boolean isCancelled(Draft draft) {
    return text(draft, "STATUS").equalsIgnoreCase("CANCELLED");
  }

  private static int revision(String written) {
    return written.matches("\\d{1,9}") ? Integer.parseInt(written) : 0;
  }

  /** Without an end, a day has its length, and a time has none (RFC 5545 §3.6.1). */
  private static Length length(Draft draft, Moment start) {
    Length usual = start.wholeDay() ? Length.DAY : Length.NONE;
    Length written =
        draft
            .moment("DTEND")
            .map(end -> Length.between(start, end))
            .or(() ->
                Optional.ofNullable(draft.once.get("DURATION"))
                    .flatMap(line -> Length.of(line.value())))
            .orElse(usual);
    return start.wholeDay() ? new Length(Math.max(1, written.days()), 0) : written;
  }

  /** Adds a time of its own; returns whether it was understood. */
  private boolean addTime(
      Map<LocalDateTime, Length> times,
      String value,
      CalendarLine line,
      Moment start,
      Length usual,
      Draft draft) {
    String[] period = value.split("/", 2);
    Optional<Moment> time = draft.moment(line, period[0]);
    if (time.filter(moment -> moment.wholeDay() == start.wholeDay()).isEmpty()) {
      return false;
    }
    Optional<Length> length =
        period.length == 1
            ? Optional.of(usual)
            : Length.of(period[1])
                .or(() ->
                    draft.moment(line, period[1]).map(end -> Length.between(time.get(), end)));
    length.ifPresent(lasting -> times.put(time.get().on(start, local), lasting));
    return length.isPresent();
  }

  private record Replaced(String uid, Moment time) {}

  /** An event that stands for one time of another takes its place, the latest one if need be. */
  private void replace() {
    Map<String, List<ReadEvent>> repeated = new HashMap<>();
    Map<Replaced, ReadEvent> latest = new HashMap<>();
    List<ReadEvent> kept = new ArrayList<>();
    for (ReadEvent event : events) {
      if (event.replaced.isEmpty() || event.uid.isEmpty()) {
        kept.add(event);
        repeated.computeIfAbsent(event.uid, _ -> new ArrayList<>()).add(event);
      } else {
        latest.merge(
            new Replaced(event.uid, event.replaced.get()),
            event,
            (one, other) -> other.revision >= one.revision ? other : one);
      }
    }
    for (ReadEvent event : latest.values()) {
      for (ReadEvent whole : repeated.getOrDefault(event.uid, List.of())) {
        whole.leaveOut(List.of(event.replaced.get()));
      }
      kept.add(event);
    }
    kept.removeIf(event -> event.cancelled);
    events = List.copyOf(kept);
  }

  // --- Tasks -------------------------------------------------------------------

  /**
   * A task before it is known whether another takes its place.
   *
   * @param ofOneTime whether it stands for one time of a task that repeats
   * @param undated whether its date is there and cannot be read
   */
  private record Candidate(
      ReadTask task,
      int revision,
      boolean ofOneTime,
      boolean cancelled,
      boolean undated,
      boolean repeated,
      boolean zoneUnknown) {
    /** The whole series says when it is due next; of two alike, the last one written is newer. */
    static Candidate better(Candidate one, Candidate other) {
      if (one.ofOneTime != other.ofOneTime) {
        return one.ofOneTime ? other : one;
      }
      return other.revision >= one.revision ? other : one;
    }

    @Override
    public String toString() {
      return "Candidate";
    }
  }

  private void addTasks(List<List<CalendarLine>> found) {
    // One without an identity is like no other.
    Map<Object, Candidate> best = new LinkedHashMap<>();
    for (List<CalendarLine> lines : found) {
      Candidate task = task(lines);
      String uid = task.task.uid();
      best.merge(uid.isEmpty() ? new Object() : uid, task, Candidate::better);
    }
    List<Candidate> kept = best.values().stream().filter(one -> !one.cancelled).toList();
    tasks = kept.stream().map(Candidate::task).toList();
    undatedTasks = (int) kept.stream().filter(Candidate::undated).count();
    repeatedTasks = (int) kept.stream().filter(Candidate::repeated).count();
    unknownTaskZones = (int) kept.stream().filter(Candidate::zoneUnknown).count();
  }

  private Candidate task(List<CalendarLine> lines) {
    Draft draft = new Draft();
    lines.forEach(line -> draft.once.putIfAbsent(line.name(), line));
    // A day that it is due and that cannot be read is not guessed from the one it starts.
    String dated = draft.once.containsKey("DUE") ? "DUE" : "DTSTART";
    Optional<Moment> due = draft.moment(dated);
    Optional<LocalDateTime> shown = due.map(moment -> moment.shown(local));
    boolean done =
        text(draft, "STATUS").equalsIgnoreCase("COMPLETED") || draft.once.containsKey("COMPLETED");
    ReadTask task =
        new ReadTask(
            text(draft, "UID"),
            text(draft, "SUMMARY"),
            shown.map(LocalDateTime::toLocalDate),
            due.filter(moment -> !moment.wholeDay())
                .flatMap(_ -> shown)
                .map(LocalDateTime::toLocalTime),
            done,
            draft.moment("COMPLETED").map(moment -> moment.shown(local).toLocalDate()),
            ReadTask.Priority.of(text(draft, "PRIORITY")),
            optional(draft, "DESCRIPTION", CalendarLine::notes),
            optional(draft, "URL", CalendarLine::address));
    return new Candidate(
        task,
        revision(text(draft, "SEQUENCE")),
        draft.once.containsKey("RECURRENCE-ID"),
        isCancelled(draft),
        draft.once.containsKey(dated) && due.isEmpty(),
        draft.once.containsKey("RRULE") || draft.once.containsKey("RDATE"),
        draft.zoneUnknown);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ReadCalendar[events=" + events.size() + "]";
  }
}
