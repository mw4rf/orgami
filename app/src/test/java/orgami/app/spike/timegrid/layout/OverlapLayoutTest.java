package orgami.app.spike.timegrid.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OverlapLayoutTest {
  private static final int MINIMUM = 15;

  @Test
  void noEntryGivesNoSlot() {
    assertEquals(List.of(), OverlapLayout.place(List.of(), MINIMUM));
  }

  @Test
  void entriesThatTouchShareTheFullWidth() {
    assertPlaces("0/1 0/1", entry(1, 540, 600), entry(2, 600, 660));
  }

  @Test
  void overlappingEntriesStandSideBySide() {
    assertPlaces("0/2 1/2", entry(1, 540, 600), entry(2, 599, 660));
  }

  @Test
  void identicalIntervalsAreOrderedByIdentifier() {
    assertPlaces("0/3 1/3 2/3", entry(1, 540, 600), entry(2, 540, 600), entry(3, 540, 600));
  }

  @Test
  void longestOfTwoSimultaneousStartsComesFirst() {
    assertPlaces("1/2 0/2", entry(1, 540, 600), entry(2, 540, 720));
  }

  @Test
  void aChainNeedsOnlyTwoColumns() {
    // Each entry overlaps its neighbours only, over the whole day.
    TimedEntry[] chain =
        IntStream.range(0, 47)
            .mapToObj(i -> entry(i, 30 * i, 30 * i + 45))
            .toArray(TimedEntry[]::new);

    List<Slot> slots = OverlapLayout.place(List.of(chain), MINIMUM);

    for (Slot slot : slots) {
      assertEquals(slot.entry().id() % 2, slot.column());
      assertEquals(2, slot.columns());
    }
  }

  @Test
  void aFreedColumnIsUsedAgain() {
    assertPlaces("0/2 1/2 1/2", entry(1, 540, 720), entry(2, 550, 600), entry(3, 610, 660));
  }

  @Test
  void aGroupDoesNotWidenTheNext() {
    assertPlaces("0/2 1/2 0/1", entry(1, 540, 600), entry(2, 550, 610), entry(3, 610, 660));
  }

  @Test
  void shortEntriesAreSeparatedWhenTheirDisplayOverlaps() {
    // Neither the zero-length entry nor the five minutes overlap in time.
    assertPlaces("0/2 1/2", entry(1, 540, 540), entry(2, 545, 550));
  }

  @Test
  void displayedExtentStaysInTheDay() {
    Slot zeroAtMidnight = place(entry(1, 1440, 1440));
    assertEquals(1425, zeroAtMidnight.from());
    assertEquals(1440, zeroAtMidnight.to());

    Slot shortBeforeMidnight = place(entry(1, 1435, 1440));
    assertEquals(1425, shortBeforeMidnight.from());
    assertEquals(1440, shortBeforeMidnight.to());

    Slot longToMidnight = place(entry(1, 1380, 1440));
    assertEquals(1380, longToMidnight.from());
    assertEquals(1440, longToMidnight.to());

    Slot zeroAtStart = place(entry(1, 0, 0));
    assertEquals(0, zeroAtStart.from());
    assertEquals(15, zeroAtStart.to());
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 15, 60, 1440})
  void propertiesHoldOnRandomDays(int minimum) {
    Random random = new Random(42);
    for (int run = 0; run < 200; run++) {
      List<TimedEntry> entries = randomDay(random);

      List<Slot> slots = OverlapLayout.place(entries, minimum);

      assertEquals(entries.size(), slots.size());
      assertEquals(new HashSet<>(entries), new HashSet<>(slots.stream().map(Slot::entry).toList()));
      for (Slot slot : slots) {
        assertTrue(slot.column() >= 0 && slot.column() < slot.columns(), slot::toString);
        assertTrue(slot.from() >= 0 && slot.to() <= 1440, slot::toString);
        assertTrue(slot.to() - slot.from() >= minimum, slot::toString);
        assertTrue(slot.from() <= slot.entry().start(), slot::toString);
        assertTrue(slot.to() >= slot.entry().end(), slot::toString);
      }
      for (int i = 0; i < slots.size(); i++) {
        for (int j = i + 1; j < slots.size(); j++) {
          assertApart(slots.get(i), slots.get(j));
        }
      }
      assertEquals(widest(slots), slots.stream().mapToInt(Slot::columns).max().orElse(0));

      Collections.shuffle(entries, random);
      assertEquals(slots, OverlapLayout.place(entries, minimum));
    }
  }

  @Test
  void refusesAMinimumOutsideTheDay() {
    assertThrows(IllegalArgumentException.class, () -> OverlapLayout.place(List.of(), 0));
    assertThrows(IllegalArgumentException.class, () -> OverlapLayout.place(List.of(), 1441));
  }

  @Test
  void refusesAnEntryOutsideItsDay() {
    assertThrows(IllegalArgumentException.class, () -> entry(1, -1, 10));
    assertThrows(IllegalArgumentException.class, () -> entry(1, 20, 10));
    assertThrows(IllegalArgumentException.class, () -> entry(1, 1400, 1441));
  }

  private static void assertApart(Slot a, Slot b) {
    if (a.from() < b.to() && b.from() < a.to()) {
      assertTrue(a.column() != b.column(), () -> a + " and " + b);
      assertEquals(a.columns(), b.columns(), () -> a + " and " + b);
    }
  }

  /** Largest number of entries displayed at the same minute. */
  private static int widest(List<Slot> slots) {
    int[] displayed = new int[1440];
    slots.forEach(
        slot -> IntStream.range(slot.from(), slot.to()).forEach(minute -> displayed[minute]++));
    return IntStream.of(displayed).max().orElse(0);
  }

  private static List<TimedEntry> randomDay(Random random) {
    List<TimedEntry> entries = new ArrayList<>();
    int count = random.nextInt(40);
    for (int id = 0; id < count; id++) {
      int start = random.nextInt(1441);
      entries.add(entry(id, start, Math.min(1440, start + random.nextInt(180))));
    }
    return entries;
  }

  private static Slot place(TimedEntry entry) {
    return OverlapLayout.place(List.of(entry), MINIMUM).getFirst();
  }

  /** Compares {@code column/columns} of each entry, in the order of the arguments. */
  private static void assertPlaces(String expected, TimedEntry... entries) {
    List<Slot> slots = OverlapLayout.place(List.of(entries), MINIMUM);
    List<String> places = new ArrayList<>();
    for (TimedEntry entry : entries) {
      Slot slot = slots.stream().filter(s -> s.entry().equals(entry)).findFirst().orElseThrow();
      places.add(slot.column() + "/" + slot.columns());
    }
    assertEquals(expected, String.join(" ", places));
  }

  private static TimedEntry entry(int id, int start, int end) {
    return new TimedEntry(id, "Entry " + id, 0, 0, start, end);
  }
}
