package orgami.app.shell;

import java.util.OptionalDouble;

/**
 * What the user has made larger or smaller in the calendar.
 *
 * @param panel the height of the part under the week and the day in the journal layout; nothing as
 *     long as nobody has moved it, and it then follows the height of the window
 * @param hours how many times higher than usual the hours of the days side by side are
 * @param lines how many times wider than usual the hours of the week by lines are
 */
public record CalendarSizes(OptionalDouble panel, double hours, double lines) {
  public static final CalendarSizes NONE = new CalendarSizes(OptionalDouble.empty(), 1, 1);
}
