package orgami.app.session;

/**
 * Something that kept the session from doing what was asked. What is wrong inside the workspace is
 * in {@link WorkspaceContent}.
 *
 * @param detail a path or a reason, for the user; never content of an Org file
 */
public record SessionProblem(Kind kind, String detail) {
  /** What happened. The key of its text is {@code session.problem.} and {@link #key}. */
  public enum Kind {
    /** {@code preferences.toml} exists and could not be read. */
    PREFERENCES_UNREADABLE("preferences-unreadable"),
    /** The folder is open, and will not be remembered. */
    NOT_SAVED("not-saved"),
    /** The files were read and could not be shown: a defect of the application. */
    DEFECT("defect");

    private final String key;

    Kind(String key) {
      this.key = key;
    }

    public String key() {
      return key;
    }
  }
}
