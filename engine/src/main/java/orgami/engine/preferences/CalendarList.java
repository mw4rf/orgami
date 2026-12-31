package orgami.engine.preferences;

/**
 * Section {@code calendar.list}: the list of days of the calendar.
 *
 * @param emptyDays whether the days without entry are listed too
 * @param days how many days are read at once
 */
public record CalendarList(boolean emptyDays, int days) {
  public static final CalendarList DEFAULTS = new CalendarList(false, 60);
}
