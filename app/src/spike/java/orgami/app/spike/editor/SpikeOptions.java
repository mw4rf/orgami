package orgami.app.spike.editor;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Command line of the prototype. */
record SpikeOptions(
    boolean measure,
    boolean headless,
    List<Candidate> candidates,
    KeyProfile keys,
    int lines,
    int samples,
    int rounds) {
  static final String USAGE =
      """
      Note editor prototype (M0-T07). Without --measure, opens a window to try by hand.
        --candidate=C[,D]    richtextarea, richtextfx, inhouse (default: all; the window takes one)
        --keys=PROFILE       macos, emacs or vim (default macos; the window can change it)
        --lines=N            length of the synthetic document (default 5000)
        --measure            measure the typing latency, print the tables and exit; needs one of:
        --headless             no window, software rendering
        --on-screen            a window, for whoever sits at the machine; agents never use it
        --samples=N          keys per place and round (default 400)
        --rounds=N           repetitions, the order of the candidates rotating (default 3)
      """;

  static SpikeOptions parse(List<String> arguments) {
    boolean measure = false;
    boolean headless = false;
    boolean onScreen = false;
    List<Candidate> candidates = List.of(Candidate.values());
    KeyProfile keys = KeyProfile.MACOS;
    int lines = 5_000;
    int samples = 400;
    int rounds = 3;
    for (String argument : arguments) {
      String[] parts = argument.split("=", 2);
      String value = parts.length == 2 ? parts[1] : "";
      switch (parts[0]) {
        case "--measure" -> measure = true;
        case "--headless" -> headless = true;
        case "--on-screen" -> onScreen = true;
        case "--candidate" ->
            candidates =
                Stream.of(value.split(","))
                    .map(name -> Candidate.valueOf(name.toUpperCase(Locale.ROOT)))
                    .toList();
        case "--keys" -> keys = KeyProfile.valueOf(value.toUpperCase(Locale.ROOT));
        case "--lines" -> lines = Integer.parseInt(value);
        case "--samples" -> samples = Integer.parseInt(value);
        case "--rounds" -> rounds = Integer.parseInt(value);
        default -> throw new IllegalArgumentException("Unknown option: " + argument);
      }
    }
    if (measure ? headless == onScreen : headless || onScreen) {
      throw new IllegalArgumentException(
          "--measure needs either --headless or --on-screen, and they need --measure");
    }
    if (lines < 100 || samples < 1 || rounds < 1) {
      throw new IllegalArgumentException("At least 100 lines, 1 sample and 1 round");
    }
    return new SpikeOptions(measure, headless, candidates, keys, lines, samples, rounds);
  }
}
