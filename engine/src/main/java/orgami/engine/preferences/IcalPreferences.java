package orgami.engine.preferences;

/**
 * Section {@code ical}: the calendar file orgami exports.
 *
 * @param output the file, never an Org file
 * @param include the query selecting the entries; not checked here
 */
public record IcalPreferences(boolean enabled, String output, String include) {
  public static final IcalPreferences DEFAULTS =
      new IcalPreferences(false, "~/org/orgami.ics", "sched:any or dead:any");
}
