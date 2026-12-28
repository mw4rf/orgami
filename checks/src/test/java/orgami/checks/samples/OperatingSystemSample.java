package orgami.checks.samples;

/** An offence against A6. Never executed: the tests read the class file. */
final class OperatingSystemSample {
  private OperatingSystemSample() {}

  static boolean isMac() {
    return System.getProperty("os.name").startsWith("Mac");
  }
}
