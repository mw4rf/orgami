package orgami.orgcore.bench;

import java.util.Arrays;

/** Values of one quantity, measured several times. */
record Series(double[] sorted) {
  static Series of(double[] values) {
    double[] sorted = values.clone();
    Arrays.sort(sorted);
    return new Series(sorted);
  }

  double min() {
    return sorted[0];
  }

  double median() {
    int middle = sorted.length / 2;
    return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
  }

  double max() {
    return sorted[sorted.length - 1];
  }
}
