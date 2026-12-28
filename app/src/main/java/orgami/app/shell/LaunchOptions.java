package orgami.app.shell;

import java.util.List;
import javafx.stage.StageStyle;

/**
 * Command-line options.
 *
 * @param smoke show the window, report the first frame and exit
 * @param stageStyle requested window style, {@code EXTENDED} or {@code DECORATED}
 */
record LaunchOptions(boolean smoke, StageStyle stageStyle) {

  static final String USAGE = "Usage: orgami [--smoke] [--stage=extended|decorated]";

  /**
   * Parses the arguments.
   *
   * @throws IllegalArgumentException if an argument is unknown
   */
  static LaunchOptions parse(List<String> arguments) {
    boolean smoke = false;
    StageStyle stageStyle = StageStyle.EXTENDED;
    for (String argument : arguments) {
      switch (argument) {
        case "--smoke" -> smoke = true;
        case "--stage=extended" -> stageStyle = StageStyle.EXTENDED;
        case "--stage=decorated" -> stageStyle = StageStyle.DECORATED;
        default -> throw new IllegalArgumentException("Unknown argument: " + argument);
      }
    }
    return new LaunchOptions(smoke, stageStyle);
  }
}
