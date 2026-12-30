package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SystemMenuTest {
  @Test
  void onlyMacosProvidesQuit() {
    assertTrue(SystemMenu.of(OperatingSystem.MACOS).providesQuit());
    assertFalse(SystemMenu.of(OperatingSystem.LINUX).providesQuit());
    assertFalse(SystemMenu.of(OperatingSystem.WINDOWS).providesQuit());
  }

  @Test
  void theNameOfTheSystemGivesItsFamily() {
    assertEquals(OperatingSystem.MACOS, OperatingSystem.of("Mac OS X"));
    assertEquals(OperatingSystem.WINDOWS, OperatingSystem.of("Windows 11"));
    assertEquals(OperatingSystem.WINDOWS, OperatingSystem.of("Windows Server 2025"));
    assertEquals(OperatingSystem.LINUX, OperatingSystem.of("Linux"));
    assertEquals(OperatingSystem.LINUX, OperatingSystem.of("FreeBSD"));
  }
}
