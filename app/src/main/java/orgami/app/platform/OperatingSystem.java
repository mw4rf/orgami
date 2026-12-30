package orgami.app.platform;

/**
 * The families of systems that orgami runs on. What depends on the system takes one of these as a
 * value, so that every host can test it for all three (DEC-041).
 */
public enum OperatingSystem {
  MACOS,
  WINDOWS,
  /** Linux, and every other system with the conventions of the freedesktop.org desktops. */
  LINUX;

  /** Returns the running system. */
  public static OperatingSystem current() {
    return of(System.getProperty("os.name", ""));
  }

  /** Returns the family of a system, given the value of {@code os.name}. */
  public static OperatingSystem of(String osName) {
    if (osName.startsWith("Mac")) {
      return MACOS;
    }
    return osName.startsWith("Windows") ? WINDOWS : LINUX;
  }

  /** Whether the keyboard has a Command key; elsewhere, Control does what Command does there. */
  public boolean hasCommandKey() {
    return this == MACOS;
  }
}
