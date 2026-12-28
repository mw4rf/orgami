package orgami.app.platform;

/** What the system itself contributes to the application's menus. */
public interface SystemMenu {

  /** Whether the system's application menu already has a working Quit item. */
  boolean providesQuit();

  /** Returns the implementation for the running system. */
  static SystemMenu current() {
    return of(System.getProperty("os.name"));
  }

  /** Returns the implementation for a system, given the value of {@code os.name}. */
  static SystemMenu of(String osName) {
    // On macOS JavaFX installs the application menu, with Quit and Command-Q.
    return osName.startsWith("Mac") ? () -> true : () -> false;
  }
}
