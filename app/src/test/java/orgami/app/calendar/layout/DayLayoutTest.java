package orgami.app.calendar.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DayLayoutTest {
  private static final LocalDate DAY = LocalDate.of(2026, 3, 2);
  private static final int DAY_MINUTES = DayPart.DAY_MINUTES;
  private static final int MANY = 1000;

  @Test
  void aDayWithoutEntriesIsEmpty() {
    assertLayout("", 10);
  }

  @Test
  void entriesOfOtherDaysAreIgnored() {
    var tomorrow = TimedOccurrence.at("a", DAY.plusDays(1).atTime(9, 0));

    assertEquals(new DayLayout<>(List.of(), List.of()), layout(List.of(tomorrow), 10));
  }

  @Test
  void entriesThatTouchTakeTheFullWidth() {
    assertLayout(
        """
        a 09:00-10:00 column 0+1 of 1
        b 10:00-11:00 column 0+1 of 1
        """,
        10,
        entry("a", "09:00", "10:00"),
        entry("b", "10:00", "11:00"));
  }

  @Test
  void threeEntriesTogetherTakeAThirdEach() {
    assertLayout(
        """
        a 09:00-11:00 column 0+1 of 3
        b 09:30-11:00 column 1+1 of 3
        c 10:00-11:00 column 2+1 of 3
        """,
        10,
        entry("a", "09:00", "11:00"),
        entry("b", "09:30", "11:00"),
        entry("c", "10:00", "11:00"));
  }

  @Test
  void aLoneEntryBesideThreeWidens() {
    // a links d to the three others; d touches b and c, overlaps only a and takes the two columns
    // left free.
    assertLayout(
        """
        a 09:00-12:00 column 0+1 of 3
        b 09:00-10:00 column 1+1 of 3
        c 09:00-10:00 column 2+1 of 3
        d 10:00-13:00 column 1+2 of 3
        """,
        10,
        entry("a", "09:00", "12:00"),
        entry("b", "09:00", "10:00"),
        entry("c", "09:00", "10:00"),
        entry("d", "10:00", "13:00"));
  }

  @Test
  void anEntryDoesNotWidenOverAColumnTakenForAPartOfItsTime() {
    // e is beside d for half an hour only, which is enough to keep d in its column.
    assertLayout(
        """
        a 09:00-12:00 column 0+1 of 3
        b 09:00-10:00 column 1+1 of 3
        c 09:00-10:00 column 2+1 of 3
        d 11:00-13:00 column 1+1 of 3
        e 11:30-12:30 column 2+1 of 3
        """,
        10,
        entry("a", "09:00", "12:00"),
        entry("b", "09:00", "10:00"),
        entry("c", "09:00", "10:00"),
        entry("d", "11:00", "13:00"),
        entry("e", "11:30", "12:30"));
  }

  @Test
  void aChainNeedsTwoColumns() {
    // a and c do not overlap: they share the first column.
    assertLayout(
        """
        a 09:00-10:00 column 0+1 of 2
        b 09:30-11:00 column 1+1 of 2
        c 10:30-12:00 column 0+1 of 2
        """,
        10,
        entry("a", "09:00", "10:00"),
        entry("b", "09:30", "11:00"),
        entry("c", "10:30", "12:00"));
  }

  @Test
  void aClusterDoesNotNarrowTheNext() {
    assertLayout(
        """
        a 09:00-10:00 column 0+1 of 2
        b 09:30-10:30 column 1+1 of 2
        c 10:30-12:00 column 0+1 of 1
        """,
        10,
        entry("a", "09:00", "10:00"),
        entry("b", "09:30", "10:30"),
        entry("c", "10:30", "12:00"));
  }

  @Test
  void theLongestOfTwoThatStartTogetherComesFirst() {
    assertLayout(
        """
        b 09:00-11:00 column 0+1 of 2
        a 09:00-10:00 column 1+1 of 2
        """,
        10,
        entry("a", "09:00", "10:00"),
        entry("b", "09:00", "11:00"));
  }

  @Test
  void theCallerOrdersEntriesWithTheSameTimes() {
    var a = entry("a", "09:00", "10:00");
    var b = entry("b", "09:00", "10:00");
    var limits = new LayoutLimits(60, 30, 10);

    for (var entries : List.of(List.of(a, b), List.of(b, a))) {
      assertEquals(
          """
          a 09:00-10:00 column 0+1 of 2
          b 09:00-10:00 column 1+1 of 2
          """,
          text(DayLayout.of(entries, DAY, limits, Comparator.naturalOrder())));
      assertEquals(
          """
          b 09:00-10:00 column 0+1 of 2
          a 09:00-10:00 column 1+1 of 2
          """,
          text(DayLayout.of(entries, DAY, limits, Comparator.reverseOrder())));
    }
  }

  @Test
  void shortEntriesStandSideBySideWhenTheirRectanglesWouldCollide() {
    // Five minutes each, half an hour on screen: b would cover a, c is far enough from a.
    assertLayout(
        """
        a 09:00-09:30 column 0+1 of 2
        b 09:10-09:40 column 1+1 of 2
        c 09:30-10:00 column 0+1 of 2
        """,
        10,
        entry("a", "09:00", "09:05"),
        entry("b", "09:10", "09:15"),
        entry("c", "09:30", "09:35"));
  }

  @Test
  void aShortEntryBeforeMidnightIsMovedUp() {
    assertLayout("a 23:30-24:00 column 0+1 of 1\n", 10, entry("a", "23:55", "23:58"));
    // The default length is cut at 24:00, which leaves ten minutes.
    assertLayout(
        "a 23:30-24:00 column 0+1 of 1\n",
        10,
        TimedOccurrence.at("a", DAY.atTime(LocalTime.of(23, 50))));
  }

  @Test
  void entriesMovedUpKeepTheOrderOfTheirTimes() {
    // Both are displayed from 23:30 to 24:00.
    assertLayout(
        """
        b 23:30-24:00 column 0+1 of 2
        a 23:30-24:00 column 1+1 of 2
        """,
        10,
        entry("a", "23:55", "23:59"),
        entry("b", "23:45", "23:50"));
  }

  @Test
  void anEntryMovedUpMeetsTheOneBeforeIt() {
    assertLayout(
        """
        a 23:00-23:45 column 0+1 of 2
        b 23:30-24:00 column 1+1 of 2
        """,
        10,
        entry("a", "23:00", "23:45"),
        entry("b", "23:50", "23:55"));
  }

  @Test
  void whatFindsNoColumnIsReportedWithItsSpan() {
    // d and e overlap, so they make one span; f is hidden later, alone.
    assertLayout(
        """
        a 09:00-18:00 column 0+1 of 2
        b 09:00-12:00 column 1+1 of 2
        c 14:00-16:00 column 1+1 of 2
        hidden 10:00-11:30 [d, e]
        hidden 15:00-16:30 [f]
        """,
        2,
        entry("a", "09:00", "18:00"),
        entry("b", "09:00", "12:00"),
        entry("c", "14:00", "16:00"),
        entry("d", "10:00", "11:00"),
        entry("e", "10:30", "11:30"),
        entry("f", "15:00", "16:30"));
  }

  @Test
  void hiddenSpansThatTouchAreOne() {
    assertLayout(
        """
        a 09:00-18:00 column 0+1 of 1
        hidden 10:00-12:00 [b, c]
        """,
        1,
        entry("a", "09:00", "18:00"),
        entry("b", "10:00", "11:00"),
        entry("c", "11:00", "12:00"));
  }

  @Test
  void aSingleColumnHidesTheSecondOfTwo() {
    assertLayout(
        """
        a 09:00-10:00 column 0+1 of 1
        hidden 09:30-10:30 [b]
        """,
        1,
        entry("a", "09:00", "10:00"),
        entry("b", "09:30", "10:30"));
  }

  @Test
  void aHiddenEntryTakesNoRoomFromTheNext() {
    // c overlaps only b, which is not drawn.
    assertLayout(
        """
        a 09:00-10:00 column 0+1 of 1
        c 10:00-11:00 column 0+1 of 1
        hidden 09:30-10:30 [b]
        """,
        1,
        entry("a", "09:00", "10:00"),
        entry("b", "09:30", "10:30"),
        entry("c", "10:00", "11:00"));
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 5, MANY})
  void propertiesHoldOnRandomDays(int maxColumns) {
    Random random = new Random(42);
    for (int run = 0; run < 2000; run++) {
      var limits = new LayoutLimits(1 + random.nextInt(120), 1 + random.nextInt(90), maxColumns);
      List<TimedOccurrence<Integer>> entries = randomEntries(random);
      String about = "run " + run;

      DayLayout<Integer> layout = DayLayout.of(entries, DAY, limits, Comparator.naturalOrder());

      assertEveryEntryIsOnceSomewhere(entries, layout, limits, about);
      layout.placements().forEach(placement -> assertInside(placement, limits, about));
      assertApartAndWidened(layout.placements(), about);
      assertOverflowsAreMaximal(layout, limits, about);
      if (maxColumns == MANY) {
        assertEquals(List.of(), layout.overflows(), about);
        assertEquals(
            widest(layout.placements()),
            layout.placements().stream().mapToInt(Placement::columns).max().orElse(0),
            about);
      }

      Collections.shuffle(entries, random);
      assertEquals(layout, DayLayout.of(entries, DAY, limits, Comparator.naturalOrder()), about);
    }
  }

  @Test
  void refusesLimitsWithoutMeaning() {
    for (int length : new int[] {0, -1, 1441}) {
      assertThrows(IllegalArgumentException.class, () -> new LayoutLimits(length, 30, 1));
      assertThrows(IllegalArgumentException.class, () -> new LayoutLimits(60, length, 1));
    }
    assertThrows(IllegalArgumentException.class, () -> new LayoutLimits(60, 30, 0));
  }

  private static void assertEveryEntryIsOnceSomewhere(
      List<TimedOccurrence<Integer>> entries,
      DayLayout<Integer> layout,
      LayoutLimits limits,
      String about) {
    List<Integer> expected =
        entries.stream()
            .filter(entry -> DayPart.of(entry, DAY, limits.defaultLength()).isPresent())
            .map(TimedOccurrence::key)
            .sorted()
            .toList();
    List<Integer> found = new ArrayList<>();
    layout.placements().forEach(placement -> found.add(placement.part().key()));
    layout.overflows().forEach(overflow -> found.addAll(overflow.keys()));
    Collections.sort(found);
    assertEquals(expected, found, about);
  }

  private static void assertInside(Placement<?> placement, LayoutLimits limits, String about) {
    String message = about + ": " + placement;
    assertTrue(placement.from() >= 0 && placement.to() <= DAY_MINUTES, message);
    assertTrue(placement.to() - placement.from() >= limits.minimumLength(), message);
    assertTrue(placement.from() <= placement.part().start(), message);
    assertTrue(placement.to() >= placement.part().end(), message);
    assertTrue(placement.column() >= 0 && placement.span() >= 1, message);
    assertTrue(placement.column() + placement.span() <= placement.columns(), message);
    assertTrue(placement.columns() <= limits.maxColumns(), message);
  }

  private static void assertApartAndWidened(List<? extends Placement<?>> placements, String about) {
    for (Placement<?> one : placements) {
      int next = one.column() + one.span();
      boolean stopped = next == one.columns();
      for (Placement<?> other : placements) {
        if (one == other || one.from() >= other.to() || other.from() >= one.to()) {
          continue;
        }
        String message = about + ": " + one + " and " + other;
        assertEquals(one.columns(), other.columns(), message);
        assertTrue(
            next <= other.column() || other.column() + other.span() <= one.column(), message);
        stopped |= other.column() == next;
      }
      assertTrue(stopped, about + ": could be wider: " + one);
    }
  }

  private static void assertOverflowsAreMaximal(
      DayLayout<?> layout, LayoutLimits limits, String about) {
    int last = -1;
    for (Overflow<?> overflow : layout.overflows()) {
      String message = about + ": " + overflow;
      assertTrue(overflow.from() > last, message);
      assertTrue(overflow.to() <= DAY_MINUTES, message);
      assertTrue(overflow.to() - overflow.from() >= limits.minimumLength(), message);
      last = overflow.to();
      // Something is hidden there only because every column is taken when it starts.
      assertEquals(limits.maxColumns(), displayedAt(layout.placements(), overflow.from()), message);
    }
  }

  /** Largest number of rectangles displayed at the same minute. */
  private static int widest(List<? extends Placement<?>> placements) {
    return IntStream.range(0, DAY_MINUTES).map(m -> displayedAt(placements, m)).max().orElse(0);
  }

  private static int displayedAt(List<? extends Placement<?>> placements, int minute) {
    return (int) placements.stream().filter(p -> p.from() <= minute && minute < p.to()).count();
  }

  /** Entries around the day. Rounded times make many ties and many entries that touch. */
  private static List<TimedOccurrence<Integer>> randomEntries(Random random) {
    int step = random.nextBoolean() ? 1 : 30;
    int count = random.nextInt(30);
    List<TimedOccurrence<Integer>> entries = new ArrayList<>();
    for (int key = 0; key < count; key++) {
      int minutes = random.nextInt(-DAY_MINUTES / 4, DAY_MINUTES * 5 / 4) / step * step;
      LocalDateTime start = DAY.atStartOfDay().plusMinutes(minutes);
      int length = random.nextInt(random.nextInt(8) == 0 ? 3 * DAY_MINUTES : 180) / step * step;
      entries.add(
          switch (random.nextInt(8)) {
            case 0, 1 -> TimedOccurrence.at(key, start);
            case 2 -> TimedOccurrence.between(key, start, start.minusMinutes(length));
            default -> TimedOccurrence.between(key, start, start.plusMinutes(length));
          });
    }
    return entries;
  }

  private static TimedOccurrence<String> entry(String key, String start, String end) {
    return TimedOccurrence.between(
        key, DAY.atTime(LocalTime.parse(start)), DAY.atTime(LocalTime.parse(end)));
  }

  private static DayLayout<String> layout(List<TimedOccurrence<String>> entries, int maxColumns) {
    return DayLayout.of(
        entries, DAY, new LayoutLimits(60, 30, maxColumns), Comparator.naturalOrder());
  }

  /** Compares a layout with a default length of an hour and a minimum of half an hour. */
  @SafeVarargs
  private static void assertLayout(
      String expected, int maxColumns, TimedOccurrence<String>... entries) {
    List<TimedOccurrence<String>> list = new ArrayList<>();
    for (TimedOccurrence<String> entry : entries) {
      list.add(entry);
    }
    assertEquals(expected, text(layout(list, maxColumns)));
  }

  private static String text(DayLayout<?> layout) {
    StringBuilder text = new StringBuilder();
    for (Placement<?> p : layout.placements()) {
      text.append(p.part().key()).append(' ').append(times(p.from(), p.to()));
      text.append(" column ").append(p.column()).append('+').append(p.span());
      text.append(" of ").append(p.columns()).append('\n');
    }
    for (Overflow<?> overflow : layout.overflows()) {
      text.append("hidden ").append(times(overflow.from(), overflow.to()));
      text.append(' ').append(overflow.keys()).append('\n');
    }
    return text.toString();
  }

  private static String times(int from, int to) {
    return "%02d:%02d-%02d:%02d".formatted(from / 60, from % 60, to / 60, to % 60);
  }
}
