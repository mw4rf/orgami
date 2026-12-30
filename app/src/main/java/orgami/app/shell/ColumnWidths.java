package orgami.app.shell;

import java.util.OptionalDouble;

/**
 * The widths that the user has given to the columns inside a page. A column that nobody has moved
 * has none, and follows the width of the window.
 *
 * @param entries the entries beside the calendar
 * @param dayList the list beside the note of a day
 */
public record ColumnWidths(OptionalDouble entries, OptionalDouble dayList) {
  public static final ColumnWidths NONE =
      new ColumnWidths(OptionalDouble.empty(), OptionalDouble.empty());
}
