package orgami.engine.journal;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.clock.ClockedTime;
import orgami.engine.clock.RunningClock;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.DayJournal.DayName;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.DayJournal.Request;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.Holiday;
import orgami.engine.preferences.JournalPreferences;
import orgami.engine.preferences.JournalPreferences.Done;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.On;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.preferences.JournalPreferences.ScheduledBeforeDeadline;
import orgami.engine.preferences.JournalPreferences.Section;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryParser;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.BlockedTasks;
import orgami.engine.view.BlockedTasks.Look;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewProblem;
import orgami.engine.view.ViewResult;
import orgami.orgcore.logbook.LogNote;
import orgami.orgcore.logbook.LogRecord;
import orgami.orgcore.logbook.Logbook;
import orgami.orgcore.logbook.StateChange;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PlanningKeyword;

/** Makes one {@link DayJournal}, whose documentation has the rules. For one use. */
final class DayJournalBuilder {
  private static final int DAY = 24 * 60;

  private static final ClockedTime.Period ALWAYS =
      ClockedTime.Period.ofDays(LocalDate.MIN, LocalDate.MAX);

  /** The record of a refile, which is a note for {@link LogRecord} and none for the user. */
  private static final String REFILED = "Refiled on";

  /** What Org writes before the date of a note, which tells it from an item of the user. */
  private static final Set<String> NOTES = Set.of("Note taken on", "CLOSING NOTE");

  private final Request request;
  private final JournalPreferences journal;
  private final LocalDate day;
  private final boolean isToday;

  /** What the agenda lists, with the records of the log that may be asked for. */
  private final List<AgendaItem> items;

  private final Map<Part, List<DayLine>> ofAgenda = new HashMap<>();
  private final Map<Part, List<ViewResult.Row>> found = new HashMap<>();
  private final List<DayName> names = new ArrayList<>();
  private final List<DayProblem> problems = new ArrayList<>();

  /** What the request gives, once it was asked. */
  private Optional<List<EarlierTask>> earlier = Optional.empty();

  /** The notes taken on the day, once they were read. */
  private Optional<List<DayLine>> notes = Optional.empty();

  /** The entries whose clock runs now, in the order of the files. */
  private final Map<EntryInfo, DaySign.Running> running = new LinkedHashMap<>();

  DayJournalBuilder(Request request) {
    this(request, items(request, request.day(), request.day()));
  }

  /**
   * @param items those that {@link #items} gives for the day, also as a part of what it gives for
   *     more days
   */
  DayJournalBuilder(Request request, List<AgendaItem> items) {
    this.request = request;
    this.journal = request.preferences().ui().journal();
    this.day = request.day();
    this.isToday = day.equals(request.today());
    this.items = items;
  }

  /** Returns what the agenda lists on some days, with the records that a day may need. */
  static List<AgendaItem> items(Request request, LocalDate first, LocalDate last) {
    JournalPreferences journal = request.preferences().ui().journal();
    Set<LogRecordKind> log = EnumSet.of(LogRecordKind.CLOSED);
    if (!journal.parts().contains(NamedPart.DONE)) {
      log.addAll(request.preferences().agenda().logMode());
    } else if (journal.done().contains(Done.STATE)) {
      log.add(LogRecordKind.STATE);
    }
    return request
        .agenda()
        .withLog(log)
        .items(request.files(), first, last, request.today())
        .stream()
        .filter(item -> request.filter().test(item.entry()))
        .toList();
  }

  DayJournal build() {
    Answer answer = ask();
    findRunning();
    List<ClockLine> clocked = clocked();
    long minutes = clocked.stream().mapToLong(line -> line.stretch().minutes()).sum();
    List<DayPart> parts;
    Summary summary;
    if (request.preferences().agenda().inactiveTimestamps()) {
      DayJournalBuilder plans = new DayJournalBuilder(withoutInactive(request, this::earlierTasks));
      List<ViewResult.Row> planned = plans.agenda();
      plans.take(answer, planned);
      plans.running.putAll(running);
      summary = plans.summary(plans.parts(counted(), List.of()), minutes);
      take(answer, withoutRepeats(answer.agenda(), planned));
      leaveOutMentions();
      parts = parts(journal.parts(), clocked);
    } else {
      take(answer, answer.agenda());
      parts = parts(journal.parts(), clocked);
      summary = summary(parts, minutes);
    }
    return new DayJournal(day, parts, names(), summary, journal.parts(), problems);
  }

