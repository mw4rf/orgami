package orgami.engine.sync;

import java.nio.file.Path;

/**
 * Told when git works on a repository, on the thread that runs it.
 *
 * <p>{@link #began} and {@link #ended} enclose every process that can change a working file: such a
 * git is first started after the former has returned, and the last one is gone before the latter is
 * called. Holding the writes of the store between the two keeps them apart from git. {@link
 * GitSync#run} encloses all that it does, {@link GitSync#receive} and {@link GitSync#resolve} only
 * the merge, if there is one, and again if it has to be made anew; {@link GitSync#commit}, {@link
 * GitSync#mark} and {@link GitSync#send} change no working file and call neither. So does a request
 * that is refused before any process is started.
 */
public interface SyncListener {
  /** Does nothing. */
  SyncListener NONE = new SyncListener() {};

  /**
   * Git is about to change files, or may do so from now on. It waits for the return of this method,
   * which may therefore wait for writes that are under way. If it throws, no file is changed and
   * {@link #ended} is not called.
   */
  default void began(Path repository) {}

  /** A step begins. */
  default void stepBegan(SyncStep step) {}

  /**
   * No process is left that could change a file. Always called after {@link #began} has returned.
   */
  default void ended(Path repository) {}
}
