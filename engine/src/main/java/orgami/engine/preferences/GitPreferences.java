package orgami.engine.preferences;

/** Section {@code git}: the manual synchronisation command (DEC-036). */
public record GitPreferences(boolean enabled, String repository, String commitMessage) {
  public static final GitPreferences DEFAULTS = new GitPreferences(false, "~/org", "update");
}