  /** Returns the same request for the agenda without the inactive timestamps. */
  static Request withoutInactive(Request request, Supplier<List<EarlierTask>> earlier) {
    return new Request(
        request.files(),
        request.agenda().withoutInactive(),
        request.preferences(),
        request.day(),
        request.today(),
        request.now(),
        request.filter(),
        earlier);
  }

  /** Returns the parts that decide the count: what is done takes nothing from them. */
  private List<Part> counted() {
    return journal.parts().stream().filter(part -> part != NamedPart.DONE).toList();
  }

  /** The head of a day: what {@link #build} gives as its names and its summary. */
  record Head(List<DayName> names, Summary summary) {}

  /**
   * Makes the head of a day that is not today, without the lines of Done, which count for nothing
   * in it.
   *
   * @param answer that of a builder for a day that is not today either: the queries of such days
   *     are the same, and none of them depends on the day. Both are for {@link #withoutInactive}
   * @param agenda the rows of the answer that are of this day or of no day
   * @param minutes those clocked on the day
   */
  Head head(Answer answer, List<ViewResult.Row> agenda, long minutes) {
    if (isToday) {
      throw new IllegalStateException("today has clocks that run and queries of its own");
    }
    take(answer, agenda);
    return new Head(names(), summary(parts(counted(), List.of()), minutes));
  }

  private List<DayName> names() {
    return Stream.concat(holidays(), names.stream()).toList();
  }

  private List<DayPart> parts(List<Part> wanted, List<ClockLine> clocked) {
    Set<EntryInfo> taken = entries(ofAgenda.getOrDefault(NamedPart.HABITS, List.of()));
    List<DayPart> parts = new ArrayList<>();
    for (Part part : wanted) {
      List<DayLine> lines = lines(part, clocked);
      if (part != NamedPart.DONE) {
        if (part != NamedPart.HABITS) {
          lines =
              lines.stream()
                  .filter(line -> isRecord(line) || !taken.contains(line.entry()))
                  .toList();
        }
        lines.stream().filter(line -> !isRecord(line)).map(DayLine::entry).forEach(taken::add);
      }
      if (!lines.isEmpty()) {
        parts.add(
            new DayPart(
                part,
                lines.stream()
                    .map(line -> line.withRunning(Optional.ofNullable(running.get(line.entry()))))
                    .toList()));
      }
    }
    return parts;
  }

  private boolean isListed(Part part) {
    return journal.parts().contains(part);
  }

  private List<DayLine> lines(Part part, List<ClockLine> clocked) {
    return switch (part) {
      case Section _ ->
          found.getOrDefault(part, List.of()).stream().map(DayJournalBuilder::ofQuery).toList();
      case NamedPart.DONE -> done(clocked);
      case NamedPart.UNDER_WAY -> underWay();
      case NamedPart.EARLIER_NOTES -> isToday ? earlier() : List.of();
      case NamedPart.SCHEDULE ->
          ofAgenda.getOrDefault(part, List.of()).stream()
              .sorted(Comparator.comparingInt(line -> line.start().orElseThrow()))
              .toList();
      default -> ofAgenda.getOrDefault(part, List.of());
    };
  }

  // --- What the views find ----------------------------------------------------

  /**
   * What the views find.
   *
   * @param agenda the rows of the items of this builder
   * @param found the rows of the queries that are asked on the day
   */
  record Answer(
      List<ViewResult.Row> agenda,
      Map<Part, List<ViewResult.Row>> found,
      List<DayProblem> problems) {}

