package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DataDirectoryTest {
  /** Absolute on the host, whichever it is. */
  private static final Path HOME = Path.of("home").toAbsolutePath();

  private static final Path OWN = Path.of("elsewhere").toAbsolutePath();

  private static Path of(OperatingSystem system, Map<String, String> environment) {
    return DataDirectory.of(system, HOME, environment::get);
  }

  @Test
  void eachSystemHasItsPlace() {
    Map<String, String> none = Map.of();
    assertEquals(
        HOME.resolve("Library").resolve("Application Support").resolve("orgami"),
        of(OperatingSystem.MACOS, none));
    assertEquals(
        HOME.resolve("AppData").resolve("Roaming").resolve("orgami"),
        of(OperatingSystem.WINDOWS, none));
    assertEquals(
        HOME.resolve(".local").resolve("share").resolve("orgami"), of(OperatingSystem.LINUX, none));
  }

  @Test
  void theVariableOfTheSystemComesFirstAndNoOther() {
    Map<String, String> both =
        Map.of("XDG_DATA_HOME", OWN.toString(), "APPDATA", OWN.resolve("roaming").toString());
    assertEquals(OWN.resolve("orgami"), of(OperatingSystem.LINUX, both));
    assertEquals(OWN.resolve("roaming").resolve("orgami"), of(OperatingSystem.WINDOWS, both));
    assertEquals(of(OperatingSystem.MACOS, Map.of()), of(OperatingSystem.MACOS, both));
  }

  /** As the XDG specification asks. */
  @Test
  void aVariableThatIsNotAWholePathIsIgnored() {
    for (String value : new String[] {"", "share", "./share", "a\0b"}) {
      assertEquals(
          of(OperatingSystem.LINUX, Map.of()),
          of(OperatingSystem.LINUX, Map.of("XDG_DATA_HOME", value)));
      assertEquals(
          of(OperatingSystem.WINDOWS, Map.of()),
          of(OperatingSystem.WINDOWS, Map.of("APPDATA", value)));
    }
  }
}
