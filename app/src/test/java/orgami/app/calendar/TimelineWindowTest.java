package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import orgami.app.model.AgendaList;

/** Which days a timeline asks for. */
class TimelineWindowTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);
  private static final TimelinePeriod FIRST = TimelinePeriod.around(TODAY);

  private final TimelineWindow window = new TimelineWindow();

  /** Makes a model with an empty line on each of some days. */
  private static TimelineModel model(TimelinePeriod period, LocalDate... days) {
    return new TimelineModel(
        period,
        List.of(days).stream().map(day -> new TimelineDay(day, List.of())).toList(),
        AgendaList.EMPTY,
        TODAY);
  }

  private static TimelinePeriod wider(TimelinePeriod period, int before, int after) {
    return new TimelinePeriod(period.first().minusDays(before), period.last().plusDays(after));
  }

  @BeforeEach
  void showTheFirstDays() {
    assertEquals(Optional.empty(), window.near(true, true));
    assertEquals(Optional.empty(), window.push(true));
    window.show(model(FIRST, TODAY));
    assertEquals(Optional.of(FIRST), window.wanted());
  }

  @Test
  void theSideThatIsNearIsAskedForOnce() {
    assertEquals(Optional.empty(), window.near(false, false));
    TimelinePeriod wanted = wider(FIRST, 60, 0);
    assertEquals(Optional.of(wanted), window.near(true, false));
    assertEquals(Optional.of(wanted), window.wanted());
    assertEquals(Optional.empty(), window.near(true, true));
    assertEquals(Optional.empty(), window.push(true));

    // The files have changed before the answer: it is still awaited.
    window.show(model(FIRST, TODAY));
    assertEquals(Optional.of(wanted), window.wanted());
    assertEquals(Optional.empty(), window.near(true, true));

    window.show(model(wanted, wanted.first(), TODAY));
    assertEquals(Optional.of(wider(wanted, 60, 60)), window.near(true, true));
  }

  @Test
  void asManyDaysAsWantedAreAskedForAtATime() {
    window.setDays(TimelinePeriod.STEP);
    assertEquals(Optional.of(FIRST), window.wanted());

    window.setDays(10);
    // Those that are there were asked for with the other number.
    assertEquals(Optional.empty(), window.wanted());
    TimelinePeriod ten = new TimelinePeriod(TODAY.minusDays(10), TODAY.plusDays(10));
    assertEquals(ten, window.jump(TODAY));
    window.show(model(ten, TODAY));
    assertEquals(Optional.of(wider(ten, 10, 10)), window.near(true, true));
  }

  /** Else a workspace whose past is empty would be asked for the past forever. */
  @Test
  void whereThereIsNothingItStopsUntilTheUserGoesOn() {
    TimelinePeriod now = window.near(true, false).orElseThrow();
    window.show(model(now, TODAY));
    assertEquals(Optional.empty(), window.near(true, false));
    // The other side is not concerned.
    assertEquals(Optional.of(wider(now, 0, 60)), window.near(true, true));
    now = window.wanted().orElseThrow();
    window.show(model(now, TODAY, now.last()));

    List<Integer> steps = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      TimelinePeriod next = window.push(false).orElseThrow();
      assertEquals(now.last(), next.last());
      steps.add((int) (now.first().toEpochDay() - next.first().toEpochDay()));
      window.show(model(next, TODAY));
      now = next;
    }
    assertEquals(List.of(120, 240, 480, 730, 730, 730), steps);

    // Something at last.
    now = window.push(false).orElseThrow();
    window.show(model(now, now.first(), TODAY));
    assertEquals(Optional.of(wider(now, 60, 0)), window.near(true, false));
  }

  /** The first and the last day shown so far are not among those that were added. */
  @Test
  void anEndWhoseOwnDayHasEntriesBecomesQuietToo() {
    for (boolean atEnd : new boolean[] {false, true}) {
      TimelineWindow other = new TimelineWindow();
      LocalDate[] days = {FIRST.first(), TODAY, FIRST.last()};
      other.show(model(FIRST, days));
      TimelinePeriod now = other.near(!atEnd, atEnd).orElseThrow();
      assertEquals(wider(FIRST, atEnd ? 0 : 60, atEnd ? 60 : 0), now);

      other.show(model(now, days));
      assertEquals(Optional.empty(), other.near(!atEnd, atEnd), "at the end: " + atEnd);
      assertEquals(Optional.of(wider(now, atEnd ? 0 : 120, atEnd ? 120 : 0)), other.push(atEnd));
    }
  }

  /** The day next to those shown so far is a new one. */
  @Test
  void anEntryOnTheNearestNewDayKeepsAnEndAwake() {
    for (boolean atEnd : new boolean[] {false, true}) {
      TimelineWindow other = new TimelineWindow();
      other.show(model(FIRST, TODAY));
      TimelinePeriod now = other.near(!atEnd, atEnd).orElseThrow();
      other.show(
          atEnd
              ? model(now, TODAY, FIRST.last().plusDays(1))
              : model(now, FIRST.first().minusDays(1), TODAY));

      assertEquals(
          Optional.of(wider(now, atEnd ? 0 : 60, atEnd ? 60 : 0)), other.near(!atEnd, atEnd));
    }
  }

  /** A change of the files does not make it ask again, or it would grow with each of them. */
  @Test
  void theSameDaysReadAgainChangeNothing() {
    TimelinePeriod now = window.near(false, true).orElseThrow();
    window.show(model(now, TODAY));
    window.show(model(now, TODAY));

    assertEquals(Optional.of(now), window.wanted());
    assertEquals(Optional.empty(), window.near(false, true));
    assertEquals(Optional.of(wider(now, 0, 120)), window.push(true));
  }

  @Test
  void aJumpStartsAnew() {
    window.show(model(window.near(true, true).orElseThrow(), TODAY));
    LocalDate far = LocalDate.of(2031, 1, 1);
    // Also while something else is awaited.
    window.push(true);
    assertEquals(TimelinePeriod.around(far), window.jump(far));
    assertEquals(Optional.of(TimelinePeriod.around(far)), window.wanted());

    window.show(model(TimelinePeriod.around(far), far));
    assertEquals(Optional.of(wider(TimelinePeriod.around(far), 60, 60)), window.near(true, true));
  }
}
