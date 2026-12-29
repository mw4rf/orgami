package orgami.app.platform;

import java.util.function.UnaryOperator;

/**
 * What the application runs on, for a report of the user. Only versions: nothing here names the
 * computer or who uses it.
 */
public record SystemVersions(String application, String java, String javafx, String system) {
  private static final String UNKNOWN = "unknown";

  /** Returns those of this process. JavaFX must have started. */
  public static SystemVersions current() {
    return of(System::getProperty);
  }

  static SystemVersions of(UnaryOperator<String> properties) {
    return new SystemVersions(
        // The launcher of the packaged application sets it.
        value(properties, "jpackage.app-version", "not packaged"),
        value(properties, "java.runtime.version", UNKNOWN),
        value(properties, "javafx.runtime.version", UNKNOWN),
        value(properties, "os.name", UNKNOWN)
            + " "
            + value(properties, "os.version", UNKNOWN)
            + " "
            + value(properties, "os.arch", UNKNOWN));
  }

  private static String value(UnaryOperator<String> properties, String name, String otherwise) {
    String value = properties.apply(name);
    return value == null ? otherwise : value;
  }
}
