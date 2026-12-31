package orgami.app.calendar.layout;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Where the timed occurrences of one day are drawn.
 *
 * <p>Each occurrence that touches the day is either in one placement or in one overflow. Two
 * placements whose displayed times overlap never share a column.
 *
 * <p>Everything is decided on displayed times: the part of the occurrence on that day, lengthened
 * to the minimum. The occurrences are taken by displayed start, then the longest first, and each
 * goes to the first free column, or is hidden if there is none. Then each one widens to the right
 * over the columns that are free during its whole displayed time.
 *
 * @param placements the rectangles, by displayed start
 * @param overflows what is hidden, by time; two of them neither overlap nor touch
 */
public record DayLayout<K>(List<Placement<K>> placements, List<Overflow<K>> overflows) {
  /** Copies the lists. */
  public DayLayout {
    placements = List.copyOf(placements);
    overflows = List.copyOf(overflows);
  }

  /**
   * Lays out a day. The result does not depend on the order of {@code occurrences}.
   *
   * @param occurrences those of the day; the others are ignored
   * @param tieBreaker the order of occurrences that have the same times. It must tell any two of
   *     them apart, for example by their rank in the agenda: those that it finds equal keep the
   *     order in which they came
   */
  public static <K> DayLayout<K> of(
      Collection<TimedOccurrence<K>> occurrences,
      LocalDate day,
      LayoutLimits limits,
      Comparator<? super K> tieBreaker) {
    Comparator<Displayed<K>> order =
        Comparator.<Displayed<K>>comparingInt(Displayed::from)
            .thenComparing(Comparator.<Displayed<K>>comparingInt(Displayed::to).reversed())
            // The minimum length may give the same displayed times to different ones.
            .thenComparingInt(item -> item.part().start())
            .thenComparing(
                Comparator.<Displayed<K>>comparingInt(item -> item.part().end()).reversed())
            .thenComparing(item -> item.part().key(), tieBreaker);
    List<Displayed<K>> ordered =
        occurrences.stream()
            .map(occurrence -> DayPart.of(occurrence, day, limits.defaultLength()))
            .flatMap(Optional::stream)
            .filter(part -> !limits.hours().isAfter(part) && !limits.hours().isBefore(part))
            .map(part -> Displayed.of(part, limits))
            .sorted(order)
            .toList();

    List<Placement<K>> placements = new ArrayList<>();
    List<Displayed<K>> hidden = new ArrayList<>();
    // The current cluster: its items, the column of each, and the end of the last item by column.
    List<Displayed<K>> cluster = new ArrayList<>();
    List<Integer> columnOf = new ArrayList<>();
    List<Integer> columnEnds = new ArrayList<>();
    for (Displayed<K> item : ordered) {
      if (columnEnds.stream().allMatch(end -> end <= item.from())) {
        close(cluster, columnOf, columnEnds.size(), placements);
        cluster.clear();
        columnOf.clear();
        columnEnds.clear();
      }
      int column = 0;
      while (column < columnEnds.size() && columnEnds.get(column) > item.from()) {
        column++;
      }
      if (column == limits.maxColumns()) {
        hidden.add(item);
        continue;
      }
      if (column == columnEnds.size()) {
        columnEnds.add(item.to());
      } else {
        columnEnds.set(column, item.to());
      }
      cluster.add(item);
      columnOf.add(column);
    }
    close(cluster, columnOf, columnEnds.size(), placements);
    return new DayLayout<>(placements, overflowsOf(hidden));
  }

  /** Widens the items of a finished cluster and adds them to the placements. */
  private static <K> void close(
      List<Displayed<K>> cluster,
      List<Integer> columnOf,
      int columns,
      List<Placement<K>> placements) {
    for (int i = 0; i < cluster.size(); i++) {
      Displayed<K> item = cluster.get(i);
      int column = columnOf.get(i);
      int limit = columns;
      for (int j = 0; j < cluster.size(); j++) {
        if (columnOf.get(j) > column && item.overlaps(cluster.get(j))) {
          limit = Math.min(limit, columnOf.get(j));
        }
      }
      placements.add(
          new Placement<>(item.part(), item.from(), item.to(), column, limit - column, columns));
    }
  }

  /** Joins the hidden items, ordered by start, whose displayed times overlap or touch. */
  private static <K> List<Overflow<K>> overflowsOf(List<Displayed<K>> hidden) {
    List<Overflow<K>> overflows = new ArrayList<>();
    List<K> keys = new ArrayList<>();
    int from = 0;
    int to = 0;
    for (Displayed<K> item : hidden) {
      if (!keys.isEmpty() && item.from() > to) {
        overflows.add(new Overflow<>(from, to, keys));
        keys.clear();
      }
      if (keys.isEmpty()) {
        from = item.from();
        to = item.to();
      }
      to = Math.max(to, item.to());
      keys.add(item.part().key());
    }
    if (!keys.isEmpty()) {
      overflows.add(new Overflow<>(from, to, keys));
    }
    return overflows;
  }

  /** A part with its displayed times. */
  private record Displayed<K>(DayPart<K> part, int from, int to) {
    static <K> Displayed<K> of(DayPart<K> part, LayoutLimits limits) {
      HourSpan hours = limits.hours();
      int minimum = limits.minimumLength();
      // Close to the last hour there is no room below, so the part is moved up.
      int from = Math.min(Math.max(part.start(), hours.from()), hours.to() - minimum);
      return new Displayed<>(
          part, from, Math.max(Math.min(part.end(), hours.to()), from + minimum));
    }

    /** Times that only touch do not overlap. */
    boolean overlaps(Displayed<K> other) {
      return from < other.to && other.from < to;
    }
  }
}
