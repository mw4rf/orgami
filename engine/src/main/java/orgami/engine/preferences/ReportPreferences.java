package orgami.engine.preferences;

/**
 * Section {@code report}: the reports that are exported.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record ReportPreferences() {
  public static final ReportPreferences DEFAULTS = new ReportPreferences();
}
