package orgami.app.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.DateWords;
import orgami.app.model.EventRows;
import orgami.app.model.Filter;
import orgami.app.model.LineSign;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.Notice;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.model.ReminderRows;
import orgami.app.model.SignWords;
import orgami.app.model.ViewRows;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.SessionState;
import orgami.app.views.DayView;
import orgami.app.views.ListPage;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DayJournal;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.DayLine;
import orgami.engine.journal.DayPart;
import orgami.engine.journal.DayProblem;
import orgami.engine.journal.DaySign;
import orgami.engine.preferences.JournalPreferences.LineDetail;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.preferences.JournalPreferences.Section;
import orgami.engine.preferences.Preferences;
import orgami.engine.query.GroupKey;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.ViewProblem;
import orgami.engine.view.ViewResult;
import orgami.orgcore.timestamp.ClockTime;

/**
 * A day of the Journal as it is shown: the {@link DayJournal} of the engine in words, with the
 * events of the calendar of the system in Schedule and the reminders of the system in their part.
 * Immutable.
 *
 * @param journal what it is made from
 * @param groups the parts that have a line, in their order
 * @param problems what is wrong with the queries of the preferences, a sentence each
 */
public record JournalDay(DayJournal journal, List<Group> groups, List<String> problems) {
  /**
   * A part with its lines.
   *
   * @param name what the user reads
   */
  public record Group(Part part, String name, List<Line> lines) {
    public Group {
      lines = List.copyOf(lines);
    }

    /** The entries, without what is of other calendars. */
    public List<EntryLine> entries() {
      return lines.stream().filter(EntryLine.class::isInstance).map(EntryLine.class::cast).toList();
    }

    /** Describes the size only: a name comes from the preferences (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Group[lines=" + lines.size() + "]";
    }
  }

  /** A line of a part. */
  public sealed interface Line {
    /** The minute of the day that it starts at; nothing if it has no time on this day. */
    OptionalInt start();
  }

  /**
   * An entry.
   *
   * @param part the one it stands in
   * @param line what the engine says of it
   * @param assumed for how many minutes it is under way if it has no end
   * @param time what is shown of its time; empty if it has none
   * @param place what is shown under the title: the heading above or else the category, the
   *     category, or nothing
   * @param sign why it is there, if that is to be said; not that a clock runs
   * @param writable whether its file can be written
   */
  public record EntryLine(
      Part part,
      DayLine line,
      EntryRow row,
      int assumed,
      String time,
      String place,
      Optional<LineSign> sign,
      boolean writable)
      implements Line {
    public EntryInfo entry() {
      return row.entry();
    }

    @Override
    public OptionalInt start() {
      return line.start();
    }

    /** The clock of the entry, if it runs. */
    public Optional<DaySign.Running> running() {
      return line.running()
          .or(() ->
              line.sign() instanceof DaySign.Running running
                  ? Optional.of(running)
                  : Optional.empty());
    }

    /** Whether it says what happened, and not what is planned. */
    boolean isRecord() {
      return switch (line.sign()) {
        case DaySign.Clocked _, DaySign.Closed _, DaySign.StateChanged _, DaySign.NoteTaken _ ->
            true;
        default -> false;
      };
    }

    /** Whether it has started and is not over. */
    boolean isUnderWay(int minute) {
      return !time.isEmpty()
          && !isRecord()
          && start().getAsInt() <= minute
          && minute < line.end().orElse(start().getAsInt() + assumed);
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "EntryLine[" + line + "]";
    }
  }

  /** An event of the calendar of the system, to be read only. */
  public record EventLine(EventRow row, OptionalInt start) implements Line {}

  /** A reminder of the system, to be read only. One that is late has no time on this day. */
  public record ReminderLine(ReminderRow row, OptionalInt start) implements Line {}

  /**
   * What a day is made from.
   *
   * @param now the time of the clocks that run
   * @param earlier gives the tasks of the notes of earlier days; asked in the background
   * @param events those of the day, left out if the preferences want none in lists
   * @param reminders those of the system that the day shows, in their order; likewise
   */
  public record Request(
      LocalDate day,
      Filter filter,
      SessionState state,
      LocalDateTime now,
      Supplier<List<EarlierTask>> earlier,
      List<SystemEvent> events,
      List<SystemReminder> reminders) {
    public Request {
      events = List.copyOf(events);
      reminders = List.copyOf(reminders);
    }

    /** Makes one of a day without reminders of the system. */
    public Request(
        LocalDate day,
        Filter filter,
        SessionState state,
        LocalDateTime now,
        Supplier<List<EarlierTask>> earlier,
        List<SystemEvent> events) {
      this(day, filter, state, now, earlier, events, List.of());
    }

    @Override
    public String toString() {
      return "Request[" + day + "]";
    }
  }