  /** Asks for the agenda and the queries in one view, which goes through the tags once. */
  Answer ask() {
    Map<Part, List<ViewResult.Row>> found = new HashMap<>();
    List<DayProblem> problems = new ArrayList<>();
    List<Part> asked = new ArrayList<>();
    List<ViewPreferences.Block> blocks = new ArrayList<>();
    blocks.add(block("", Optional.of(NamedSpan.DAY)));
    Optional<Query> underWay = Optional.empty();
    for (Part part : journal.parts()) {
      if (part instanceof Section section && (isToday || section.on() == On.EVERY_DAY)) {
        asked.add(part);
        blocks.add(block(section.query(), Optional.empty()));
      } else if (part == NamedPart.UNDER_WAY && isToday && journal.underWay().isPresent()) {
        asked.add(part);
        blocks.add(block(journal.underWay().get(), Optional.empty()));
        if (QueryParser.parse(journal.underWay().get(), request.preferences().properties())
            instanceof ParsedQuery.Valid(Query query)) {
          underWay = Optional.of(query);
        }
      }
    }
    ViewResult result = evaluate(blocks);
    for (int i = 0; i < asked.size(); i++) {
      Part part = asked.get(i);
      result.blocks().get(i + 1).problems().stream()
          // The order of the lists is told in the lists.
          .filter(problem -> !(problem instanceof ViewProblem.UnknownSort))
          .map(problem -> new DayProblem(part, problem))
          .forEach(problems::add);
      found.put(
          part,
          rows(result.blocks().get(i + 1))
              .filter(row -> request.filter().test(row.entry()))
              .toList());
    }
    // What is done is not under way, unless the query speaks of states.
    if (underWay.filter(DayJournalBuilder::speaksOfStates).isEmpty()) {
      found.computeIfPresent(
          NamedPart.UNDER_WAY,
          (_, rows) -> rows.stream().filter(row -> !isDone(row.entry())).toList());
    }
    return new Answer(rows(result.blocks().getFirst()).toList(), found, problems);
  }

  /** Returns the rows of the agenda alone, as {@link #ask} has them. */
  private List<ViewResult.Row> agenda() {
    ViewResult result = evaluate(List.of(block("", Optional.of(NamedSpan.DAY))));
    return rows(result.blocks().getFirst()).toList();
  }

  private ViewResult evaluate(List<ViewPreferences.Block> blocks) {
    List<AgendaItem> listed =
        items.stream().filter(item -> !isRecord(item) || isRecordListed(item)).toList();
    AgendaSource source = (_, _, _, _) -> listed;
    return new ViewEvaluator(request.preferences(), source)
        .evaluate(
            new ViewPreferences("", Optional.empty(), blocks), request.files(), request.today());
  }

  private void take(Answer answer, List<ViewResult.Row> agenda) {
    agenda.forEach(this::add);
    found.putAll(answer.found());
    problems.addAll(answer.problems());
  }

  private static ViewPreferences.Block block(String query, Optional<NamedSpan> span) {
    return new ViewPreferences.Block(
        "", query, span.map(days -> days), NamedGroup.NONE, List.of(), List.of(), Optional.empty());
  }

  private static Stream<ViewResult.Row> rows(ViewResult.Block block) {
    return block.groups().stream().flatMap(group -> group.rows().stream());
  }

  private static boolean speaksOfStates(Query query) {
    return switch (query) {
      case Query.And(List<Query> parts) ->
          parts.stream().anyMatch(DayJournalBuilder::speaksOfStates);
      case Query.Or(List<Query> parts) ->
          parts.stream().anyMatch(DayJournalBuilder::speaksOfStates);
      case Query.Not(Query part) -> speaksOfStates(part);
      case Query.State _, Query.Keyword _ -> true;
      default -> false;
    };
  }

  private static DayLine ofQuery(ViewResult.Row row) {
    return untimed(row.entry(), Optional.empty(), new DaySign.None(), row.blocked());
  }

