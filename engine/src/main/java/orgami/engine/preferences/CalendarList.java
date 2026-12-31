package orgami.engine.preferences;

/**
 * Section {@code calendar.list}: the list of days.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record CalendarList() {
  public static final CalendarList DEFAULTS = new CalendarList();
}
