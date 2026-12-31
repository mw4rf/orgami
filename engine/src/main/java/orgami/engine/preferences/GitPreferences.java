package orgami.engine.preferences;

/**
 * Section {@code git}: the manual synchronisation command (DEC-036).
 *
 * @param pull whether a synchronisation begins with a pull
 * @param push whether it ends with a push
 * @param commitMessage with the words in braces of {@link Placeholders}
 */
public record GitPreferences(
    boolean enabled, String repository, boolean pull, boolean push, String commitMessage) {
  public static final GitPreferences DEFAULTS =
      new GitPreferences(false, "~/org", true, true, "update");
}
