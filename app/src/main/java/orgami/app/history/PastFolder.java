package orgami.app.history;

import java.util.Objects;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.store.WorkspaceSettings;

/**
 * The folder that is open, for whoever looks at its past.
 *
 * @param settings which of the files that git knows are those of the workspace
 */
public record PastFolder(HistoryAccess access, WorkspaceSettings settings) {
  public PastFolder {
    Objects.requireNonNull(access);
    Objects.requireNonNull(settings);
  }

  /** The folder as the session has it. */
  public static PastFolder of(HistoryAccess access, SessionState state) {
    WorkspacePreferences wanted = state.preferences().workspace();
    return new PastFolder(
        access,
        new WorkspaceSettings(
            state.content().roots(),
            wanted.include(),
            wanted.exclude(),
            wanted.archives(),
            wanted.maxFileSizeKb() * 1024L));
  }

  /** Without the names of the folders. */
  @Override
  public String toString() {
    return "PastFolder[" + settings.roots().size() + "]";
  }
}
