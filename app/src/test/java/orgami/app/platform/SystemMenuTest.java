package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SystemMenuTest {
  @Test
  void onlyMacosProvidesQuit() {
    assertTrue(SystemMenu.of("Mac OS X").providesQuit());
    assertFalse(SystemMenu.of("Linux").providesQuit());
  }
}
