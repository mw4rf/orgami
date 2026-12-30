package orgami.app.platform;

import orgami.store.WakeUpSource;

/** What notices the changes of files sooner than the look at them every two seconds (DEC-024). */
@FunctionalInterface
public interface WakeUps {
  /** Nothing does. */
  WakeUps NONE = _ -> WakeUpSource.NONE;

  /**
   * Returns the source for the folders that are opened now.
   *
   * @param again whether the user has just asked for it, which tries native code again that ended
   *     the application
   */
  WakeUpSource source(boolean again);
}
