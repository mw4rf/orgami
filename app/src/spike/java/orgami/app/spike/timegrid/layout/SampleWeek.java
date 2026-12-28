package orgami.app.spike.timegrid.layout;

import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

/** Invented entries, the same at every run. */
public final class SampleWeek {
  /** Number of colours. */
  public static final int CATEGORIES = 6;

  private static final long SEED = 20_250_105;

  private SampleWeek() {}

  /** Entries spread evenly over the days and the hours: mostly 15 to 120 minutes, some shorter. */
  public static List<TimedEntry> entries(int count, int days) {
    Random random = new Random(SEED);
    return IntStream.range(0, count)
        .mapToObj(id -> {
          int length =
              random.nextInt(10) == 0 ? 5 * random.nextInt(3) : 15 + 5 * random.nextInt(22);
          int start = 5 * random.nextInt((TimedEntry.DAY_MINUTES - length) / 5 + 1);
          int category = random.nextInt(CATEGORIES);
          return new TimedEntry(id, "Entry " + id, category, id % days, start, start + length);
        })
        .toList();
  }
}
