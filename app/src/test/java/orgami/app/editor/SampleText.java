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
