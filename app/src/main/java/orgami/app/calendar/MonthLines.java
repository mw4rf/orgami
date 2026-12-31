package orgami.app.calendar;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import orgami.app.calendar.DayArrangement.Lane;
import orgami.engine.agenda.RangePart;

/**
 * What each day of a month has on its lines, and the bars that go over several days. Pure
 * computation.
 *
 * @param days in the order of the month
 * @param bars none if every day is by itself; one that goes on in the next week is another one
 *     there
 */
record MonthLines(List<Day> days, List<Bar> bars) {
  /**
   * An entry on a line of a day.
   *
   * @param joined whether a bar over the days draws it
   */
  record Shown(GridItem item, int line, boolean joined) {}

  /**
   * The lines of a day.
   *
   * @param shown from the top; a line may be left out between two bars
   * @param hidden what "+N" stands for
   * @param moreLine the line of "+N"
   * @param beside whether "+N" is beside the entry of that line, and not alone on it
   */
  record Day(List<Shown> shown, List<GridItem> hidden, int moreLine, boolean beside) {
    static final Day EMPTY = new Day(List.of(), List.of(), 0, false);
  }

  /**
   * An entry over some days of a week.
   *
   * @param first the index of a day of the month
   * @param last included
   * @param items the entry on each of these days that has a column
   * @param before whether it began before the first of these days
   * @param after whether it goes on after the last one
   * @param shortened whether "+N" is beside it on its last day
   */
  record Bar(
      int first,
      int last,
      int line,
      List<GridItem> items,
      boolean before,
      boolean after,
      boolean shortened) {
    private Bar at(int newFirst, int newLast) {
      return new Bar(newFirst, newLast, line, items, before, after, shortened);
    }
  }

  /** An entry of several days in a week, before it is known whether there is room for it. */
  private static final class Span {
    final int first;
    final List<GridItem> items = new ArrayList<>();
    int line;

    Span(int first) {
      this.first = first;
    }

    int last() {
      return first + items.size() - 1;
    }

    boolean isOn(int day) {
      return first <= day && day <= last();
    }

    GridItem on(int day) {
      return items.get(day - first);
    }
  }

  static final MonthLines NONE = new MonthLines(List.of(), List.of());

  /**
   * Every day by itself: an entry of several days is on a line of each.
   *
   * @param lines for a day, 1 or more
   */
  static MonthLines separate(List<MonthDay> days, int lines) {
    List<Day> all = new ArrayList<>();
    for (MonthDay day : days) {
      Lane lane = Lane.of(day.items(), lines);
      List<Shown> shown = new ArrayList<>();
      for (GridItem item : lane.shown()) {
        shown.add(new Shown(item, shown.size(), false));
      }
      all.add(new Day(shown, lane.hidden(), shown.size(), false));
    }
    return new MonthLines(all, List.of());
  }

  /** Does the same as the other one for weeks with all their days. */
  static MonthLines joined(List<MonthDay> days, int lines, boolean beside) {
    return joined(days, lines, beside, Set.of());
  }

  /**
   * An entry of several days is one bar in each week, on the same line of all its days and above
   * the entries of one day. If there is no room for it on one of them, it is behind "+N" on all.
   *
   * @param lines for a day, 1 or more
   * @param beside whether a day with one line has room for an entry with "+N" beside it
   * @param without the columns that are left out, from 0 to 6, not all of them: a bar goes on over
   *     them, as they have no width
   */
  static MonthLines joined(List<MonthDay> days, int lines, boolean beside, Set<Integer> without) {
    // The rest knows only the days that have a column.
    int[] places =
        IntStream.range(0, days.size()).filter(day -> !without.contains(day % 7)).toArray();
    List<MonthDay> there = IntStream.of(places).mapToObj(days::get).toList();
    int columns = 7 - without.size();
    List<Day> all = new ArrayList<>();
    List<Bar> bars = new ArrayList<>();
    for (int day = 0; day < there.size(); day += columns) {
      List<MonthDay> week = there.subList(day, day + columns);
      List<Span> spans = spans(week);
      List<Bar> found = new ArrayList<>();
      if (lines == 1) {
        addOneLine(week, spans, beside, all, found);
      } else {
        addLines(week, spans, lines, all, found);
      }
      for (Bar bar : found) {
        bars.add(bar.at(places[day + bar.first()], places[day + bar.last()]));
      }
    }
    List<Day> placed = new ArrayList<>(Collections.nCopies(days.size(), Day.EMPTY));
    for (int i = 0; i < places.length; i++) {
      placed.set(places[i], all.get(i));
    }
    return new MonthLines(placed, bars);
  }

  /** Returns the day of an entry of several days that an item is about; nothing for one day. */
  private static Optional<RangePart> part(GridItem item) {
    return item.event().isEmpty()
        ? item.reason().part()
        : item.event()
            .map(event -> {
              LocalDate first = event.firstDay();
              int number = (int) ChronoUnit.DAYS.between(first, item.day()) + 1;
              return new RangePart(
                  number, (int) ChronoUnit.DAYS.between(first, event.lastDay()) + 1);
            })
            .filter(part -> part.days() > 1);
  }

