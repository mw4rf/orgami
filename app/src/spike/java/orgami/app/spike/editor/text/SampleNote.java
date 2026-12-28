package orgami.app.spike.editor.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Synthetic Org text, the same for the same arguments. */
public final class SampleNote {
  public static final int LINES = 5_000;

  private static final long SEED = 20261228L;
  private static final List<String> WORDS =
      List.of(
          "river", "stone", "éclair", "garden", "window", "naïve", "copper", "lantern", "forêt",
          "meadow", "signal", "Übung", "paper", "harbour", "señal", "quiet", "orange", "ladder",
          "crème", "winter", "marble", "thread", "cloud", "à", "où", "the", "a", "of", "and");

  private SampleNote() {}

  public static String text() {
    return text(LINES);
  }

  /** A text of that many lines: headlines with a drawer, paragraphs, lists and tables. */
  public static String text(int count) {
    Random random = new Random(SEED);
    List<String> lines = new ArrayList<>();
    for (int entry = 1; lines.size() < count; entry++) {
      addEntry(lines, random, entry);
    }
    return String.join("\n", lines.subList(0, count));
  }

  private static void addEntry(List<String> lines, Random random, int entry) {
    String keyword = List.of("", "TODO ", "DONE ").get(random.nextInt(3));
    String tags = random.nextBoolean() ? " :sample:tag" + random.nextInt(5) + ":" : "";
    lines.add("*".repeat(1 + random.nextInt(3)) + " " + keyword + words(random, 4) + tags);
    lines.add(":PROPERTIES:");
    lines.add(":ID: sample-" + entry);
    lines.add(":EFFORT: 0:" + (10 + random.nextInt(50)));
    lines.add(":END:");
    lines.add("Planned on <%s> or later.".formatted(date(random)));
    int paragraphs = 1 + random.nextInt(4);
    for (int i = 0; i < paragraphs; i++) {
      lines.add(words(random, 6 + random.nextInt(30)) + ".");
      lines.add("");
    }
    if (random.nextInt(3) == 0) {
      lines.add("| Name | Count |");
      lines.add("|------+-------|");
      for (int i = 0; i < 3; i++) {
        lines.add("| %s | %d |".formatted(words(random, 1), random.nextInt(100)));
      }
    } else {
      for (int i = 0; i < 3; i++) {
        lines.add("- [ ] " + words(random, 5));
      }
    }
  }

  private static String date(Random random) {
    return "2026-%02d-%02d".formatted(1 + random.nextInt(12), 1 + random.nextInt(28));
  }

  private static String words(Random random, int count) {
    List<String> words = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      words.add(WORDS.get(random.nextInt(WORDS.size())));
    }
    return String.join(" ", words);
  }
}
