package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.model.AgendaList;
import orgami.app.platform.SystemEvent;
import orgami.app.write.TimeBlock;
import orgami.engine.operations.When;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.CalendarGestures;
import orgami.engine.preferences.CalendarHours;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.orgcore.timestamp.ClockTime;

/**
 * What a time grid shows. Immutable, and made in the background by a {@link TimeGridRequest}.
 *
 * @param days in their order, some of a week maybe left out; none before the first model is there
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param hours of the preferences, with how they look and what the mouse does there
 * @param today the day that is marked as such
 * @param shaded the days of the week that have a shade
 */
public record TimeGridModel(
    List<GridDay> days, AgendaList rows, Hours hours, LocalDate today, Set<DayOfWeek> shaded) {
  /** A grid without a day. */
  public static final TimeGridModel EMPTY =
      new TimeGridModel(List.of(), AgendaList.EMPTY, new Hours(0, 24, 60), LocalDate.EPOCH);

  public TimeGridModel {
    days = List.copyOf(days);
    shaded = Set.copyOf(shaded);
  }

  /** A grid whose days have no shade. */
  public TimeGridModel(List<GridDay> days, AgendaList rows, Hours hours, LocalDate today) {
    this(days, rows, hours, today, Set.of());
  }

  /**
   * Returns the same days with some of the entries only. The events of the system are not asked
   * for.
   *
   * @param wanted by the line of the agenda that an entry is there for
   */
  public TimeGridModel only(Predicate<AgendaItem> wanted) {
    Predicate<GridItem> stays = item -> item.event().isPresent() || wanted.test(item.reason());
    return new TimeGridModel(
        days.stream()
            .map(day ->
                new GridDay(
                    day.date(),
                    day.timed().stream().filter(shown -> stays.test(shown.key())).toList(),
                    day.allDay().stream().filter(stays).toList(),
                    day.deadlines().stream().filter(stays).toList()))
            .toList(),
        rows,
        hours,
        today,
        shaded);
  }

  /** Returns the lines of the agenda that the entries of the days are there for. */
  public List<AgendaItem> reasons() {
    return days.stream()
        .flatMap(GridDay::items)
        .filter(item -> item.event().isEmpty())
        .map(GridItem::reason)
        .toList();
  }

  /** Returns the events of the calendar of the system that are on the days. */
  public List<SystemEvent> events() {
    return days.stream()
        .flatMap(GridDay::items)
        .flatMap(item -> item.event().stream())
        .distinct()
        .toList();
  }

  /** Whether a day has a shade. */
  boolean isShaded(GridDay day) {
    return shaded.contains(day.date().getDayOfWeek());
  }

  /**
   * The hours of a day.
   *
   * @param start the first hour in sight when the grid opens
   * @param end the hour that ends the ordinary day; the grid has the others too, in another shade,
   *     unless the preferences want no more than that day
   * @param defaultLength minutes given to a time without range
   * @param look how the hours are drawn
   * @param gestures what the mouse does
   */
  public record Hours(
      int start, int end, int defaultLength, CalendarHours look, CalendarGestures gestures) {
    /** Hours that look as the preferences have them by default. */
    public Hours(int start, int end, int defaultLength) {
      this(start, end, defaultLength, CalendarHours.DEFAULTS, CalendarGestures.DEFAULTS);
    }

    static Hours of(Preferences preferences) {
      AgendaPreferences agenda = preferences.agenda();
      return new Hours(
          agenda.dayStartHour(),
          agenda.dayEndHour(),
          agenda.defaultEventMinutes(),
          preferences.calendar().hours(),
          preferences.calendar().gestures());
    }

    /** The first and the last minute that the grid has. */
    HourSpan span() {
      return look.onlyWorkingDay() ? new HourSpan(start * 60, end * 60) : HourSpan.DAY;
    }

    /** Minutes between two places of what the pointer holds. */
    int step(boolean fine) {
      return fine ? gestures.fineStepMinutes() : gestures.dragStepMinutes();
    }

    /** Returns when an entry is that a double-click at a minute of a day starts. */
    When entryAt(LocalDate day, double minute) {
      Slot at = Slot.at(day, minute, step(false), span());
      if (!gestures.newEntryWithEnd()) {
        return at.when();
      }
      LocalDateTime last = day.atStartOfDay().plusMinutes(span().to());
      LocalDateTime end = at.shownEnd(defaultLength);
      return new Slot(at.start(), Optional.of(end.isAfter(last) ? last : end)).when();
    }

    /**
     * Returns where entries of a list are that come to a minute: whole, if the hours are enough.
     */
    TimeBlock blockAt(ComingEntries entries, LocalDate day, double minute, boolean fine) {
      int step = step(fine);
      TimeBlock wanted = new TimeBlock(day, Slot.at(day, minute, step, span()).when().start());
      Slot there = entries.slot(wanted);
      int start = wanted.start().orElseThrow().toMinutes();
      int beyond = there.end().isEmpty() ? 0 : there.endMinutes() - span().to();
      if (span().isWholeDay() || beyond <= 0) {
        return wanted;
      }
      int earlier = Math.max(span().from(), start - Math.ceilDiv(beyond, step) * step);
      return new TimeBlock(day, Optional.of(new ClockTime(earlier / 60, earlier % 60)));
    }
  }
}
