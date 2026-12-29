package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;

class LaunchOptionsTest {
  @Test
  void defaultIsAnInteractiveExtendedWindow() {
    assertEquals(
        new LaunchOptions(false, Optional.empty(), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of()));
  }

  @Test
  void optionsAreRecognised() {
    assertEquals(
        new LaunchOptions(true, Optional.empty(), StageStyle.DECORATED),
        LaunchOptions.parse(List.of("--smoke", "--stage=decorated")));
    assertEquals(
        new LaunchOptions(false, Optional.empty(), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of("--stage=extended")));
  }

  @Test
  void trainingTakesADirectory() {
    assertEquals(
        new LaunchOptions(false, Optional.of(Path.of("area")), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of("--aot-training", "area")));
    assertThrows(
        IllegalArgumentException.class, () -> LaunchOptions.parse(List.of("--aot-training")));
    assertThrows(
        IllegalArgumentException.class,
        () -> LaunchOptions.parse(List.of("--aot-training", "area", "--smoke")));
  }

  @Test
  void unknownArgumentIsRejected() {
    assertThrows(
        IllegalArgumentException.class, () -> LaunchOptions.parse(List.of("--stage=other")));
  }
}
