package orgami.app.calendar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.app.calendar.layout.DayLayout;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.HourSpan;
import orgami.app.calendar.layout.LayoutLimits;
import orgami.app.calendar.layout.Overflow;
import orgami.app.calendar.layout.Placement;

/**
 * What of a day has a place of its own at a given size, what is behind a "+N", and the order in
 * which the keyboard goes through both. Pure computation.
 *
 * @param earlier what is over before the hours that are shown
 * @param later what begins after them
 * @param stops from the top: the lanes, then the grid by time
 */
record DayArrangement(
    DayLayout<GridItem> timed,
    Lane allDay,
    Lane deadlines,
    List<GridItem> earlier,
    List<GridItem> later,
    List<Stop> stops) {
  /** The part of the grid in which something is, from the top. */
  enum Place {
    ALL_DAY,
    DEADLINES,
    /** The number of what is before the hours that are shown. */
    EARLIER,
    HOURS,
    /** The number of what is after them. */
    LATER
  }

  /** The lines of a lane; if something is hidden, "+N" takes the last one. */
  record Lane(List<GridItem> shown, List<GridItem> hidden) {
    static Lane of(List<GridItem> items, int lines) {
      int room = items.size() <= lines ? items.size() : lines - 1;
      return new Lane(items.subList(0, room), items.subList(room, items.size()));
    }

    int lines() {
      return shown.size() + (hidden.isEmpty() ? 0 : 1);
    }
  }

  /**
   * A chip or a "+N".
   *
   * @param at the line in a lane, or the minute at which it starts
   * @param to the minute at which it ends; {@code at} in a lane
   * @param items the one of a chip, or those behind the "+N"
   */
  record Stop(Place place, int at, int to, List<GridItem> items, boolean more) {
    GridItem first() {
      return items.getFirst();
    }
  }

  static DayArrangement of(GridDay day, LayoutLimits limits, int laneLines) {
    DayLayout<GridItem> timed =
        DayLayout.of(day.timed(), day.date(), limits, Comparator.comparingInt(GridItem::rank));
    Lane allDay = Lane.of(day.allDay(), laneLines);
    Lane deadlines = Lane.of(day.deadlines(), laneLines);
    List<Stop> stops = new ArrayList<>();
    addLane(Place.ALL_DAY, allDay, stops);
    addLane(Place.DEADLINES, deadlines, stops);
    return arranged(day, limits, timed, allDay, deadlines, stops);
  }

  /**
   * The same with the deadlines after the whole days in one lane, which is {@link #allDay}; that of
   * the deadlines is empty. A stop of the lane says of what kind its first item is.
   */
  static DayArrangement inOneLane(GridDay day, LayoutLimits limits, int laneLines) {
    DayLayout<GridItem> timed =
        DayLayout.of(day.timed(), day.date(), limits, Comparator.comparingInt(GridItem::rank));
    int wholeDays = day.allDay().size();
    Lane lane =
        Lane.of(Stream.concat(day.allDay().stream(), day.deadlines().stream()).toList(), laneLines);
    List<Stop> stops = new ArrayList<>();
    for (int line = 0; line < lane.lines(); line++) {
      boolean more = line == lane.shown().size();
      stops.add(
          new Stop(
              line < wholeDays ? Place.ALL_DAY : Place.DEADLINES,
              line,
              line,
              more ? lane.hidden() : List.of(lane.shown().get(line)),
              more));
    }
    return arranged(day, limits, timed, lane, Lane.of(List.of(), laneLines), stops);
  }

  /**
   * @param stops those of the lanes
   */
  private static DayArrangement arranged(
      GridDay day,
      LayoutLimits limits,
      DayLayout<GridItem> timed,
      Lane allDay,
      Lane deadlines,
      List<Stop> stops) {
    HourSpan hours = limits.hours();
    List<GridItem> earlier = outside(day, limits, hours::isAfter);
    List<GridItem> later = outside(day, limits, hours::isBefore);
    addOutside(Place.EARLIER, hours.from(), earlier, stops);
    addHours(timed, stops);
    addOutside(Place.LATER, hours.to(), later, stops);
    return new DayArrangement(timed, allDay, deadlines, earlier, later, List.copyOf(stops));
  }

  /** Returns what has no place in the hours, by time. */
  private static List<GridItem> outside(
      GridDay day, LayoutLimits limits, Predicate<DayPart<GridItem>> condition) {
    return day.timed().stream()
        .flatMap(item -> DayPart.of(item, day.date(), limits.defaultLength()).stream())
        .filter(condition)
        .sorted(
            Comparator.<DayPart<GridItem>>comparingInt(DayPart::start)
                .thenComparingInt(part -> part.key().rank()))
        .map(DayPart::key)
        .toList();
  }

  private static void addOutside(Place place, int at, List<GridItem> items, List<Stop> stops) {
    if (!items.isEmpty()) {
      stops.add(new Stop(place, at, at, items, true));
    }
  }

  private static void addHours(DayLayout<GridItem> timed, List<Stop> stops) {
    List<Stop> hours = new ArrayList<>();
    for (Placement<GridItem> placed : timed.placements()) {
      hours.add(
          new Stop(Place.HOURS, placed.from(), placed.to(), List.of(placed.part().key()), false));
    }
    for (Overflow<GridItem> overflow : timed.overflows()) {
      hours.add(new Stop(Place.HOURS, overflow.from(), overflow.to(), overflow.keys(), true));
    }
    hours.sort(Comparator.comparingInt(Stop::at));
    stops.addAll(hours);
  }

  private static void addLane(Place place, Lane lane, List<Stop> stops) {
    for (int i = 0; i < lane.shown().size(); i++) {
      stops.add(new Stop(place, i, i, List.of(lane.shown().get(i)), false));
    }
    if (!lane.hidden().isEmpty()) {
      int line = lane.shown().size();
      stops.add(new Stop(place, line, line, lane.hidden(), true));
    }
  }

  /** Returns the chip of an item, or the "+N" that hides it. */
  Optional<Stop> stopOf(GridItem item) {
    return stops.stream().filter(stop -> stop.items().contains(item)).findFirst();
  }

  /** Returns what is at the height of a stop of another day: in the same part first. */
  Optional<Stop> beside(Stop other) {
    return stops.stream()
        .min(
            Comparator.<Stop>comparingInt(
                    stop -> Math.abs(stop.place().ordinal() - other.place().ordinal()))
                .thenComparingInt(stop -> Math.abs(stop.at() - other.at())));
  }
}