  private static DayLine untimed(
      EntryInfo entry, Optional<AgendaItem> item, DaySign sign, boolean blocked) {
    return new DayLine(entry, item, sign, OptionalInt.empty(), OptionalInt.empty(), blocked);
  }

  // --- The agenda -------------------------------------------------------------

  private void add(ViewResult.Row row) {
    AgendaItem item = row.item().orElseThrow();
    if (item.kind() == AgendaItem.Kind.SEXP && item.time().isEmpty()) {
      names.add(
          new DayName(
              item.text().filter(text -> !text.isBlank()).orElseGet(item.entry()::title),
              Optional.of(item)));
      return;
    }
    Optional<Integer> deadline = daysToDeadline(item);
    place(item, deadline.isPresent())
        .ifPresent(part ->
            ofAgenda
                .computeIfAbsent(part, _ -> new ArrayList<>())
                .add(
                    line(
                        item,
                        part == NamedPart.UNDER_WAY && deadline.isPresent()
                            ? new DaySign.DaysLeft(deadline.get())
                            : sign(item),
                        row.blocked())));
  }

  /**
   * Returns the first part of the list that takes an item, else the one that has it in the list of
   * the day.
   *
   * @param goesOn whether the entry is between its scheduled date and its deadline
   */
  private Optional<Part> place(AgendaItem item, boolean goesOn) {
    Part usual = item.time().isPresent() ? NamedPart.SCHEDULE : NamedPart.TO_DO;
    Set<Part> own =
        item.habit().isPresent()
            ? Set.of(NamedPart.HABITS)
            // Another kind has the place that the list of the day gives it.
            : switch (item.kind()) {
              case SCHEDULED_REMINDER -> Set.of(goesOn ? NamedPart.UNDER_WAY : NamedPart.LATE);
              case DEADLINE_WARNING -> Set.of(goesOn ? NamedPart.UNDER_WAY : NamedPart.DEADLINES);
              case DEADLINE_OVERDUE -> Set.of(NamedPart.LATE);
              case RANGE, INACTIVE ->
                  item.part().isEmpty()
                      ? Set.of(usual)
                      : item.time().isPresent()
                          ? Set.of(NamedPart.SCHEDULE, NamedPart.UNDER_WAY)
                          : Set.of(NamedPart.UNDER_WAY);
              default -> Set.of(usual);
            };
    return journal.parts().stream()
        .filter(own::contains)
        .findFirst()
        .or(() -> Optional.of(usual).filter(this::isListed));
  }

  /**
   * Returns the days until the deadline of an entry that was scheduled before today and is due
   * after today, for its reminder or its warning; nothing for any other item, and if the
   * preferences want such an entry in the parts of its dates.
   */
  private Optional<Integer> daysToDeadline(AgendaItem item) {
    boolean may =
        isToday
            && item.habit().isEmpty()
            && (item.kind() == AgendaItem.Kind.SCHEDULED_REMINDER
                || item.kind() == AgendaItem.Kind.DEADLINE_WARNING)
            && journal.scheduledBeforeDeadline() == ScheduledBeforeDeadline.UNDER_WAY
            && isListed(NamedPart.UNDER_WAY);
    if (!may || planned(item.entry(), PlanningKeyword.SCHEDULED).filter(day::isAfter).isEmpty()) {
      return Optional.empty();
    }
    return planned(item.entry(), PlanningKeyword.DEADLINE)
        .filter(day::isBefore)
        .map(date -> (int) (date.toEpochDay() - day.toEpochDay()));
  }

  /** Returns a date of the planning line as the agenda reads it. */
  private static Optional<LocalDate> planned(EntryInfo entry, PlanningKeyword keyword) {
    return entry
        .entry()
        .planning()
        .flatMap(line -> line.agendaPair(keyword))
        .flatMap(pair -> pair.timestamp())
        .flatMap(node ->
            node.value() instanceof DateStamp stamp
                ? stamp.date().toLocalDate()
                : Optional.empty());
  }

