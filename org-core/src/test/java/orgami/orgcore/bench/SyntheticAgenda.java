package orgami.orgcore.bench;

import java.util.Locale;
import java.util.SplittableRandom;

/**
 * Writes a file of any number of lines that resembles a real agenda file. The same number of lines
 * always gives the same text.
 *
 * <p>The shape, about 11 lines for one entry:
 *
 * <ul>
 *   <li>a title and a category for the file, then entries on five levels, most of them on the third
 *       and the fourth;
 *   <li>on three entries out of four a keyword, on one out of eight a priority, on one out of three
 *       tags;
 *   <li>under each entry with a keyword, a planning line of one to three timestamps;
 *   <li>under every entry a property drawer with an identifier and up to three other properties;
 *   <li>on one entry out of six a logbook with a clock line and state changes;
 *   <li>on two entries out of three a body: paragraphs with links, emphasis and accents, and more
 *       seldom a list with checkboxes, a table or a block.
 * </ul>
 */
final class SyntheticAgenda {
  private static final String[] WORDS = {
    "meeting",
    "draft",
    "review",
    "the",
    "of",
    "report",
    "and",
    "call",
    "with",
    "pr\u00E9parer",
    "dossier",
    "\u00E9t\u00E9",
    "to",
    "send",
    "letter",
    "answer",
    "before",
    "hearing",
    "*urgent*",
    "/note/",
    "=code=",
    "[1/3]",
    "https://example.org/page",
    "[[id:0a1b2c3d][see this]]"
  };

  private static final String[] DAYS = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

  private final SplittableRandom random;
  private final int lines;
  private final StringBuilder out = new StringBuilder();
  private int written;

  private SyntheticAgenda(int lines, int seed) {
    this.random = new SplittableRandom(seed);
    this.lines = lines;
  }

  static String ofLines(int lines) {
    return new SyntheticAgenda(lines, lines).write("bench");
  }

  /** Returns one of the files of a workspace: another text and another category for each number. */
  static String ofLines(int lines, int number) {
    return new SyntheticAgenda(lines, number).write("bench" + number);
  }

  private String write(String category) {
    line("#+title: Synthetic agenda");
    line("#+CATEGORY: " + category);
    while (written < lines) {
      entry();
    }
    return out.toString();
  }

  private void entry() {
    int level = random.nextInt(8) == 0 ? random.nextInt(1, 6) : random.nextInt(3, 5);
    boolean task = random.nextInt(4) > 0;
    boolean done = random.nextInt(3) > 0;
    StringBuilder headline = new StringBuilder("*".repeat(level)).append(' ');
    if (task) {
      headline.append(done ? "DONE " : "TODO ");
    }
    if (random.nextInt(8) == 0) {
      headline.append("[#A] ");
    }
    headline.append(words(3, 9));
    if (random.nextInt(3) == 0) {
      headline.append(" :work:proc\u00E9dure:");
    }
    line(headline.toString());
    if (task) {
      line(
          (done ? "CLOSED: " + stamp('[', true) + ' ' : "")
              + (random.nextInt(4) == 0 ? "DEADLINE: " + stamp('<', false) + ' ' : "")
              + "SCHEDULED: "
              + stamp('<', random.nextInt(3) == 0));
    }
    line(":PROPERTIES:");
    line(":ID:       " + Long.toHexString(random.nextLong()) + "-4a5b-8c9d");
    for (int i = random.nextInt(4); i > 0; i--) {
      line(":PROPERTY_" + i + ": " + words(1, 4));
    }
    line(":END:");
    if (random.nextInt(6) == 0) {
      logbook();
    }
    if (random.nextInt(3) > 0) {
      body();
    }
  }

  private void logbook() {
    line(":LOGBOOK:");
    line("CLOCK: " + stamp('[', true) + "--" + stamp('[', true) + " =>  1:47");
    for (int i = random.nextInt(1, 4); i > 0; i--) {
      line("- State \"DONE\"       from \"TODO\"       " + stamp('[', true) + " \\\\");
      line("  " + words(4, 10));
    }
    line(":END:");
  }

  private void body() {
    switch (random.nextInt(8)) {
      case 0, 1 -> {
        for (int i = random.nextInt(2, 6); i > 0; i--) {
          line("- [" + (random.nextBoolean() ? 'X' : ' ') + "] " + words(3, 9));
          if (random.nextInt(3) == 0) {
            line("  - " + words(3, 9));
          }
        }
      }
      case 2 -> {
        line("| name | amount |");
        line("|------+--------|");
        for (int i = random.nextInt(2, 6); i > 0; i--) {
          line("| " + words(1, 3) + " | " + random.nextInt(1_000) + " |");
        }
      }
      case 3 -> {
        line("#+begin_quote");
        line(words(6, 14));
        line("#+end_quote");
      }
      default -> {
        for (int i = random.nextInt(1, 5); i > 0; i--) {
          line(words(6, 14));
        }
      }
    }
    line("");
  }

  private String stamp(char opening, boolean time) {
    int day = random.nextInt(1, 29);
    return String.format(
        Locale.ROOT,
        "%c2026-%02d-%02d %s%s%c",
        opening,
        random.nextInt(1, 13),
        day,
        DAYS[day % 7],
        time ? String.format(Locale.ROOT, " %02d:%02d", random.nextInt(24), 15) : "",
        opening == '<' ? '>' : ']');
  }

  private String words(int least, int most) {
    StringBuilder text = new StringBuilder();
    for (int i = random.nextInt(least, most + 1); i > 0; i--) {
      text.append(text.isEmpty() ? "" : " ").append(WORDS[random.nextInt(WORDS.length)]);
    }
    return text.toString();
  }

  private void line(String text) {
    if (written < lines) {
      out.append(text).append('\n');
      written++;
    }
  }
}
