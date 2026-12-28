package orgami.app.spike.timegrid;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Command line of the prototype. */
record SpikeOptions(
    boolean measure,
    boolean headless,
    boolean uncapped,
    List<Approach> approaches,
    List<Integer> entries,
    int seconds,
    int rounds,
    int width,
    int height,
    WeekGrid.Look look) {
  static final String USAGE =
      """
      Time grid prototype (M0-T05). Without --measure, opens a window to try by hand.
        --measure            run the scripted scenarios, print the tables and exit
        --headless           with --measure: no window, software rendering
        --uncapped           with --measure: no 60 Hz limit, to see the cost of a frame
        --approach=A[,B]     nodes, recycled, canvas, mixed (default: all; the window takes one)
        --entries=N[,M]      number of entries (default 500)
        --seconds=N          length of a scenario at 60 Hz (default 4)
        --rounds=N           repetitions, the order of the renderers rotating (default 3)
        --size=WxH           size of the grid (default 980x800; at most 1000x1000 headless)
        --radius=N           corner radius of the entries (default 5; 1 to 4 is slow as nodes)
        --viewport-cache     keep the image cache of the scroll pane, as JavaFX does by default
      """;

  static SpikeOptions parse(List<String> arguments) {
    boolean measure = false;
    boolean headless = false;
    boolean uncapped = false;
    List<Approach> approaches = List.of(Approach.values());
    List<Integer> entries = List.of(500);
    int seconds = 4;
    int rounds = 3;
    int width = 980;
    int height = 800;
    double radius = WeekGrid.Look.DEFAULT.radius();
    boolean viewportCache = WeekGrid.Look.DEFAULT.viewportCache();
    for (String argument : arguments) {
      String[] parts = argument.split("=", 2);
      String value = parts.length == 2 ? parts[1] : "";
      switch (parts[0]) {
        case "--measure" -> measure = true;
        case "--headless" -> headless = true;
        case "--uncapped" -> uncapped = true;
        case "--approach" ->
            approaches =
                Stream.of(value.split(","))
                    .map(name -> Approach.valueOf(name.toUpperCase(Locale.ROOT)))
                    .toList();
        case "--entries" ->
            entries = Arrays.stream(value.split(",")).map(Integer::valueOf).toList();
        case "--seconds" -> seconds = Integer.parseInt(value);
        case "--rounds" -> rounds = Integer.parseInt(value);
        case "--radius" -> radius = Double.parseDouble(value);
        case "--viewport-cache" -> viewportCache = true;
        case "--size" -> {
          String[] size = value.split("x", 2);
          width = Integer.parseInt(size[0]);
          height = Integer.parseInt(size[size.length - 1]);
        }
        default -> throw new IllegalArgumentException("Unknown option: " + argument);
      }
    }
    if ((headless || uncapped) && !measure) {
      throw new IllegalArgumentException("--headless and --uncapped need --measure");
    }
    if (seconds < 1 || rounds < 1 || entries.stream().anyMatch(count -> count < 100)) {
      throw new IllegalArgumentException("At least 1 second, 1 round and 100 entries");
    }
    if (headless && (width > 1000 || height > 1000)) {
      throw new IllegalArgumentException("The headless screen measures 1000x1000");
    }
    return new SpikeOptions(
        measure,
        headless,
        uncapped,
        approaches,
        entries,
        seconds,
        rounds,
        width,
        height,
        new WeekGrid.Look(radius, viewportCache));
  }
}
