package orgami.engine.preferences;

/**
 * Section {@code ical}: the calendar file orgami exports.
 *
 * @param output the file, never an Org file
 * @param include the query selecting the entries; not checked here
 * @param includeHolidays whether the holidays of the preferences are exported too
 */
public record IcalPreferences(
    boolean enabled, String output, String include, boolean includeHolidays) {
  public static final IcalPreferences DEFAULTS =
      new IcalPreferences(false, "~/org/orgami.ics", "sched:any or dead:any", false);
}
