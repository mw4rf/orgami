package orgami.app.shell;

import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.stage.StageStyle;
import orgami.engine.preferences.InterfacePreferences.Layout;

/**
 * Command-line options.
 *
 * @param smoke show the window, report the first frame and exit
 * @param area with {@code smoke}: open the workspace of this directory, report the time until it is
 *     shown too, and exit once the standard input ends
 * @param training run {@link AotTraining} in this directory and exit
 * @param stageStyle requested window style, {@code EXTENDED} or {@code DECORATED}
 * @param layout how the window is arranged, whatever the preferences say
 */
record LaunchOptions(
    boolean smoke,
    Optional<Path> area,
    Optional<Path> training,
    StageStyle stageStyle,
    Optional<Layout> layout) {

  static final String USAGE =
      "Usage: orgami [--smoke [--area <directory>] | --aot-training <directory>]"
          + " [--stage=extended|decorated]"
          + " [--layout journal|panes|focus|planner|strip]";

  /**
   * Parses the arguments.
   *
   * @throws IllegalArgumentException if an argument is unknown, or one is missing
   */
  static LaunchOptions parse(List<String> arguments) {
    boolean smoke = false;
    Optional<Path> area = Optional.empty();
    Optional<Path> training = Optional.empty();
    StageStyle stageStyle = StageStyle.EXTENDED;
    Optional<Layout> layout = Optional.empty();
    Iterator<String> rest = arguments.iterator();
    while (rest.hasNext()) {
      String argument = rest.next();
      switch (argument) {
        case "--smoke" -> smoke = true;
        case "--area" -> area = Optional.of(directory(argument, rest));
        case "--aot-training" -> training = Optional.of(directory(argument, rest));
        case "--stage=extended" -> stageStyle = StageStyle.EXTENDED;
        case "--stage=decorated" -> stageStyle = StageStyle.DECORATED;
        case "--layout" -> layout = Optional.of(layout(argument, rest));
        default -> throw new IllegalArgumentException("Unknown argument: " + argument);
      }
    }
    if (smoke && training.isPresent()) {
      throw new IllegalArgumentException("--smoke and --aot-training exclude each other");
    }
    if (area.isPresent() && !smoke) {
      throw new IllegalArgumentException("--area needs --smoke");
    }
    return new LaunchOptions(smoke, area, training, stageStyle, layout);
  }

  private static Layout layout(String argument, Iterator<String> rest) {
    String name = rest.hasNext() ? rest.next() : "";
    return Stream.of(Layout.values())
        .filter(layout -> layout.word().equals(name))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException(argument + " needs the name of a layout"));
  }

  private static Path directory(String argument, Iterator<String> rest) {
    if (!rest.hasNext()) {
      throw new IllegalArgumentException(argument + " needs a directory");
    }
    return Path.of(rest.next());
  }
}
