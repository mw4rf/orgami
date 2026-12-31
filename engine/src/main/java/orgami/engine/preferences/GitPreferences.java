package orgami.engine.preferences;

/**
 * Section {@code git}: the repository of the workspace, its versions and its exchanges with a
 * remote (DEC-036, DEC-050).
 *
 * @param enabled whether orgami uses git at all; nothing else counts without it
 * @param executable the program, as a whole path or one that starts with {@code ~/}; empty for the
 *     {@code git} of the search path
 * @param commit when a version is made
 * @param commitIdleMinutes how long the files are quiet before a version is made by itself, 1 to
 *     120
 * @param sync when the versions are received and sent
 * @param fetchMinutes the time between two looks at the remote, 5 to 1440; 0 for a look at the
 *     start and after a version only
 * @param quitSeconds how long quitting waits for the last versions to be sent, 0 to 60
 * @param pull whether an exchange begins by receiving
 * @param push whether it ends by sending
 * @param commitMessage with the words in braces of {@link Placeholders}
 */
public record GitPreferences(
    boolean enabled,
    String repository,
    String executable,
    Environment environment,
    Rhythm commit,
    int commitIdleMinutes,
    Rhythm sync,
    int fetchMinutes,
    int quitSeconds,
    boolean pull,
    boolean push,
    String commitMessage) {
  public static final GitPreferences DEFAULTS =
      new GitPreferences(
          false,
          "~/org",
          "",
          Environment.SHELL,
          Rhythm.AUTO,
          5,
          Rhythm.AUTO,
          15,
          8,
          true,
          true,
          "{summary}");

  /** Where git gets its search path and the agent of ssh from. */
  public enum Environment implements PreferenceWord {
    /** The login shell of the user. */
    SHELL("shell"),
    /** The environment that orgami was started with. */
    INHERIT("inherit");

    private final String word;

    Environment(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What starts a step. */
  public enum Rhythm implements PreferenceWord {
    /** orgami, at its own times. */
    AUTO("auto"),
    /** A command of the user, and nothing else. */
    MANUAL("manual");

    private final String word;

    Rhythm(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
