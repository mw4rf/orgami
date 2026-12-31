package orgami.app.journal;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.DateMark;
import orgami.app.model.DateWords;
import orgami.app.model.EventRows;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ViewRows;
import orgami.app.platform.SystemEvent;
import orgami.app.views.ListPage;
import orgami.app.work.Background;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.JournalPreferences;
import orgami.engine.preferences.JournalPreferences.LineDetail;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.preferences.JournalPreferences.Part;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/**
 * The agenda of one day as the Journal shows it: what has a time, then the rest. The lines are
 * those of the list of the day, each of them once, in another order only. Immutable.
 *
 * @param timed by their time; the events that have none on this day are the first
 * @param others the entries without a time, those that are late and the deadlines that come, in the
 *     order of the agenda
 * @param parts which of the two are shown, in this order; the other one is empty
 */
public record DayLines(
    LocalDate day, List<Line> timed, List<EntryLine> others, List<NamedPart> parts) {
  private static final int DAY = 24 * 60;

  /** A line of the day. */
  public sealed interface Line {
    /** The minute of the day that it starts at; nothing if it has no time on this day. */
    OptionalInt start();
  }

  /**
   * An entry.
   *
   * @param end the minute that it ends at, which may be on the next day
   * @param assumed for how many minutes it is under way if it has no end
   * @param time what is shown of its time; empty if it has none
   * @param place what is shown under the title: the heading above or else the category, the
   *     category, or nothing
   * @param deadline what is shown with a flag
   */
  public record EntryLine(
      EntryRow row,
      OptionalInt start,
      OptionalInt end,
      int assumed,
      String time,
      String place,
      Optional<DateMark> deadline)
      implements Line {
    public EntryInfo entry() {
      return row.entry();
    }

    /** Whether it has started and is not over. */
    boolean isUnderWay(int minute) {
      return start.isPresent()
          && start.getAsInt() <= minute
          && minute < end.orElse(start.getAsInt() + assumed);
    }

    @Override
    public String toString() {
      return "EntryLine[start=" + start + "]";
    }
  }

  /** An event of the calendar of the system, to be read only. */
  public record EventLine(EventRow row, OptionalInt start) implements Line {}

  public DayLines {
    parts = List.copyOf(parts);
    timed = parts.contains(NamedPart.SCHEDULE) ? List.copyOf(timed) : List.of();
    others = parts.contains(NamedPart.TO_DO) ? List.copyOf(others) : List.of();
  }

  static DayLines none(LocalDate day) {
    return new DayLines(day, List.of(), List.of(), shown(JournalPreferences.DEFAULTS.parts()));
  }

  /** Returns the parts that these lines can have, in their order; the others are left out. */
  private static List<NamedPart> shown(List<Part> parts) {
    return Stream.of(NamedPart.SCHEDULE, NamedPart.TO_DO)
        .filter(parts::contains)
        .sorted(Comparator.comparingInt(parts::indexOf))
        .toList();
  }

  /** The entries, in the order in which they are shown. The same one may be there twice. */
  public List<EntryLine> entries() {
    List<EntryLine> all = new ArrayList<>();
    for (NamedPart part : parts) {
      switch (part) {
        case SCHEDULE ->
            timed.stream()
                .filter(EntryLine.class::isInstance)
                .map(EntryLine.class::cast)
                .forEach(all::add);
        case TO_DO -> all.addAll(others);
        default -> {}
      }
    }
    return all;
  }

  /**
   * Evaluates the agenda of a day. Not on the JavaFX Application Thread.
   *
   * @param request that of the list of the day
   * @param shown what is shown of it
   * @param events those of the day, which are left out if the preferences want none in lists
   */
  public static DayLines of(
      ListPage.Request request,
      JournalPreferences shown,
      List<SystemEvent> events,
      Messages messages) {
    Background.requireBackground();
    ViewResult result =
        new ViewEvaluator(request.preferences(), request.agenda())
            .evaluate(
                request.filter().in(request.view(), request.preferences()),
                request.files(),
                request.today());
    ViewRows words = ViewRows.whole(request.preferences(), messages, request.today());
    DateWords dates = new DateWords(messages, request.today());
    List<EntryRow> rows = new ArrayList<>();
    for (ListItem item : words.of(result).items()) {
      if (item instanceof EntryRow row) {
        rows.add(row);
      }
    }
    // One row for each of these, in the same order.
    List<ViewResult.Row> found =
        result.blocks().stream()
            .flatMap(block -> block.groups().stream())
            .flatMap(group -> group.rows().stream())
            .toList();
    List<Line> timed = new ArrayList<>();
    List<EntryLine> others = new ArrayList<>();
    for (ListItem item :
        new EventRows(
                request.view(),
                request.preferences().agenda(),
                request.day(),
                messages,
                request.today())
            .in(
                new AgendaList(List.of()),
                request.preferences().calendar().eventsInLists() ? events : List.of())
            .items()) {
      if (item instanceof EventRow row) {
        timed.add(new EventLine(row, start(row.event(), request.day())));
      }
    }
    for (int i = 0; i < rows.size(); i++) {
      EntryLine line =
          line(
              rows.get(i),
              found.get(i).item(),
              request.preferences().agenda().underWayMinutes(),
              words,
              dates,
              shown.lineDetail());
      if (line.start().isPresent()) {
        timed.add(line);
      } else {
        others.add(line);
      }
    }
    timed.sort(Comparator.comparingInt(line -> line.start().orElse(-1)));
    return new DayLines(request.day(), timed, others, shown(shown.parts()));
  }

  private static OptionalInt start(SystemEvent event, LocalDate day) {
    return event.allDay() || event.firstDay().isBefore(day)
        ? OptionalInt.empty()
        : OptionalInt.of(minute(event.start().toLocalTime()));
  }

  static int minute(LocalTime time) {
    return time.getHour() * 60 + time.getMinute();
  }

  private static EntryLine line(
      EntryRow row,
      Optional<AgendaItem> item,
      int assumed,
      ViewRows words,
      DateWords dates,
      LineDetail detail) {
    Optional<TimeOfDay> time = item.flatMap(AgendaItem::time);
    // An hour of 24 or more is on the next day, on which the agenda has it already.
    OptionalInt start =
        time.map(when -> OptionalInt.of(when.start().toMinutes() % DAY))
            .orElse(OptionalInt.empty());
    OptionalInt end =
        time.flatMap(TimeOfDay::minutes)
            .map(length -> OptionalInt.of(start.getAsInt() + length))
            .orElse(OptionalInt.empty());
    List<String> above = row.entry().outlinePath();
    return new EntryLine(
        row,
        start,
        end,
        assumed,
        time.map(when -> dates.time(when.start(), Optional.empty())).orElse(""),
        switch (detail) {
          case PLACE -> above.isEmpty() ? row.entry().category() : above.getLast();
          case CATEGORY -> row.entry().category();
          case NONE -> "";
        },
        start.isPresent() || !isOfDeadline(item)
            ? Optional.empty()
            : words.date(row.entry(), DateMark.Kind.DEADLINE));
  }

  private static boolean isOfDeadline(Optional<AgendaItem> item) {
    return item.filter(one ->
            switch (one.kind()) {
              case DEADLINE, DEADLINE_WARNING, DEADLINE_OVERDUE -> !one.isComputed();
              default -> false;
            })
        .isPresent();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "DayLines[day=" + day + ", timed=" + timed.size() + ", others=" + others.size() + "]";
  }
}
