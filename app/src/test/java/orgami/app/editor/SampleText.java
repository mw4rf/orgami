package orgami.app.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Synthetic lines, the same for the same arguments: short ones, empty ones and long paragraphs. */
final class SampleText {
  private static final List<String> WORDS =
      List.of(
          "river", "stone", "éclair", "garden", "window", "naïve", "copper", "lantern", "forêt",
          "meadow", "signal", "Übung", "paper", "harbour", "señal", "quiet", "orange", "à", "of");

  private SampleText() {}

  static List<String> lines(int count) {
    Random random = new Random(20261229L);
    List<String> lines = new ArrayList<>();
    while (lines.size() < count) {
      lines.add(
          switch (random.nextInt(6)) {
            case 0 -> "* TODO " + words(random, 4) + " :home:";
            case 1 -> "";
            case 2, 3 -> words(random, 40 + random.nextInt(80)) + ".";
            default -> "- [ ] " + words(random, 5);
          });
    }
    return lines;
  }

  /** An Org file with about everything, whose paragraphs have links, emphasis and timestamps. */
  static List<String> orgLines(int count, boolean oneEntry) {
    Random random = new Random(20261230L);
    List<String> lines = new ArrayList<>();
    while (lines.size() < count) {
      if (!oneEntry || lines.isEmpty()) {
        lines.add("*".repeat(1 + random.nextInt(4)) + " TODO " + words(random, 4) + " :home:");
        lines.addAll(List.of("SCHEDULED: <2027-03-02 Tue 09:00>", ":PROPERTIES:"));
        lines.addAll(List.of(":Effort: 0:45", ":END:"));
      }
      switch (random.nextInt(4)) {
        case 0 -> lines.addAll(List.of("#+begin_src java", "return a; // b", "#+end_src"));
        case 1 -> lines.addAll(List.of("| a | b |", "|---+---|", "| 1 | 2 |", ""));
        case 2 -> lines.addAll(List.of("- [ ] " + words(random, 5), "- [X] " + words(random, 4)));
        default ->
            lines.addAll(
                List.of(
                    words(random, 20)
                        + " *"
                        + words(random, 3)
                        + "* [[https://example.org][a page]] <2027-03-02 Tue> "
                        + words(random, 30)
                        + ".",
                    ""));
      }
    }
    return lines;
  }

  static String text(int count) {
    return String.join("\n", lines(count));
  }

  private static String words(Random random, int count) {
    List<String> words = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      words.add(WORDS.get(random.nextInt(WORDS.size())));
    }
    return String.join(" ", words);
  }
}
