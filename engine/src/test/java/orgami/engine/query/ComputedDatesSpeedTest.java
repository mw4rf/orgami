package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/**
 * A view of 10,000 entries, 500 of which have a date that an expression gives, is ready within a
 * frame or two. The limit is far above the measured times, as test machines are busy.
 */
class ComputedDatesSpeedTest {
  private static final int ENTRIES = 10_000;
  private static final int COMPUTED = 500;
  private static final double LIMIT = 100;
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
  private static final AgendaSource NO_AGENDA = (_, _, _, _) -> List.of();
  private static final List<String> EXPRESSIONS =
      List.of(
          "diary-float t 4 2",
          "diary-anniversary 2 29 1996",
          "diary-cyclic 9 1 1 1990",
          "diary-block 1 1 2020 12 31 2020",
          "org-class 2026 9 1 2027 6 30 1 52 1");

  /** The last queries have no day, so that every year asked for is looked at. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "sched:any | 10000",
        "sched:this-week | 10000",
        "sched:>today | 10000",
        "sched:any' sort = ['scheduled'] group_by = 'day | 10000",
        "sched:1000..1900 | 10000",
      })
  void aQueryIsFast(String query, int entries) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < ENTRIES; i++) {
      String date =
          i % (ENTRIES / COMPUTED) == 0
              ? "%%(" + EXPRESSIONS.get(i / (ENTRIES / COMPUTED) % EXPRESSIONS.size()) + ")"
              : "2026-12-02 Wed";
      text.append("* TODO Entry ").append(i).append("\nSCHEDULED: <").append(date).append(">\n");
    }
    FileOutline file = FileOutline.of(Files.file("a.org", "", text.toString()));
    assertEquals(entries, file.entries().size());
    Preferences preferences =
        Files.preferences(
            "[[view]]\nname = \"V\"\n[[view.block]]\nquery = \""
                + query.replace("' ", "'\n").replace("] ", "]\n").replace('\'', '"')
                + "\"\n");

    double time = median(preferences, file);
    System.out.printf(
        Locale.ROOT,
        "MEASURE %s, %,d entries, %d computed: %.1f ms%n",
        query,
        ENTRIES,
        COMPUTED,
        time);
    assertTrue(time < LIMIT, query + " takes " + time + " ms");
  }

  /** Returns the time of the processor, in milliseconds. */
  private static double median(Preferences preferences, FileOutline file) {
    ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    double[] times = new double[7];
    for (int i = -8; i < times.length; i++) {
      long start = threads.getCurrentThreadCpuTime();
      ViewResult result =
          new ViewEvaluator(preferences, NO_AGENDA)
              .evaluate(preferences.views().getFirst(), List.of(file), TODAY);
      assertInstanceOf(ViewResult.class, result);
      assertEquals(List.of(), result.blocks().getFirst().problems());
      if (i >= 0) {
        times[i] = (threads.getCurrentThreadCpuTime() - start) / 1e6;
      }
    }
    Arrays.sort(times);
    return times[times.length / 2];
  }
}
