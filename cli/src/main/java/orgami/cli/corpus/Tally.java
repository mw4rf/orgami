package orgami.cli.corpus;

import java.util.Map;
import java.util.TreeMap;

/** Counts by label. The labels are printed, so none may come from a file. */
final class Tally {
  private final Map<String, Long> counts = new TreeMap<>();

  /** Starts a label at 0, so that the report has a line for it in any case. */
  Tally with(String... labels) {
    for (String label : labels) {
      counts.putIfAbsent(label, 0L);
    }
    return this;
  }

  void add(String label) {
    counts.merge(label, 1L, Long::sum);
  }

  Map<String, Long> counts() {
    return counts;
  }
}