  private static boolean isSame(GridItem one, GridItem other) {
    return one.event().isPresent() || other.event().isPresent()
        ? one.rank() == other.rank()
        : one.reason().entry() == other.reason().entry()
            && one.reason().span().equals(other.reason().span());
  }

  /** Finds the entries of several days of a week and gives them lines, the longest first. */
  private static List<Span> spans(List<MonthDay> days) {
    List<Span> spans = new ArrayList<>();
    for (int day = 0; day < days.size(); day++) {
      for (GridItem item : days.get(day).items()) {
        if (part(item).isEmpty()) {
          continue;
        }
        int before = day - 1;
        Span span =
            spans.stream()
                .filter(one -> one.last() == before && isSame(one.items.getLast(), item))
                .findFirst()
                .orElse(null);
        if (span == null) {
          span = new Span(day);
          spans.add(span);
        }
        span.items.add(item);
      }
    }
    spans.sort(
        Comparator.<Span>comparingInt(span -> span.first)
            .thenComparing(Comparator.<Span>comparingInt(Span::last).reversed()));
    // The last day that is taken on each line.
    List<Integer> taken = new ArrayList<>();
    for (Span span : spans) {
      while (span.line < taken.size() && taken.get(span.line) >= span.first) {
        span.line++;
      }
      if (span.line == taken.size()) {
        taken.add(span.last());
      } else {
        taken.set(span.line, span.last());
      }
    }
    spans.sort(Comparator.comparingInt(span -> span.line));
    return spans;
  }

  private static List<GridItem> single(MonthDay day) {
    return day.items().stream().filter(item -> part(item).isEmpty()).toList();
  }

  private static void addLines(
      List<MonthDay> days, List<Span> spans, int lines, List<Day> all, List<Bar> bars) {
    List<Span> drawn = spans.stream().filter(span -> hasRoom(span, days, spans, lines)).toList();
    drawn.forEach(span -> bars.add(bar(span, span.first, span.last(), span.line, false)));
    for (int i = 0; i < days.size(); i++) {
      int day = i;
      List<Shown> shown = new ArrayList<>();
      int line = 0;
      for (Span span : drawn) {
        if (span.isOn(day)) {
          shown.add(new Shown(span.on(day), span.line, true));
          line = span.line + 1;
        }
      }
      List<GridItem> singles = single(days.get(day));
      boolean allFit =
          spans.stream().noneMatch(span -> span.isOn(day) && !drawn.contains(span))
              && line + singles.size() <= lines;
      for (GridItem item : singles) {
        if (line < (allFit ? lines : lines - 1)) {
          shown.add(new Shown(item, line++, false));
        }
      }
      all.add(new Day(shown, rest(days.get(day), shown), lines - 1, false));
    }
  }

  /** The last line is that of "+N" on the days that need one. */
  private static boolean hasRoom(Span span, List<MonthDay> days, List<Span> spans, int lines) {
    if (span.line < lines - 1) {
      return true;
    }
    for (int i = span.first; i <= span.last(); i++) {
      int day = i;
      if (!single(days.get(day)).isEmpty()
          || spans.stream().anyMatch(other -> other.isOn(day) && other.line >= lines)) {
        return false;
      }
    }
    return true;
  }

  /** Each day has its first entry, and a bar ends where "+N" is beside it. */
  private static void addOneLine(
      List<MonthDay> days, List<Span> spans, boolean beside, List<Day> all, List<Bar> bars) {
    Span open = null;
    int from = 0;
    for (int i = 0; i < days.size(); i++) {
      int day = i;
      MonthDay of = days.get(day);
      boolean several = of.items().size() > 1;
      Span span =
          several && !beside
              ? null
              : spans.stream().filter(one -> one.isOn(day)).findFirst().orElse(null);
      if (open != null && open != span) {
        bars.add(bar(open, from, day - 1, 0, false));
      }
      if (span != open) {
        from = day;
      }
      open = span;
      List<Shown> shown = new ArrayList<>();
      if (span != null) {
        shown.add(new Shown(span.on(day), 0, true));
      } else if (!of.items().isEmpty() && !(several && !beside)) {
        shown.add(new Shown(of.items().getFirst(), 0, false));
      }
      all.add(new Day(shown, rest(of, shown), 0, several && beside));
      if (open != null && several) {
        bars.add(bar(open, from, day, 0, true));
        open = null;
      }
    }
    if (open != null) {
      bars.add(bar(open, from, days.size() - 1, 0, false));
    }
  }

  private static List<GridItem> rest(MonthDay day, List<Shown> shown) {
    return day.items().stream()
        .filter(item -> shown.stream().noneMatch(one -> one.item() == item))
        .toList();
  }

  private static Bar bar(Span span, int first, int last, int line, boolean shortened) {
    RangePart start = part(span.on(first)).orElseThrow();
    RangePart end = part(span.on(last)).orElseThrow();
    return new Bar(
        first,
        last,
        line,
        List.copyOf(span.items.subList(first - span.first, last - span.first + 1)),
        start.day() > 1,
        end.day() < end.days(),
        shortened);
  }
}
