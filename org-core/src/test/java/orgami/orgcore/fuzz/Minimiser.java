package orgami.orgcore.fuzz;

import java.util.function.Predicate;

/** Makes a failing input smaller, by removing parts of it as long as it still fails. */
final class Minimiser {
  private Minimiser() {}

  /**
   * Returns a text that still fails, from which no single character can be removed, unless the time
   * runs out first.
   */
  static String minimise(String input, Predicate<String> fails, long limitNanos) {
    long start = System.nanoTime();
    String smallest = input;
    int chunk = Math.max(1, input.length() / 2);
    while (true) {
      boolean removed = false;
      int at = 0;
      while (at < smallest.length()) {
        if (System.nanoTime() - start > limitNanos) {
          return smallest;
        }
        int end = Math.min(smallest.length(), at + chunk);
        String candidate = smallest.substring(0, at) + smallest.substring(end);
        if (fails.test(candidate)) {
          smallest = candidate;
          removed = true;
        } else {
          at = end;
        }
      }
      if (chunk > 1) {
        chunk /= 2;
      } else if (!removed) {
        return smallest;
      }
    }
  }
}
