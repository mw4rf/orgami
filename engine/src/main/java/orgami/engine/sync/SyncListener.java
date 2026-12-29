package orgami.engine.sync;

import java.nio.file.Path;

/**
 * Told when git works on a repository, on the thread that runs the synchronisation.
 *
 * <p>{@link #began} and {@link #ended} enclose every process: git is first started after the former
 * has returned, and the last one is gone before the latter is called. Holding the writes of the
 * store between the two keeps them apart from git. A request that is refused before any process is
 * started calls neither.
 */
public interface SyncListener {
  /** Does nothing. */
  SyncListener NONE = new SyncListener() {};

  /**
   * Git is about to be started. It waits for the return of this method, which may therefore wait
   * for writes that are under way. If it throws, nothing is started and {@link #ended} is not
   * called.
   */
  default void began(Path repository) {}

  /** A step begins. */
  default void stepBegan(SyncStep step) {}

  /** No process of this run is left. Always called after {@link #began} has returned. */
  default void ended(Path repository) {}
}
