package orgami.app.journal;

import java.time.LocalDate;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * What the cells of the {@link WeekRow} are: for the level Day the seven days of a week ({@link
 * WeekDays}). It says how the cells are named and where the keys go, and draws nothing.
 */
interface RowLevel {
  /**
   * One cell.
   *
   * @param day the day that is asked for with it, whose marks it has
   * @param names what it says in each form, the longest first; as many for each cell
   * @param spoken what a screen reader says, whatever the form
   * @param current whether it is the one that the page shows
   * @param now whether today is in it
   */
  record Cell(LocalDate day, List<String> names, String spoken, boolean current, boolean now) {
    public Cell {
      names = List.copyOf(names);
    }
  }

  /** Returns the cells around the day that is shown, in the order of time: as many for each day. */
  List<Cell> cells(LocalDate shown, LocalDate today);

  /** Returns the number of forms that a name has. */
  int forms();

  /**
   * Returns the width of the widest name that any cell may have in a form, so that the form does
   * not change from one period to the next.
   */
  double widest(int form, ToDoubleFunction<String> width);

  /** Returns the day that is some cells further, or before with a negative number. */
  LocalDate step(LocalDate from, int cells);

  /** Returns the day that is some rows further. */
  LocalDate page(LocalDate from, int rows);

  /** Whether the cells have the marks of their days. */
  default boolean isMarked() {
    return true;
  }

  /** Whether the first and the last cell may be left out where even the shortest names are cut. */
  default boolean isTrimmed() {
    return false;
  }

  /** Whether what is said of a cell is shown at the pointer too, as its name does not say it. */
  default boolean isExplained() {
    return false;
  }

  /** What the keys do, for a screen reader. */
  String help();
}
