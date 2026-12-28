package orgami.app.spike.timegrid.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeekModelTest {
  private final TimedEntry first = new TimedEntry(1, "Entry 1", 0, 0, 540, 600);
  private final TimedEntry second = new TimedEntry(2, "Entry 2", 0, 0, 570, 630);
  private final TimedEntry other = new TimedEntry(3, "Entry 3", 0, 1, 540, 600);
  private final WeekModel model = new WeekModel(7, List.of(first, second, other), 15);

  @Test
  void movingAnEntryLaysOutBothDays() {
    assertEquals(2, model.slot(1).columns());

    model.replace(second.at(1, 570, 630));

    assertEquals(1, model.slot(1).columns());
    assertEquals(2, model.slot(2).columns());
    assertEquals(2, model.slot(3).columns());
    assertEquals(1, model.slot(2).entry().day());
  }

  @Test
  void aPreviewKeepsTheColumnAndChangesNothing() {
    Slot preview = model.preview(second.at(4, 0, 0));

    assertEquals(new Slot(second.at(4, 0, 0), 0, 15, 1, 2), preview);
    assertEquals(second, model.slot(2).entry());
  }

  @Test
  void entriesBetweenTwoTimes() {
    assertEquals(List.of(1, 2, 3), between(0, 1440));
    assertEquals(List.of(2), between(600, 700));
    assertEquals(List.of(1, 3), between(500, 570));
    assertEquals(List.of(), between(630, 1440));
  }

  @Test
  void refusesUnknownAndRepeatedIdentifiers() {
    assertThrows(IllegalArgumentException.class, () -> model.slot(9));
    assertThrows(
        IllegalArgumentException.class,
        () -> new WeekModel(7, List.of(first, first.at(2, 0, 10)), 15));
  }

  @Test
  void sampleIsTheSameAtEveryRun() {
    List<TimedEntry> sample = SampleWeek.entries(500, 7);

    assertEquals(500, sample.size());
    assertEquals(sample, SampleWeek.entries(500, 7));
    assertTrue(sample.stream().anyMatch(entry -> entry.length() == 0));
    WeekModel week = new WeekModel(7, sample, 15);
    assertTrue(sample.stream().anyMatch(entry -> week.slot(entry.id()).columns() > 3));
  }

  private List<Integer> between(double start, double end) {
    List<Integer> ids = new ArrayList<>();
    model.forEachBetween(start, end, slot -> ids.add(slot.entry().id()));
    return ids;
  }
}
