package orgami.app.history;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import orgami.app.session.SessionState;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.store.FileSnapshot;
import orgami.store.WorkspaceSettings;

/**
 * The folder whose changes are looked for, in one state of its files. Immutable.
 *
 * @param git makes what runs git in a directory
 * @param repository the directory that is exchanged with other machines; it may not be there
 * @param files every file of the workspace, by its path
 */
public record ChangesFolder(
    Function<Path, GitProcess> git,
    Path repository,
    WorkspaceSettings workspace,
    Preferences preferences,
    Map<Path, FileSnapshot> files,
    LocalDate today,
    ZoneId zone) {
  public ChangesFolder {
    Objects.requireNonNull(git);
    Objects.requireNonNull(repository);
    Objects.requireNonNull(workspace);
    Objects.requireNonNull(preferences);
    Objects.requireNonNull(files);
    Objects.requireNonNull(today);
    Objects.requireNonNull(zone);
  }

  /**
   * Returns the folder that a session has open.
   *
   * @param home what a leading {@code ~} of the preferences stands for
   */
  public static ChangesFolder of(
      SessionState state, Function<Path, GitProcess> git, Path home, ZoneId zone) {
    String written = state.preferences().git().repository();
    Path repository =
        written.equals("~")
            ? home
            : written.startsWith("~/") ? home.resolve(written.substring(2)) : Path.of(written);
    WorkspacePreferences wanted = state.preferences().workspace();
    return new ChangesFolder(
        git,
        repository.normalize(),
        new WorkspaceSettings(
            state.content().roots(),
            wanted.include(),
            wanted.exclude(),
            wanted.archives(),
            wanted.maxFileSizeKb() * 1024L),
        state.preferences(),
        state.content().files(),
        state.today(),
        zone);
  }

  /** Whether the same is looked at as in another state, so that nothing has to be read again. */
  boolean showsSameAs(ChangesFolder other) {
    return files == other.files
        && today.equals(other.today)
        && repository.equals(other.repository)
        && workspace.equals(other.workspace)
        && preferences.equals(other.preferences);
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "ChangesFolder[files=" + files.size() + "]";
  }
}
