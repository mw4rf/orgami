package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * few frames.
 *
 * <p>The time in milliseconds says as much about the machine as about the view, so the view is
 * compared with the same one of entries whose dates are all written, measured in turn with it. The
 * clock of the processor moves by 15.6 ms on Windows: each measure lasts many of its steps, and the
 * limit in milliseconds holds only where the clock is fine.
 */
class ComputedDatesSpeedTest {
  private static final int ENTRIES = 10_000;
  private static final int COMPUTED = 500;

  /** In milliseconds. */
  private static final double LIMIT = 100;

  /** How many times longer than without computed dates; about 4 at most was measured. */
  private static final double MOST_TIMES = 10;

  /** How long a measure lasts at least, and the longest step of a fine clock, in nanoseconds. */
  private static final long MEASURE = 150_000_000;

  private static final long FINE_STEP = 1_000_000;
  private static final int ROUNDS = 3;
  private static final int WARM_UPS = 8;

  private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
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
    FileOutline written = file(0);
    FileOutline computed = file(COMPUTED);
    assertEquals(entries, written.entries().size());
    assertEquals(entries, computed.entries().size());
    Preferences preferences =
        Files.preferences(
            "[[view]]\nname = \"V\"\n[[view.block]]\nquery = \""
                + query.replace("' ", "'\n").replace("] ", "]\n").replace('\'', '"')
                + "\"\n");

    for (int i = 0; i < WARM_UPS; i++) {
      evaluate(preferences, written);
      evaluate(preferences, computed);
    }
    double[] references = new double[ROUNDS];
    double[] times = new double[ROUNDS];
    for (int i = 0; i < ROUNDS; i++) {
      references[i] = millis(preferences, written);
      times[i] = millis(preferences, computed);
    }
    double reference = median(references);
    double time = median(times);
    System.out.printf(
        Locale.ROOT,
        "MEASURE %s, %,d entries, %d computed: %.1f ms, none computed: %.1f ms%n",
        query,
        ENTRIES,
        COMPUTED,
        time,
        reference);
    assertTrue(
        time < MOST_TIMES * reference,
        query + " takes " + time + " ms, and " + reference + " ms without computed dates");
    assertTrue(time < LIMIT || clockStep() > FINE_STEP, query + " takes " + time + " ms");
  }

  /** Returns entries with a scheduled date each, some of them given by an expression. */
  private static FileOutline file(int computed) {
    int every = ENTRIES / COMPUTED;
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < ENTRIES; i++) {
      String date =
          i % every == 0 && i / every < computed
              ? "%%(" + EXPRESSIONS.get(i / every % EXPRESSIONS.size()) + ")"
              : "2026-12-02 Wed";
      text.append("* TODO Entry ").append(i).append("\nSCHEDULED: <").append(date).append(">\n");
    }
    return FileOutline.of(Files.file("a.org", "", text.toString()));
  }

  private static void evaluate(Preferences preferences, FileOutline file) {
    ViewResult result =
        new ViewEvaluator(preferences, NO_AGENDA)
            .evaluate(preferences.views().getFirst(), List.of(file), TODAY);
    assertEquals(List.of(), result.blocks().getFirst().problems());
  }

  /** Returns the time of the processor for one evaluation, as the mean of many. */
  private static double millis(Preferences preferences, FileOutline file) {
    long start = THREADS.getCurrentThreadCpuTime();
    long passed;
    int count = 0;
    do {
      evaluate(preferences, file);
      count++;
      passed = THREADS.getCurrentThreadCpuTime() - start;
    } while (passed < MEASURE);
    return passed / 1e6 / count;
  }

  /** Returns by how much the clock of the processor moves at least, in nanoseconds. */
  private static long clockStep() {
    long step = Long.MAX_VALUE;
    for (int i = 0; i < 3; i++) {
      long start = THREADS.getCurrentThreadCpuTime();
      long now = start;
      while (now == start) {
        now = THREADS.getCurrentThreadCpuTime();
      }
      step = Math.min(step, now - start);
    }
    return step;
  }

  private static double median(double[] times) {
    Arrays.sort(times);
    return times[times.length / 2];
  }
}