  public JournalDay {
    groups = List.copyOf(groups);
    problems = List.copyOf(problems);
  }

  /** Makes a day. Not on the JavaFX Application Thread. */
  public static JournalDay of(Request request, Messages messages) {
    Background.requireBackground();
    SessionState state = request.state();
    Preferences preferences = state.preferences();
    DayJournal journal =
        DayJournal.of(
            new DayJournal.Request(
                state.content().listedFiles(),
                state.content().agenda(),
                preferences,
                request.day(),
                state.today(),
                minute(request.now().toLocalTime()),
                request.filter().among(state.content().listedFiles(), preferences, state.today()),
                request.earlier()));
    return new Maker(request, messages).make(journal);
  }

  public LocalDate day() {
    return journal.day();
  }

  /** The entries, in the order in which they are shown. The same one may be there twice. */
  public List<EntryLine> entries() {
    return groups.stream().flatMap(group -> group.entries().stream()).toList();
  }

  /** Returns a part, if it has a line. */
  public Optional<Group> part(Part wanted) {
    return groups.stream().filter(group -> group.part().equals(wanted)).findFirst();
  }

  /**
   * Returns the parts with one of them in its place even if it has no line, provided that the
   * preferences list it.
   */
  List<Group> groupsWith(Part wanted, Messages messages) {
    return order(journal).stream()
        .flatMap(part ->
            part(part)
                .or(() ->
                    part.equals(wanted)
                        ? Optional.of(new Group(part, name(part, messages), List.of()))
                        : Optional.empty())
                .stream())
        .toList();
  }

  /**
   * Returns every part in its place. The reminders of the system come after To do if the
   * preferences do not say where they are, or last if To do is not there either.
   */
  private static List<Part> order(DayJournal journal) {
    List<Part> all = new ArrayList<>(journal.listed());
    if (!all.contains(NamedPart.SYSTEM_REMINDERS)) {
      int toDo = all.indexOf(NamedPart.TO_DO);
      all.add(toDo < 0 ? all.size() : toDo + 1, NamedPart.SYSTEM_REMINDERS);
    }
    return all;
  }

  static int minute(LocalTime time) {
    return time.getHour() * 60 + time.getMinute();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "JournalDay[day=" + day() + ", groups=" + groups + "]";
  }

  /** The name of a part, in the language of the interface or as the user calls it. */
  static String name(Part part, Messages messages) {
    return switch (part) {
      case NamedPart named -> messages.text("preferences.choice.journal-parts." + named.word());
      case Section section -> section.name();
    };
  }

  /** Puts a day in words. */
  private static final class Maker {
    private final Request request;
    private final SessionState state;
    private final Preferences preferences;
    private final Messages messages;
    private final ViewRows rows;
    private final DateWords dates;
    private final SignWords signs;

    Maker(Request request, Messages messages) {
      this.request = request;
      this.state = request.state();
      this.preferences = state.preferences();
      this.messages = messages;
      this.rows = ViewRows.whole(preferences, messages, state.today());
      this.dates = new DateWords(messages, state.today());
      this.signs = new SignWords(messages, preferences, state.today());
    }

    JournalDay make(DayJournal journal) {
      List<Group> groups = new ArrayList<>();
      List<EventLine> events = events();
      for (Part part : order(journal)) {
        List<Line> lines = journal.part(part).map(this::lines).orElseGet(ArrayList::new);
        if (part == NamedPart.SCHEDULE) {
          insert(events, lines);
        } else if (part == NamedPart.SYSTEM_REMINDERS) {
          lines.addAll(reminders());
        }
        if (!lines.isEmpty()) {
          groups.add(new Group(part, name(part, messages), lines));
        }
      }
      return new JournalDay(journal, groups, journal.problems().stream().map(this::words).toList());
    }

