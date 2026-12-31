package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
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
 *   <li>an entry closed on the day, if they are asked for, is where a timestamp would be;
 *   <li>the reminders of today are left out, as their dates are on other days, except those of a
 *       repeat that is due today, which are where the repeat belongs. So are the other records of
 *       the log and the expressions of the diary that are not read, which have no day.
 * </ul>
 *
 * @param first the first day shown
 * @param days how many days, 1 to {@link #MAX_DAYS}
 * @param files those that contribute to calendars, in the order of the workspace
 * @param closed whether the entries closed on a day are there too, as the log of Emacs shows them
 * @param hidden the days of the week that are left out
 */
public record TimeGridRequest(
    LocalDate first,
    int days,
    Filter filter,
    Preferences preferences,
    List<FileOutline> files,
    AgendaSource agenda,
    LocalDate today,
    boolean closed,
    Set<DayOfWeek> hidden) {
  public static final int MAX_DAYS = 7;

  public TimeGridRequest {
    files = List.copyOf(files);
    hidden = Set.copyOf(hidden);
    if (days < 1 || days > MAX_DAYS) {
      throw new IllegalArgumentException(days + " days");
    }
  }

  /** Asks without the entries closed on the days. */
  public TimeGridRequest(
      LocalDate first,
      int days,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today) {
    this(first, days, filter, preferences, files, agenda, today, false, Set.of());
  }

  /** Asks for the same days with the entries closed on them, or without. */
  public TimeGridRequest withClosed(boolean value) {
    return new TimeGridRequest(
        first, days, filter, preferences, files, agenda, today, value, hidden);
  }

  /** Asks for the same without some days of the week. */
  public TimeGridRequest without(Set<DayOfWeek> daysOfWeek) {
    return new TimeGridRequest(
        first, days, filter, preferences, files, agenda, today, closed, daysOfWeek);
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
    // One day more on each side: what goes over midnight may begin or end there.
    ViewResult result =
        CalendarItems.ask(
            first.minusDays(1),
            first.plusDays(days),
            filter,
            preferences,
            files,
            agenda,
            today,
            closed);
    // Without groups and titles, there is a line for each row of the result, in the same order.
    AgendaList list = ViewRows.whole(preferences, messages, today).of(result);
    List<AgendaItem> reasons = CalendarItems.reasons(result);
    Sorter sorter =
        new Sorter(messages, colors, preferences.agenda().defaultEventMinutes(), reasons);
    for (int i = 0; i < reasons.size(); i++) {
      sorter.add(i, (EntryRow) list.items().get(i));
    }
    return new TimeGridModel(
        sorter.days(),
        list,
        TimeGridModel.Hours.of(preferences),
        today,
        preferences.calendar().shadedDays());
  }

  /** Describes the period only. */
  @Override
  public String toString() {
    return "TimeGridRequest[first=" + first + ", days=" + days + "]";
  }

  /** Puts the lines of the agenda in the lanes. */
  private final class Sorter {
    private final Messages messages;
    private final CalendarItems items;
    private final int defaultLength;
    private final List<AgendaItem> reasons;
    private final DateWords words;
    private final List<TimedOccurrence<GridItem>> timed = new ArrayList<>();
    private final List<List<GridItem>> allDay = lane();
    private final List<List<GridItem>> deadlines = lane();

    Sorter(Messages messages, EntryColors colors, int defaultLength, List<AgendaItem> reasons) {
      this.messages = messages;
      this.items = new CalendarItems(messages, colors, today, preferences.calendar().entries());
      this.defaultLength = defaultLength;
      this.reasons = reasons;
      this.words = new DateWords(messages, today);
    }

    private List<List<GridItem>> lane() {
      return Stream.<List<GridItem>>generate(ArrayList::new).limit(days).toList();
    }

    List<GridDay> days() {
      List<GridDay> found = new ArrayList<>();
      Comparator<GridItem> order =
          Comparator.comparing(GridItem::reason, CalendarItems.order(preferences));
      for (int i = 0; i < days; i++) {
        LocalDate date = first.plusDays(i);
        if (hidden.contains(date.getDayOfWeek())) {
          continue;
        }
        allDay.get(i).sort(order);
        deadlines.get(i).sort(order);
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
      if (!CalendarItems.isOnItsDay(reason, closed)) {
        return;
      }
      switch (reason.kind()) {
        case SCHEDULED, SCHEDULED_REMINDER, TIMESTAMP, SEXP, CLOSED -> addDate(rank, row, reason);
        case RANGE -> addRange(rank, row, reason);
        case INACTIVE -> {
          if (CalendarItems.isRange(reason)) {
            addRange(rank, row, reason);
          } else {
            addDate(rank, row, reason);
          }
        }
        case NOTE -> addToLane(allDay, rank, row, reason);
        case DEADLINE, DEADLINE_OVERDUE -> addToLane(deadlines, rank, row, reason);
        case DEADLINE_WARNING, CLOCK, STATE, DIARY -> {}
      }
    }

    private void addDate(int rank, EntryRow row, AgendaItem reason) {
      if (CalendarItems.timeOfDay(reason).isPresent()) {
        addTimed(rank, row, reason);
      } else {
        addToLane(allDay, rank, row, reason);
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
              item.kind() == reason.kind()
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
              items.item(rank, row, reason, time, time, Optional.empty()),
              start(reason),
              start(last)));
    }

    private void addTimed(int rank, EntryRow row, AgendaItem reason) {
      String time = items.time(reason);
      LocalDateTime start = start(reason);
      timed.add(
          new TimedOccurrence<>(
              items.item(rank, row, reason, time, time, items.lead(reason)),
              start,
              CalendarItems.timeOfDay(reason).orElseThrow().minutes().map(start::plusMinutes)));
    }

    /**
     * Returns when an item starts. An hour of 24 or more belongs to the next day, on which the
     * agenda already lists planned dates and ranges, but not timestamps (oracle {@code
     * agenda/past-midnight.org}).
     */
    private static LocalDateTime start(AgendaItem item) {
      int minutes = CalendarItems.timeOfDay(item).orElseThrow().start().toMinutes();
      return item.day()
          .orElseThrow()
          .atStartOfDay()
          .plusMinutes(
              item.kind() == AgendaItem.Kind.TIMESTAMP
                      || CalendarItems.isInactive(item) && !CalendarItems.isRange(item)
                  ? minutes
                  : minutes % DayPart.DAY_MINUTES);
    }

    private void addToLane(List<List<GridItem>> lane, int rank, EntryRow row, AgendaItem reason) {
      int day = (int) (reason.day().orElseThrow().toEpochDay() - first.toEpochDay());
      if (day < 0 || day >= days) {
        return;
      }
      String time =
          items.withPart(
              CalendarItems.timeOfDay(reason).map(_ -> items.time(reason)).orElse(""), reason);
      // A range of several days is there with its times.
      String lead = items.lead(reason).orElse(messages.text("calendar.item.all-day"));
      lane.get(day).add(items.item(rank, row, reason, time, time, Optional.of(lead)));
    }
  }
}
