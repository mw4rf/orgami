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
        new LaunchOptions(false, Optional.empty(), Optional.empty(), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of()));
  }

  @Test
  void optionsAreRecognised() {
    assertEquals(
        new LaunchOptions(true, Optional.empty(), Optional.empty(), StageStyle.DECORATED),
        LaunchOptions.parse(List.of("--smoke", "--stage=decorated")));
    assertEquals(
        new LaunchOptions(false, Optional.empty(), Optional.empty(), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of("--stage=extended")));
  }

  @Test
  void trainingTakesADirectory() {
    assertEquals(
        new LaunchOptions(
            false, Optional.empty(), Optional.of(Path.of("area")), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of("--aot-training", "area")));
    assertThrows(
        IllegalArgumentException.class, () -> LaunchOptions.parse(List.of("--aot-training")));
    assertThrows(
        IllegalArgumentException.class,
        () -> LaunchOptions.parse(List.of("--aot-training", "area", "--smoke")));
  }

  @Test
  void theCheckOfTheStartMayTakeADirectory() {
    assertEquals(
        new LaunchOptions(
            true, Optional.of(Path.of("area")), Optional.empty(), StageStyle.EXTENDED),
        LaunchOptions.parse(List.of("--smoke", "--area", "area")));
    for (List<String> wrong :
        List.of(
            List.of("--smoke", "--area"),
            List.of("--area", "area"),
            List.of("--area", "area", "--aot-training", "area"))) {
      assertThrows(IllegalArgumentException.class, () -> LaunchOptions.parse(wrong));
    }
  }

  @Test
  void unknownArgumentIsRejected() {
    assertThrows(
        IllegalArgumentException.class, () -> LaunchOptions.parse(List.of("--stage=other")));
  }
}
