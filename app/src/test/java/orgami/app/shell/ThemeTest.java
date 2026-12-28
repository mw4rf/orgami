package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import javafx.application.ColorScheme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ThemeTest {
  @Test
  void colorSchemeSelectsTheStylesheet() {
    assertEquals("/orgami/app/shell/light.css", Theme.of(ColorScheme.LIGHT).path());
    assertEquals("/orgami/app/shell/dark.css", Theme.of(ColorScheme.DARK).path());
  }

  @ParameterizedTest
  @EnumSource
  void stylesheetExists(Theme theme) {
    assertNotNull(theme.url());
  }
}
