package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code calendar.year}: the year of the calendar.
 *
 * @param steps from how many entries on a day has each of its {@link #STEPS} tints; each number is
 *     greater than the one before
 * @param clickOpens what a click on a day opens
 */
public record CalendarYear(List<Integer> steps, Opens clickOpens) {
  /** How many tints there are for the days with entries. */
  public static final int STEPS = 4;

  public static final CalendarYear DEFAULTS = new CalendarYear(List.of(1, 2, 4, 7), Opens.DAY);

  public CalendarYear {
    steps = List.copyOf(steps);
  }

  /** Tells whether numbers can be {@link #steps}. */
  public static boolean areSteps(List<Integer> numbers) {
    int before = 0;
    for (int number : numbers) {
      if (number <= before) {
        return false;
      }
      before = number;
    }
    return numbers.size() == STEPS;
  }

  /** What a click on a day opens: the day itself, its week or its month. */
  public enum Opens implements PreferenceWord {
    DAY("day"),
    WEEK("week"),
    MONTH("month");

    private final String word;

    Opens(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
