package orgami.app.shell;

import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import javafx.stage.StageStyle;

/**
 * Command-line options.
 *
 * @param smoke show the window, report the first frame and exit
 * @param training run {@link AotTraining} in this directory and exit
 * @param stageStyle requested window style, {@code EXTENDED} or {@code DECORATED}
 */
record LaunchOptions(boolean smoke, Optional<Path> training, StageStyle stageStyle) {

  static final String USAGE =
      "Usage: orgami [--smoke | --aot-training <directory>] [--stage=extended|decorated]";

  /**
   * Parses the arguments.
   *
   * @throws IllegalArgumentException if an argument is unknown, or one is missing
   */
  static LaunchOptions parse(List<String> arguments) {
    boolean smoke = false;
    Optional<Path> training = Optional.empty();
    StageStyle stageStyle = StageStyle.EXTENDED;
    Iterator<String> rest = arguments.iterator();
    while (rest.hasNext()) {
      String argument = rest.next();
      switch (argument) {
        case "--smoke" -> smoke = true;
        case "--aot-training" -> {
          if (!rest.hasNext()) {
            throw new IllegalArgumentException("--aot-training needs a directory");
          }
          training = Optional.of(Path.of(rest.next()));
        }
        case "--stage=extended" -> stageStyle = StageStyle.EXTENDED;
        case "--stage=decorated" -> stageStyle = StageStyle.DECORATED;
        default -> throw new IllegalArgumentException("Unknown argument: " + argument);
      }
    }
    if (smoke && training.isPresent()) {
      throw new IllegalArgumentException("--smoke and --aot-training exclude each other");
    }
    return new LaunchOptions(smoke, training, stageStyle);
  }
}
