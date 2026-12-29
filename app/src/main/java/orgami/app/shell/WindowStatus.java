package orgami.app.shell;

/** What the status bar says. A value. */
public record WindowStatus(Workspace workspace, Safety safety) {
  /** Before a workspace is chosen. */
  public static final WindowStatus START = new WindowStatus(new NoWorkspace(), Safety.NORMAL);

  /** The state of the workspace. */
  public sealed interface Workspace {}

  public record NoWorkspace() implements Workspace {}

  /**
   * @param total 0 as long as it is not known
   */
  public record Loading(int read, int total) implements Workspace {}

  /**
   * @param diagnostics how many findings there are
   */
  public record Loaded(int files, int entries, int diagnostics) implements Workspace {}

  /** Whether edits reach the files. */
  public enum Safety {
    NORMAL,
    /** Every edit shows its diff and writes nothing. */
    DRY_RUN,
    /** Some files cannot be written, or a write was refused. */
    ATTENTION
  }
}
