package orgami.engine.clock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.IntToLongFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.clock.ClockedTime.Period;
import orgami.engine.index.FileOutline;

/** The numbers are those of {@code org-clock-sum}, Org 9.8.7, on the same text in UTC. */
class ClockedTimeTest {
  private static final String TEXT =
      """
      * A
      CLOCK: [2024-02-28 Wed 23:30]--[2024-02-29 Thu 01:15] =>  9:99
      CLOCK: =>  0:20
      clock: [2024-02-29 Thu 08:00]--[2024-02-29 Thu 08:10] =>  0:10
      CLOCK: [2024-02-29 Thu 09:00]
      ** B
      :LOGBOOK:
      CLOCK: [2024-02-29 Thu 10:00]--[2024-02-29 Thu 11:00] =>  1:00
      CLOCK: [2024-02-29 Thu 12:00]--[2024-02-29 Thu 11:00] => -1:00
      CLOCK: [2024-02-29 Thu]--[2024-02-29 Thu 11:00] =>  1:00
      :END:
      #+begin_example
      CLOCK: [2024-02-29 Thu 10:00]--[2024-02-29 Thu 11:00] =>  1:00
      #+end_example
      **** C
      - x
        CLOCK: [2024-02-30 Fri 10:00]--[2024-03-01 Fri 25:30] => 15:30
      ** D
      * E
      CLOCK: [2024-03-01 Fri 00:00]--[2024-03-01 Fri 100:00] => 100:00
      """;

  private static final FileOutline FILE = FileOutline.of(Files.file("a.org", "", TEXT));

  private static List<Long> each(IntToLongFunction minutes) {
    return IntStream.range(0, FILE.entries().size()).mapToLong(minutes).boxed().toList();
  }

  @Test
  void countsAllLinesFromTheirTimestamps() {
    ClockedTime all = ClockedTime.of(FILE);
    assertEquals(List.of(1125L, 990L, 930L, 0L, 0L), each(all::withChildren));
    assertEquals(List.of(135L, 60L, 930L, 0L, 0L), each(all::own));
    assertEquals(1125, all.ofFile());
  }

  @Test
  void cutsTheLinesAtTheEndsOfThePeriod() {
    LocalDate day = LocalDate.of(2024, 2, 29);
    ClockedTime one = ClockedTime.of(FILE, Period.ofDays(day, day));
    assertEquals(List.of(165L, 60L, 0L, 0L, 0L), each(one::withChildren));
    ClockedTime two =
        ClockedTime.of(FILE, new Period(day.atTime(10, 15), LocalDateTime.of(2024, 3, 1, 12, 0)));
    assertEquals(List.of(185L, 165L, 120L, 0L, 0L), each(two::withChildren));
    assertEquals(185, two.ofFile());
  }

  @Test
  void aPeriodDoesNotEndBeforeItStarts() {
    LocalDate day = LocalDate.of(2024, 2, 29);
    assertThrows(IllegalArgumentException.class, () -> Period.ofDays(day, day.minusDays(2)));
  }
}