  private static DayLine line(AgendaItem item, DaySign sign, boolean blocked) {
    Optional<TimeOfDay> time = item.time();
    if (time.isEmpty()) {
      return untimed(item.entry(), Optional.of(item), sign, blocked);
    }
    // An hour of 24 or more is on the next day, on which the agenda has it already.
    int start = time.get().start().toMinutes() % DAY;
    return new DayLine(
        item.entry(),
        Optional.of(item),
        sign,
        OptionalInt.of(start),
        time.get().minutes().stream().mapToInt(length -> start + length).findFirst(),
        blocked);
  }

  private static DaySign sign(AgendaItem item) {
    if (item.habit().isPresent()) {
      return new DaySign.None();
    }
    return switch (item.kind()) {
      case SCHEDULED_REMINDER -> new DaySign.DaysLate(item.distance());
      case DEADLINE_WARNING -> new DaySign.DaysLeft(item.distance());
      case DEADLINE_OVERDUE -> new DaySign.DaysPast(item.distance());
      case RANGE, INACTIVE ->
          item.part().<DaySign>map(DaySign.PartOfRange::new).orElseGet(DaySign.None::new);
      case CLOSED -> new DaySign.Closed();
      case STATE -> stateChange(item);
      default -> new DaySign.None();
    };
  }

  /** What was done takes an entry from no part, wherever it is listed. */
  private static boolean isRecord(DayLine line) {
    return line.item().filter(DayJournalBuilder::isRecord).isPresent();
  }

  private static boolean isRecord(AgendaItem item) {
    return switch (item.kind()) {
      case CLOSED, CLOCK, STATE -> true;
      default -> false;
    };
  }

  /** Whether a record is in the list of the day: only where no part says what was done. */
  private boolean isRecordListed(AgendaItem item) {
    Set<LogRecordKind> shown = request.preferences().agenda().logMode();
    return !isListed(NamedPart.DONE)
        && switch (item.kind()) {
          case CLOSED -> shown.contains(LogRecordKind.CLOSED);
          case CLOCK -> shown.contains(LogRecordKind.CLOCK);
          case STATE -> shown.contains(LogRecordKind.STATE);
          default -> false;
        };
  }

  // --- Inactive timestamps ------------------------------------------------------

  /** Leaves out the inactive timestamps of the entries that stand in a part without them. */
  private void leaveOutMentions() {
    Map<Part, List<DayLine>> all = new HashMap<>(ofAgenda);
    ofAgenda.replaceAll((_, lines) -> lines.stream().filter(line -> !isMention(line)).toList());
    Set<EntryInfo> placed = new HashSet<>();
    for (DayPart part : parts(counted(), List.of())) {
      part.lines().stream()
          .filter(line -> !isRecord(line))
          .map(DayLine::entry)
          .forEach(placed::add);
    }
    ofAgenda.putAll(all);
    ofAgenda.replaceAll((_, lines) ->
        lines.stream().filter(line -> !isMention(line) || !placed.contains(line.entry())).toList());
  }

  private static boolean isMention(DayLine line) {
    return line.item().filter(item -> item.kind() == AgendaItem.Kind.INACTIVE).isPresent();
  }

  /**
   * Leaves out the inactive timestamps of the lines that Done lists. A task of the note of the day
   * that the agenda has for an inactive timestamp in place of the note is there as without it.
   *
   * @param planned the rows without any inactive timestamp
   */
  private List<ViewResult.Row> withoutRepeats(
      List<ViewResult.Row> rows, List<ViewResult.Row> planned) {
    Map<EntryInfo, List<Span>> records = recordsOfDone();
    List<ViewResult.Row> kept = new ArrayList<>();
    List<ViewResult.Row> unread = new ArrayList<>();
    Set<EntryInfo> dated = new HashSet<>();
    for (ViewResult.Row row : rows) {
      AgendaItem item = row.item().orElseThrow();
      switch (item.kind()) {
        case NOTE -> {}
        case DIARY -> unread.add(row);
        case INACTIVE -> {
          if (!isOfDone(item, records)) {
            kept.add(row);
          }
        }
        case TIMESTAMP, RANGE -> {
          kept.add(row);
          dated.add(row.entry());
        }
        default -> kept.add(row);
      }
    }
    planned.stream()
        .filter(row -> row.item().orElseThrow().kind() == AgendaItem.Kind.NOTE)
        .filter(row -> !dated.contains(row.entry()))
        .forEach(kept::add);
    kept.addAll(unread);
    return kept;
  }

