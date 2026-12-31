package orgami.engine.preferences;

/**
 * Section {@code calendar.hours}: the views of the calendar that have hours.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record CalendarHours() {
  public static final CalendarHours DEFAULTS = new CalendarHours();
}
