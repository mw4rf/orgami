package orgami.app.calendar;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.PriorityLabel;
import orgami.app.model.ListItem.TagMark;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/**
 * Asks for the days of a time grid. The agenda of the engine decides what is on each day; this
 * class only sorts its lines into the lanes:
 *
 * <ul>
 *   <li>a deadline is in the lane of the deadlines, with its time if it has one;
 *   <li>a scheduled date, a timestamp or a range within a day is on the grid if it has a time, else
 *       in the lane of the whole days;
 *   <li>a range over one midnight, shorter than 24 hours, is on the grid. Any other range of
 *       several days is in the lane of the whole days, on each of them;
 *   <li>the reminders of today are left out, as their dates are on other days, and so are the
 *       records of the log and the expressions of the diary, which have no day.
 * </ul>
 *
 * @param first the first day shown
 * @param days how many days, 1 to {@link #MAX_DAYS}
 * @param files those that contribute to calendars, in the order of the workspace
 */
public record TimeGridRequest(
    LocalDate first,
    int days,
    Filter filter,
    Preferences preferences,
    List<FileOutline> files,
    AgendaSource agenda,
    LocalDate today) {
  public static final int MAX_DAYS = 7;

  public TimeGridRequest {
    files = List.copyOf(files);
    if (days < 1 || days > MAX_DAYS) {
      throw new IllegalArgumentException(days + " days");
    }
  }

  /** Asks for days of what a session has open. */
  public static TimeGridRequest of(LocalDate first, int days, Filter filter, SessionState state) {
    return new TimeGridRequest(
        first,
        days,
        filter,
        state.preferences(),
        state.content().listedFiles(),
        state.content().agenda(),
        state.today());
  }

  /** Computes what the grid shows. Not on the JavaFX Application Thread. */
  public TimeGridModel evaluate(Messages messages, EntryColors colors) {
    Background.requireBackground();
    ViewResult result =
        new ViewEvaluator(preferences, this::around)
            .evaluate(filter.in(view(), preferences), files, today);
    // Without groups and titles, there is a line for each row of the result, in the same order.
    AgendaList list = new ViewRows(preferences, messages, today).of(result);
    List<AgendaItem> reasons =
        result.blocks().getFirst().groups().stream()
            .flatMap(group -> group.rows().stream())
            .map(row -> row.item().orElseThrow())
            .toList();
    AgendaPreferences hours = preferences.agenda();
    Sorter sorter = new Sorter(messages, colors, hours.defaultEventMinutes(), reasons);
    for (int i = 0; i < reasons.size(); i++) {
      sorter.add(i, (EntryRow) list.items().get(i));
    }
    return new TimeGridModel(
        sorter.days(),
        list,
        new TimeGridModel.Hours(
            hours.dayStartHour(), hours.dayEndHour(), hours.defaultEventMinutes()),
        today);
  }

  /**
   * The view asks for the lines of today; these days answer. There is one more on each side: what
   * goes over midnight may begin or end there.
   */
  private List<AgendaItem> around(
      List<FileOutline> all, LocalDate from, LocalDate to, LocalDate now) {
    return agenda.items(all, first.minusDays(1), first.plusDays(days), now);
  }

  private static ViewPreferences view() {
    return new ViewPreferences(
        "time grid",
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "",
                "",
                Optional.of(NamedSpan.DAY),
                NamedGroup.NONE,
                List.of(),
                List.of(),
                Optional.empty())));
  }

  /** Describes the period only. */
  @Override
  public String toString() {
    return "TimeGridRequest[first=" + first + ", days=" + days + "]";
  }

  /** Puts the lines of the agenda in the lanes. */
  private final class Sorter {
    private final Messages messages;
    private final EntryColors colors;
    private final int defaultLength;
    private final List<AgendaItem> reasons;
    private final DateWords words;
    private final List<TimedOccurrence<GridItem>> timed = new ArrayList<>();
    private final List<List<GridItem>> allDay = lane();
    private final List<List<GridItem>> deadlines = lane();

    Sorter(Messages messages, EntryColors colors, int defaultLength, List<AgendaItem> reasons) {
      this.messages = messages;
      this.colors = colors;
      this.defaultLength = defaultLength;
      this.reasons = reasons;
      this.words = new DateWords(messages, today);
    }

    private List<List<GridItem>> lane() {
      return Stream.<List<GridItem>>generate(ArrayList::new).limit(days).toList();
    }

    List<GridDay> days() {
      List<GridDay> found = new ArrayList<>();
      for (int i = 0; i < days; i++) {
        LocalDate date = first.plusDays(i);
        found.add(
            new GridDay(
                date,
                timed.stream()
                    .filter(item -> DayPart.of(item, date, defaultLength).isPresent())
                    .toList(),
                allDay.get(i),
                deadlines.get(i)));
      }
      return found;
    }

    void add(int rank, EntryRow row) {
      AgendaItem reason = reasons.get(rank);
      switch (reason.kind()) {
        case SCHEDULED, TIMESTAMP -> {
          if (reason.time().isPresent()) {
            addTimed(rank, row, reason);
          } else {
            addToLane(allDay, rank, row, reason);
          }
        }
        case RANGE -> addRange(rank, row, reason);
        case DEADLINE -> addToLane(deadlines, rank, row, reason);
        case SCHEDULED_REMINDER,
            DEADLINE_WARNING,
            DEADLINE_OVERDUE,
            CLOSED,
            CLOCK,
            STATE,
            DIARY -> {}
      }
    }

    private void addRange(int rank, EntryRow row, AgendaItem reason) {
      if (reason.part().isEmpty() && reason.time().isPresent()) {
        addTimed(rank, row, reason);
        return;
      }
      Optional<AgendaItem> other = otherPart(reason);
      if (other.isPresent()) {
        if (reason.part().orElseThrow().day() == 1) {
          addNight(rank, row, reason, other.get());
        }
        return;
      }
      addToLane(allDay, rank, row, reason);
    }

    /** Returns the other day of a range over one midnight that is shorter than 24 hours. */
    private Optional<AgendaItem> otherPart(AgendaItem reason) {
      if (reason.time().isEmpty() || reason.part().filter(part -> part.days() == 2).isEmpty()) {
        return Optional.empty();
      }
      int day = reason.part().get().day();
      return reasons.stream()
          .filter(item ->
              item.kind() == AgendaItem.Kind.RANGE
                  && item.entry() == reason.entry()
                  && item.span().equals(reason.span())
                  && item.part().filter(part -> part.day() != day).isPresent())
          .filter(item -> item.time().isPresent())
          .filter(item ->
              day == 1
                  ? start(item).isBefore(start(reason).plusDays(1))
                  : start(reason).isBefore(start(item).plusDays(1)))
          .findFirst();
    }

    private void addNight(int rank, EntryRow row, AgendaItem reason, AgendaItem last) {
      String time =
          words.time(
              reason.time().orElseThrow().start(), Optional.of(last.time().orElseThrow().start()));
      timed.add(
          TimedOccurrence.between(
              item(rank, row, reason, time, Optional.empty()), start(reason), start(last)));
    }

    private void addTimed(int rank, EntryRow row, AgendaItem reason) {
      TimeOfDay time = reason.time().orElseThrow();
      LocalDateTime start = start(reason);
      timed.add(
          new TimedOccurrence<>(
              item(rank, row, reason, time(reason), Optional.empty()),
              start,
              time.minutes().map(start::plusMinutes)));
    }

    /**
     * Returns when an item starts. An hour of 24 or more belongs to the next day, on which the
     * agenda already lists planned dates and ranges, but not timestamps (oracle {@code
     * agenda/past-midnight.org}).
     */
    private static LocalDateTime start(AgendaItem item) {
      int minutes = item.time().orElseThrow().start().toMinutes();
      return item.day()
          .orElseThrow()
          .atStartOfDay()
          .plusMinutes(
              item.kind() == AgendaItem.Kind.TIMESTAMP ? minutes : minutes % DayPart.DAY_MINUTES);
    }

    private void addToLane(List<List<GridItem>> lane, int rank, EntryRow row, AgendaItem reason) {
      int day = (int) (reason.day().orElseThrow().toEpochDay() - first.toEpochDay());
      if (day < 0 || day >= days) {
        return;
      }
      String time =
          Stream.concat(
                  reason.time().map(_ -> time(reason)).stream(),
                  reason.part().stream()
                      .map(part -> messages.text("calendar.part", part.day(), part.days())))
              .collect(Collectors.joining(" "));
      String lead =
          messages.text(lane == deadlines ? "calendar.item.deadline" : "calendar.item.all-day");
      lane.get(day).add(item(rank, row, reason, time, Optional.of(lead)));
    }

    private String time(AgendaItem reason) {
      TimeOfDay time = reason.time().orElseThrow();
      return words.time(time.start(), time.end());
    }

    /** Says the day of the item, and not the date written, which may be that of another repeat. */
    private GridItem item(
        int rank, EntryRow row, AgendaItem reason, String time, Optional<String> lane) {
      String description =
          Stream.of(
                  row.keyword().map(KeywordMark::word).stream(),
                  row.priority().map(PriorityLabel::text).stream(),
                  Stream.of(row.plainTitle()),
                  lane.stream(),
                  Stream.of(words.full(reason.day().orElseThrow())),
                  Stream.of(time),
                  row.tags().stream().map(TagMark::name),
                  row.category().stream())
              .flatMap(texts -> texts)
              .filter(text -> !text.isEmpty())
              .collect(Collectors.joining(", "));
      return new GridItem(rank, row, reason, colors.of(row.entry()), time, description);
    }
  }
}