  /** Returns where the records are that Done takes, but for the clock lines. */
  private Map<EntryInfo, List<Span>> recordsOfDone() {
    Map<EntryInfo, List<Span>> records = new HashMap<>();
    if (!isListed(NamedPart.DONE)) {
      return records;
    }
    for (AgendaItem item : items) {
      boolean taken =
          switch (item.kind()) {
            case CLOSED -> journal.done().contains(Done.CLOSED);
            case STATE -> journal.done().contains(Done.STATE);
            default -> false;
          };
      if (taken) {
        records.computeIfAbsent(item.entry(), _ -> new ArrayList<>()).add(item.span());
      }
    }
    if (journal.done().contains(Done.NOTE)) {
      for (DayLine line : notes()) {
        if (line.sign() instanceof DaySign.NoteTaken(LogNote note)) {
          records.computeIfAbsent(line.entry(), _ -> new ArrayList<>()).add(note.at().span());
        }
      }
    }
    return records;
  }

  /** Whether an inactive timestamp is that of a line of Done, by its place in the text. */
  private boolean isOfDone(AgendaItem item, Map<EntryInfo, List<Span>> records) {
    int at = item.span().start();
    return records.getOrDefault(item.entry(), List.of()).stream()
            .anyMatch(record -> record.start() <= at && at < record.end())
        || isListed(NamedPart.DONE)
            && journal.done().contains(Done.CLOCK)
            && ClockedTime.stretches(item.entry(), ALWAYS).stream()
                .anyMatch(stretch -> stretch.stamp().start() == at);
  }

  // --- Under way, earlier notes -------------------------------------------------

  private void findRunning() {
    LocalDateTime now = request.today().atStartOfDay().plusMinutes(request.now());
    for (FileOutline file : request.files()) {
      for (RunningClock clock : RunningClocks.of(file)) {
        if (isShown(clock.entry())) {
          long minutes = Math.max(0, Duration.between(clock.start(), now).toMinutes());
          running.putIfAbsent(clock.entry(), new DaySign.Running(clock.start(), minutes));
        }
      }
    }
  }

  /** Returns one line for each entry, for the first of its reasons. */
  private List<DayLine> underWay() {
    Map<EntryInfo, DayLine> lines = new LinkedHashMap<>();
    if (isToday) {
      running.forEach(
          (entry, clock) -> add(lines, untimed(entry, Optional.empty(), clock, isDimmed(entry))));
    }
    List<DayLine> dated = ofAgenda.getOrDefault(NamedPart.UNDER_WAY, List.of());
    dated.stream().filter(DayJournalBuilder::isRange).forEach(line -> add(lines, line));
    dated.forEach(line -> add(lines, line));
    found.getOrDefault(NamedPart.UNDER_WAY, List.of()).forEach(row -> add(lines, ofQuery(row)));
    return List.copyOf(lines.values());
  }

  private static void add(Map<EntryInfo, DayLine> lines, DayLine line) {
    lines.putIfAbsent(line.entry(), line);
  }

  private static boolean isRange(DayLine line) {
    return line.sign() instanceof DaySign.PartOfRange;
  }

  private List<DayLine> earlier() {
    BlockedTasks blocked = new BlockedTasks(request.preferences());
    List<DayLine> lines = new ArrayList<>();
    for (EarlierTask task : earlierTasks()) {
      Look look = blocked.look(task.entry());
      if (isShown(task.entry()) && look != Look.HIDDEN) {
        lines.add(
            untimed(
                task.entry(),
                Optional.empty(),
                new DaySign.LeftInNote(task.day()),
                look == Look.DIMMED));
      }
    }
    return lines;
  }

