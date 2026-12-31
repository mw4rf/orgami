package orgami.app.platform;

/** What the system itself contributes to the application's menus. */
public interface SystemMenu {

  /** Whether the system's application menu already has a working Quit item. */
  boolean providesQuit();

  /**
   * Whether the system has a menu bar for the menus of the application; elsewhere they are in the
   * window. The system that has one is the one that has an application menu in it.
   */
  default boolean hasMenuBar() {
    return providesQuit();
  }

  /** Returns the implementation for the running system. */
  static SystemMenu current() {
    return of(OperatingSystem.current());
  }

  /** Returns the implementation for a system. */
  static SystemMenu of(OperatingSystem system) {
    // On macOS JavaFX installs the application menu, with Quit and Command-Q.
    return () -> system == OperatingSystem.MACOS;
  }
}
