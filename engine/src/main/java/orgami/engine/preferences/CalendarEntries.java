package orgami.engine.preferences;

/**
 * Section {@code calendar.entries}: how an entry looks in the calendar.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record CalendarEntries() {
  public static final CalendarEntries DEFAULTS = new CalendarEntries();
}