  private List<EarlierTask> earlierTasks() {
    if (earlier.isEmpty()) {
      earlier = Optional.of(request.earlier().get());
    }
    return earlier.get();
  }

  private boolean isDimmed(EntryInfo entry) {
    return new BlockedTasks(request.preferences()).look(entry) != Look.PLAIN;
  }

  private boolean isShown(EntryInfo entry) {
    return isShown(request, entry);
  }

  /** Whether an entry counts for the clocks. */
  static boolean isShown(Request request, EntryInfo entry) {
    return !entry.hidden() && request.filter().test(entry);
  }

  // --- Done -------------------------------------------------------------------

  private record ClockLine(EntryInfo entry, ClockedTime.Stretch stretch) {}

  private List<ClockLine> clocked() {
    ClockedTime.Period period = ClockedTime.Period.ofDays(day, day);
    List<ClockLine> lines = new ArrayList<>();
    for (FileOutline file : request.files()) {
      for (EntryInfo entry : file.entries()) {
        if (!isShown(entry)) {
          continue;
        }
        for (ClockedTime.Stretch stretch : ClockedTime.stretches(entry, period)) {
          lines.add(new ClockLine(entry, stretch));
        }
      }
    }
    return lines;
  }

  /** Returns the records of the day by their time; those that have none are the last. */
  private List<DayLine> done(List<ClockLine> clocked) {
    Map<Done, List<DayLine>> kinds = new EnumMap<>(Done.class);
    for (Done kind : journal.done()) {
      kinds.put(
          kind,
          switch (kind) {
            case CLOSED -> records(AgendaItem.Kind.CLOSED).toList();
            case CLOCK -> clocked.stream().map(this::line).toList();
            case STATE -> stateChanges();
            case NOTE -> notes();
          });
    }
    return kinds.values().stream()
        .flatMap(List::stream)
        .sorted(Comparator.comparingInt(line -> line.start().orElse(DAY)))
        .toList();
  }

  private Stream<DayLine> records(AgendaItem.Kind kind) {
    return items.stream()
        .filter(item -> item.kind() == kind)
        .map(item -> line(item, sign(item), false));
  }

  private DayLine line(ClockLine clock) {
    LocalDateTime from = clock.stretch().start();
    int start = from.toLocalDate().isBefore(day) ? 0 : from.getHour() * 60 + from.getMinute();
    return new DayLine(
        clock.entry(),
        Optional.empty(),
        new DaySign.Clocked(from, clock.stretch().minutes()),
        OptionalInt.of(start),
        OptionalInt.of(start + (int) clock.stretch().minutes()),
        false);
  }

  /** Leaves out the change to the state in which an entry that is listed as closed was closed. */
  private List<DayLine> stateChanges() {
    Set<EntryInfo> closed =
        journal.done().contains(Done.CLOSED)
            ? entries(records(AgendaItem.Kind.CLOSED).toList())
            : Set.of();
    return records(AgendaItem.Kind.STATE)
        .filter(line ->
            !(closed.contains(line.entry())
                && isDone(line.entry())
                && line.sign() instanceof DaySign.StateChanged(_, Optional<String> to)
                && to.equals(line.entry().keyword())))
        .toList();
  }

  /** The text of the item is from the bullet of the record to the end of its date. */
  private static DaySign stateChange(AgendaItem item) {
    SourceText source = item.entry().file().document().source();
    Span record = new Span(item.span().start() + 1, item.span().end());
    return LogRecord.parse(source, record).orElse(null) instanceof StateChange change
        ? new DaySign.StateChanged(change.from().map(source::text), change.to().map(source::text))
        : new DaySign.StateChanged(Optional.empty(), Optional.empty());
  }

  private List<DayLine> notes() {
    if (notes.isEmpty()) {
      notes = Optional.of(readNotes());
    }
    return notes.get();
  }

