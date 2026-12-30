package orgami.app.platform;

import orgami.app.platform.SystemPresence.Menu;

/**
 * What {@link TrayPresence} needs of a toolkit that has the tray of the system, call by call, so
 * that what it decides is tested without one. Any method may fail with any exception or error.
 */
interface TrayToolkit {
  /** Loads the toolkit, which takes time, and returns whether the system has a tray. */
  boolean isSupported();

  /** Runs something on the thread of the toolkit, after what it was given before. */
  void later(Runnable work);

  /**
   * Puts the icon in the tray, or gives another menu to the one that is there. On its thread, as
   * the actions of the menu.
   */
  void show(Menu menu) throws Exception;

  /** Takes the icon out of the tray, if it is there; its thread then ends. On its thread. */
  void remove();
}
