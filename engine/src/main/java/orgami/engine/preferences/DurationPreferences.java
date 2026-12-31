package orgami.engine.preferences;

/**
 * Section {@code durations}: how long the units of a duration are.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record DurationPreferences() {
  public static final DurationPreferences DEFAULTS = new DurationPreferences();
}