  /** Reads the entries only in which the date of the day is written. */
  private List<DayLine> readNotes() {
    String date = "[" + day;
    List<DayLine> lines = new ArrayList<>();
    for (FileOutline file : request.files()) {
      String text = file.file().document().source().text();
      List<EntryInfo> entries = file.entries();
      int entry = -1;
      int read = -1;
      for (int at = text.indexOf(date); at >= 0; at = text.indexOf(date, at + 1)) {
        while (entry + 1 < entries.size() && entries.get(entry + 1).entry().span().start() <= at) {
          entry++;
        }
        if (entry > read) {
          read = entry;
          if (isShown(entries.get(entry))) {
            addNotes(entries.get(entry), lines);
          }
        }
      }
    }
    return lines;
  }

  private void addNotes(EntryInfo entry, List<DayLine> lines) {
    SourceText source = entry.file().document().source();
    List<Element> elements =
        entry.entry().section().map(section -> section.elements()).orElse(List.of());
    for (Element element : elements) {
      switch (element) {
        case Drawer drawer ->
            Logbook.records(source, drawer).stream()
                .filter(record -> !label(record, source).equals(REFILED))
                .forEach(record -> addNote(entry, record, lines));
        case PlainList list ->
            list.items().stream()
                .flatMap(item -> Logbook.record(source, item).stream())
                .filter(record -> NOTES.contains(label(record, source)))
                .forEach(record -> addNote(entry, record, lines));
        default -> {}
      }
    }
  }

  private static String label(LogRecord record, SourceText source) {
    return record instanceof LogNote note ? note.label().map(source::text).orElse("") : "";
  }

  private void addNote(EntryInfo entry, LogRecord record, List<DayLine> lines) {
    if (record instanceof LogNote note
        && note.at().value() instanceof DateStamp stamp
        && stamp.date().toLocalDate().filter(day::equals).isPresent()) {
      lines.add(
          new DayLine(
              entry,
              Optional.empty(),
              new DaySign.NoteTaken(note),
              stamp.start().stream().mapToInt(time -> time.toMinutes() % DAY).findFirst(),
              OptionalInt.empty(),
              false));
    }
  }

  // --- The head ---------------------------------------------------------------

  private Stream<DayName> holidays() {
    return request.preferences().agenda().holidays().stream()
        .filter(holiday -> !holiday.between(day, day).isEmpty())
        .map(Holiday::name)
        .map(name -> new DayName(name, Optional.empty()));
  }

  private Summary summary(List<DayPart> parts, long clockedMinutes) {
    Set<EntryInfo> tasks = Collections.newSetFromMap(new IdentityHashMap<>());
    for (DayPart part : parts) {
      if (part.part() == NamedPart.SCHEDULE
          || part.part() == NamedPart.TO_DO
          || part.part() == NamedPart.LATE) {
        part.lines().stream()
            .filter(line -> line.item().filter(DayJournalBuilder::isOfDay).isPresent())
            .map(DayLine::entry)
            .filter(entry -> entry.state().isPresent())
            .forEach(tasks::add);
      }
    }
    items.stream()
        .filter(item -> item.kind() == AgendaItem.Kind.CLOSED)
        .map(AgendaItem::entry)
        .filter(DayJournalBuilder::isDone)
        .forEach(tasks::add);
    return new Summary(
        (int) tasks.stream().filter(DayJournalBuilder::isDone).count(),
        tasks.size(),
        clockedMinutes);
  }

  /** Whether an item makes its entry one of the tasks of the day, in whichever part it is. */
  private static boolean isOfDay(AgendaItem item) {
    return item.habit().isEmpty()
        && !isRecord(item)
        && item.kind() != AgendaItem.Kind.DEADLINE_WARNING
        && item.kind() != AgendaItem.Kind.DIARY;
  }

  private static boolean isDone(EntryInfo entry) {
    return entry.state().filter(EntryInfo.State.DONE::equals).isPresent();
  }

  private static Set<EntryInfo> entries(Collection<DayLine> lines) {
    Set<EntryInfo> entries = new HashSet<>();
    lines.forEach(line -> entries.add(line.entry()));
    return entries;
  }
}
