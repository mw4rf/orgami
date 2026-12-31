package orgami.engine.preferences;

/**
 * Section {@code calendar.gestures}: what the mouse does in the calendar.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record CalendarGestures() {
  public static final CalendarGestures DEFAULTS = new CalendarGestures();
}