    private List<Line> lines(DayPart part) {
      List<EntryRow> made =
          items(part.lines().stream().map(DayLine::row).toList(), List.of()).stream()
              .map(EntryRow.class::cast)
              .toList();
      List<Line> lines = new ArrayList<>();
      for (int i = 0; i < made.size(); i++) {
        lines.add(line(part.part(), part.lines().get(i), made.get(i)));
      }
      return lines;
    }

    /** As a view of these rows alone has them. */
    private List<ListItem> items(List<ViewResult.Row> found, List<ViewProblem> problems) {
      ViewResult.Block block =
          new ViewResult.Block(
              "",
              List.of(),
              found.isEmpty()
                  ? List.of()
                  : List.of(
                      new ViewResult.Group(new GroupKey.Everything(), found, Optional.empty())),
              Optional.empty(),
              Optional.empty(),
              problems);
      return rows.of(new ViewResult("", List.of(block))).items();
    }

    private String words(DayProblem problem) {
      String reason =
          items(List.of(), List.of(problem.reason())).stream()
              .filter(Notice.class::isInstance)
              .map(item -> ((Notice) item).text())
              .findFirst()
              .orElseThrow();
      return messages.text("journal.problem", name(problem.part(), messages), reason);
    }

    private EntryLine line(Part part, DayLine line, EntryRow row) {
      EntryInfo entry = line.entry();
      LineDetail detail = preferences.ui().journal().lineDetail();
      List<String> above = entry.outlinePath();
      boolean dueToday = line.sign() instanceof DaySign.None && isDeadline(line);
      return new EntryLine(
          part,
          line,
          row,
          preferences.agenda().underWayMinutes(),
          time(line),
          switch (detail) {
            case PLACE -> above.isEmpty() ? entry.category() : above.getLast();
            case CATEGORY -> entry.category();
            case NONE -> "";
          },
          dueToday ? Optional.of(signs.dueOnTheDay()) : signs.of(line.sign(), entry),
          Optional.ofNullable(state.content().files().get(entry.file().path()))
              .filter(file -> file.readOnlyReasons().isEmpty())
              .isPresent());
    }

    private static boolean isDeadline(DayLine line) {
      return line.item().filter(item -> item.kind() == AgendaItem.Kind.DEADLINE).isPresent();
    }

    /** The sign of a clock that runs says since when it does. */
    private String time(DayLine line) {
      if (line.start().isEmpty() || line.sign() instanceof DaySign.Running) {
        return "";
      }
      int minute = line.start().getAsInt();
      return dates.time(new ClockTime(minute / 60, minute % 60), Optional.empty());
    }

    // --- What is of other calendars ---------------------------------------------

    private List<EventLine> events() {
      if (!preferences.calendar().eventsInLists() || request.events().isEmpty()) {
        return List.of();
      }
      ListPage.Request list = DayView.request(request.day(), request.filter(), state);
      return new EventRows(
              list.view(), preferences.agenda(), request.day(), messages, state.today())
          .in(new AgendaList(List.of()), request.events()).items().stream()
              .filter(EventRow.class::isInstance)
              .map(EventRow.class::cast)
              .map(row -> new EventLine(row, start(row.event())))
              .toList();
    }

    private OptionalInt start(SystemEvent event) {
      return event.allDay() || event.firstDay().isBefore(request.day())
          ? OptionalInt.empty()
          : OptionalInt.of(minute(event.start().toLocalTime()));
    }

    private List<ReminderLine> reminders() {
      if (!preferences.calendar().eventsInLists()) {
        return List.of();
      }
      ReminderRows made = new ReminderRows(messages, state.today());
      return request.reminders().stream()
          .map(reminder ->
              new ReminderLine(
                  made.on(reminder, request.day()),
                  reminder
                      .time()
                      .filter(_ -> reminder.isOn(request.day()))
                      .map(time -> OptionalInt.of(minute(time)))
                      .orElse(OptionalInt.empty())))
          .toList();
    }

    /** Puts the events without a time first, and each other one before what starts with it. */
    private static void insert(List<EventLine> events, List<Line> lines) {
      int untimed = 0;
      for (EventLine event : events) {
        if (event.start().isEmpty()) {
          lines.add(untimed++, event);
          continue;
        }
        int at = 0;
        while (at < lines.size()
            && (lines.get(at).start().orElse(-1) < event.start().getAsInt()
                || lines.get(at) instanceof EventLine other
                    && other.start().equals(event.start()))) {
          at++;
        }
        lines.add(at, event);
      }
    }
  }
}
