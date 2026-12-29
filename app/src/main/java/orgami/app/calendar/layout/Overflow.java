package orgami.app.calendar.layout;

import java.util.List;

/**
 * A span of the day in which occurrences are hidden for want of a column, as long as it can be: at
 * every minute of it at least one is hidden, and none just before or just after.
 *
 * @param from start in minutes of the day
 * @param to end in minutes of the day
 * @param keys the hidden occurrences, in the order of the layout; never empty
 */
public record Overflow<K>(int from, int to, List<K> keys) {
  /** Copies the list. */
  public Overflow {
    keys = List.copyOf(keys);
  }
}
