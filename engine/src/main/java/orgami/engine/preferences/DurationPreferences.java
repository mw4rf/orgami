package orgami.engine.preferences;

/**
 * Section {@code durations}: how long the units {@code d} and {@code w} of a duration are, as in
 * {@code org-duration-units}. The other units are those of Org: a month has 30 days of 24 hours
 * whatever a day is here.
 */
public record DurationPreferences(int hoursPerDay, int daysPerWeek) {
  public static final DurationPreferences DEFAULTS = new DurationPreferences(24, 7);
}
