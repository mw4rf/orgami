package orgami.engine.preferences;

/**
 * Section {@code clock}: what starting and stopping a clock does. Where its lines are written is in
 * {@link LogPreferences}.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record ClockPreferences() {
  public static final ClockPreferences DEFAULTS = new ClockPreferences();
}
