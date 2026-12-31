package orgami.app.calendar;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import orgami.app.model.AgendaList;
import orgami.engine.preferences.CalendarGestures;

/**
 * What a timeline shows. Immutable, and made in the background by a {@link TimelineRequest}.
 *
 * @param period the days that were asked for
 * @param days those that have an entry, and today, in order
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param today the day that is marked as such
 * @param gestures what the mouse does
 */
public record TimelineModel(
    TimelinePeriod period,
    List<TimelineDay> days,
    AgendaList rows,
    LocalDate today,
    CalendarGestures gestures) {
  /** What is shown before the first model is there. */
  public static final TimelineModel EMPTY =
      new TimelineModel(
          new TimelinePeriod(LocalDate.EPOCH, LocalDate.EPOCH),
          List.of(),
          AgendaList.EMPTY,
          LocalDate.EPOCH);

  public TimelineModel {
    days = List.copyOf(days);
  }

  /** Days where the mouse does what the preferences have by default. */
  public TimelineModel(
      TimelinePeriod period, List<TimelineDay> days, AgendaList rows, LocalDate today) {
    this(period, days, rows, today, CalendarGestures.DEFAULTS);
  }

  /** Returns the place of the first day that is not before a day: the number of days if none is. */
  int from(LocalDate day) {
    int low = 0;
    int high = days.size();
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (days.get(middle).date().isBefore(day)) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return low;
  }

  /** Returns the place of a day, or -1 if it is left out. */
  int indexOf(LocalDate day) {
    int index = from(day);
    return index < days.size() && days.get(index).date().equals(day) ? index : -1;
  }

  /** Returns the day itself, else the next one shown, else the last one; nothing without a day. */
  Optional<LocalDate> nearest(LocalDate day) {
    return days.isEmpty()
        ? Optional.empty()
        : Optional.of(days.get(Math.min(from(day), days.size() - 1)).date());
  }

  /** Finds on a day the item that is there for the same reason as one of another model. */
  Optional<GridItem> sameOn(LocalDate day, GridItem before, Predicate<GridItem> same) {
    int index = indexOf(day);
    if (index < 0) {
      return Optional.empty();
    }
    return days.get(index).items().stream()
        .filter(same)
        .min(Comparator.comparingInt(difference(before)));
  }

  private static ToIntFunction<GridItem> difference(GridItem before) {
    return item ->
        item.event().isPresent() || before.event().isPresent()
            ? 0
            : (item.hasKindOf(before) ? 0 : 2)
                + (CalendarItems.timeOfDay(item.reason())
                        .equals(CalendarItems.timeOfDay(before.reason()))
                    ? 0
                    : 1);
  }

  /** Finds the item that a condition accepts on the day that is the nearest to another one. */
  Optional<GridCursor> find(Predicate<GridItem> same, LocalDate day) {
    return days.stream()
        .sorted(
            Comparator.comparingLong(shown -> Math.abs(ChronoUnit.DAYS.between(day, shown.date()))))
        .flatMap(shown -> on(shown, same).stream())
        .findFirst();
  }

  /** Finds the first item that a condition accepts, from today on, else the last one before. */
  Optional<GridCursor> find(Predicate<GridItem> condition) {
    int now = from(today);
    return days.subList(now, days.size()).stream()
        .flatMap(day -> on(day, condition).stream())
        .findFirst()
        .or(() ->
            days.subList(0, now).reversed().stream()
                .flatMap(day -> on(day, condition).stream())
                .findFirst());
  }

  private static Optional<GridCursor> on(TimelineDay day, Predicate<GridItem> condition) {
    return day.items().stream()
        .filter(condition)
        .findFirst()
        .map(item -> GridCursor.on(day.date(), item));
  }
}
