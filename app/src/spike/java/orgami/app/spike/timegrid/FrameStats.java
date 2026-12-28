package orgami.app.spike.timegrid;

import java.util.Arrays;

/** Percentiles of a series of durations in milliseconds, by the nearest-rank method. */
record FrameStats(double median, double p95, double p99, double max) {
  static FrameStats of(double[] values) {
    if (values.length == 0) {
      return new FrameStats(Double.NaN, Double.NaN, Double.NaN, Double.NaN);
    }
    double[] sorted = values.clone();
    Arrays.sort(sorted);
    return new FrameStats(rank(sorted, 50), rank(sorted, 95), rank(sorted, 99), rank(sorted, 100));
  }

  static long countOver(double[] values, double limit) {
    return Arrays.stream(values).filter(value -> value > limit).count();
  }

  private static double rank(double[] sorted, int percent) {
    return sorted[Math.max(1, (sorted.length * percent + 99) / 100) - 1];
  }
}
