package orgami.engine.preferences;

/**
 * Section {@code safety}.
 *
 * @param dryRun whether orgami shows what it would write and writes nothing
 */
public record SafetyPreferences(int backupKeepDays, int backupKeepCount, boolean dryRun) {
  public static final SafetyPreferences DEFAULTS = new SafetyPreferences(30, 200, false);
}
