package orgami.app.platform;

import java.io.IOException;

/**
 * What waits for a change in a folder and below it. It says that there is something new, and
 * nothing else (DEC-024). {@link #start} and {@link #await} are for one thread; {@link #close} may
 * be called by another one at any time.
 */
interface FolderWatch extends AutoCloseable {
  /**
   * Begins to watch. What fails here has to be closed all the same.
   *
   * @throws IOException if the folder cannot be watched
   */
  void start() throws IOException;

  /**
   * Waits until something may have changed.
   *
   * @return whether it goes on: false once it is closed or the folder is gone
   * @throws IOException if the folder cannot be watched any more
   */
  boolean await() throws IOException, InterruptedException;

  /** Leaves nothing behind, and has {@link #await} return. May be called twice. */
  @Override
  void close();
}
