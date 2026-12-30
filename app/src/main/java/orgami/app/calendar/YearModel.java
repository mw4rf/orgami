package orgami.app.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Map;

/**
 * What a year shows. Immutable, and made in the background by a {@link YearRequest}.
 *
 * @param counts how many lines the agenda has on each day, from the first of January; none before
 *     the first model is there
 * @param holidays the names of the holidays of the preferences on the days of the year that have
 *     some
 * @param weekStart the first day of the weeks
 * @param today the day that is marked as such
 */
public record YearModel(
    Year year,
    List<Integer> counts,
    Map<LocalDate, List<String>> holidays,
    DayOfWeek weekStart,
    LocalDate today) {
  /** A year without a day. */
  public static final YearModel EMPTY =
      new YearModel(Year.of(1970), List.of(), Map.of(), DayOfWeek.MONDAY, LocalDate.EPOCH);

  /** The least number of entries of each step of the density above 0. */
  private static final List<Integer> STEPS = List.of(1, 2, 4, 7);

  /** The number of the highest step. */
  static final int DENSEST = STEPS.size();

  public YearModel {
    counts = List.copyOf(counts);
    holidays = Map.copyOf(holidays);
  }

  boolean isEmpty() {
    return counts.isEmpty();
  }

  public boolean contains(LocalDate day) {
    return !isEmpty() && day.getYear() == year.getValue();
  }

  /** Returns how many lines the agenda has on a day of the year. */
  public int count(LocalDate day) {
    return counts.get(day.getDayOfYear() - 1);
  }

  /** Returns the names of the holidays of a day, in the order of the preferences. */
  public List<String> holidays(LocalDate day) {
    return holidays.getOrDefault(day, List.of());
  }

  /** Returns how busy a day of the year is: a holiday counts like an entry. */
  int density(LocalDate day) {
    return density(count(day) + holidays(day).size());
  }

  /** Returns how busy a number of lines makes a day, from 0 for none to {@link #DENSEST}. */
  static int density(int count) {
    return (int) STEPS.stream().filter(least -> count >= least).count();
  }
}
