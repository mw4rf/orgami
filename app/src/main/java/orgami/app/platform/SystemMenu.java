package orgami.app.platform;

/** What the system itself contributes to the application's menus. */
public interface SystemMenu {

  /** Whether the system's application menu already has a working Quit item. */
  boolean providesQuit();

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
