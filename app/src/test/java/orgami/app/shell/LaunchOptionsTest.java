package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;

class LaunchOptionsTest {
  @Test
  void defaultIsAnInteractiveExtendedWindow() {
    assertEquals(new LaunchOptions(false, StageStyle.EXTENDED), LaunchOptions.parse(List.of()));
  }

  @Test
  void optionsAreRecognised() {
    assertEquals(
        new LaunchOptions(true, StageStyle.DECORATED),
        LaunchOptions.parse(List.of("--smoke", "--stage=decorated")));
    assertEquals(
        new LaunchOptions(false, StageStyle.EXTENDED),
        LaunchOptions.parse(List.of("--stage=extended")));
  }

  @Test
  void unknownArgumentIsRejected() {
    assertThrows(
        IllegalArgumentException.class, () -> LaunchOptions.parse(List.of("--stage=other")));
  }
}
