package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.List;

/**
 * The consistency graph of a habit, as {@code org-habit-build-graph} gives it: for each day, how
 * far the habit was from its due date and whether it was done (oracle {@code
 * agenda/habits*.habits}). Immutable.
 *
 * @param today the day that the graph is seen from; it may be outside the days
 * @param due whether the habit is to be done today: its scheduled date is today or earlier
 * @param days in order, one after the other; the first ones are before today
 */
public record HabitGraph(LocalDate today, boolean due, List<Day> days) {
  public HabitGraph {
    days = List.copyOf(days);
  }

  /** What a day asked for. */
  public enum Stage {
    /** Too early: the habit was not due yet. Blue in Org. */
    CLEAR,
    /** Due, with time left. Green in Org. */
    READY,
    /** The last day on which it could be done in time. Yellow in Org. */
    ALERT,
    /** Too late. Red in Org. */
    OVERDUE
  }

  /**
   * A day of the graph.
   *
   * @param pale whether Org gives it the lighter colour of its stage: a day to come, or a past day
   *     on which nothing was done and nothing missed
   */
  public record Day(LocalDate date, Stage stage, boolean pale, boolean done) {}

  /** Returns the number of days before today on which the habit was done. */
  public int daysDone() {
    return (int) days.stream().filter(day -> day.done() && day.date().isBefore(today)).count();
  }

  /** Returns the number of days before today that the graph has. */
  public int daysPast() {
    return (int) days.stream().filter(day -> day.date().isBefore(today)).count();
  }

  /** Returns whether the habit was done today. */
  public boolean doneToday() {
    return days.stream().anyMatch(day -> day.done() && day.date().equals(today));
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "HabitGraph[days=" + days.size() + "]";
  }
}
