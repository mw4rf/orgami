package orgami.app.session;

import java.util.Optional;
import orgami.engine.git.ConnectionCheck.Report;
import orgami.engine.preferences.GitPreferences;

/**
 * What the last check of the connection found.
 *
 * @param running whether one is under way
 * @param report empty before the first one has ended
 * @param git the preferences that the report is about
 * @param mayCreate whether a repository can be made in the folder: it is one that the workspace
 *     loads, and is in no repository
 */
public record ConnectionState(
    boolean running, Optional<Report> report, GitPreferences git, boolean mayCreate) {
  /** Before the first check. */
  public static final ConnectionState NONE =
      new ConnectionState(false, Optional.empty(), GitPreferences.DEFAULTS, false);

  ConnectionState started() {
    return new ConnectionState(true, report, git, mayCreate);
  }

  ConnectionState stopped() {
    return new ConnectionState(false, report, git, mayCreate);
  }

  /** Returns the report if it still says something about these preferences. */
  public Optional<Report> about(GitPreferences now) {
    return report.filter(_ ->
        git.enabled() == now.enabled()
            && git.repository().equals(now.repository())
            && git.executable().equals(now.executable())
            && git.environment() == now.environment());
  }

  /** Whether a repository can be made under these preferences. */
  public boolean mayCreate(GitPreferences now) {
    return mayCreate && about(now).isPresent();
  }
}
