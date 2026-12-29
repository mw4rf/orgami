package orgami.engine.ical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ContentLinesTest {
  private static final int RUNS = 5_000;
  private static final long SEED = 20261202;

  /** Characters of one to four octets, and those that the format cares about. */
  private static final List<String> PIECES =
      List.of(
          "a", "z", " ", "é", "’", "漢", "🎉", "👩‍👧", "\\", ";", ",", ":", "\"", "\n", "\t", "n",
          "\\n");

  @Test
  void anyTextComesBack() {
    Random random = new Random(SEED);
    for (int run = 0; run < RUNS; run++) {
      String text = text(random);
      ContentLines lines = new ContentLines("");
      lines.addText("SUMMARY", text);

      List<String> physical = IcalendarRules.physicalLines(lines.toString());
      List<String> unfolded = IcalendarRules.unfold(physical);

      assertEquals(1, unfolded.size(), "run " + run);
      assertEquals(text, IcalendarRules.unescape(unfolded.getFirst().substring(8)), "run " + run);
      // No line is broken earlier than its next character requires.
      for (String line : physical.subList(0, physical.size() - 1)) {
        assertTrue(line.getBytes(StandardCharsets.UTF_8).length > 75 - 4, "run " + run);
      }
    }
  }

  @Test
  void anyListOfTextsStaysOneValueEach() {
    ContentLines lines = new ContentLines("");
    lines.addTexts("CATEGORIES", List.of("a", "b,c", "d;e"));

    assertEquals("CATEGORIES:a,b\\,c,d\\;e\r\n", lines.toString());
    assertEquals(List.of("a", "b,c", "d;e"), IcalendarRules.values("a,b\\,c,d\\;e"));
  }

  @Test
  void aLineOf75OctetsIsNotFolded() {
    ContentLines lines = new ContentLines("");
    lines.add("X", "a".repeat(73));
    lines.add("X", "a".repeat(74));
    lines.add("X", "a".repeat(72) + "é");

    assertEquals(
        "X:"
            + "a".repeat(73)
            + "\r\n"
            + "X:"
            + "a".repeat(73)
            + "\r\n a\r\n"
            + "X:"
            + "a".repeat(72)
            + "\r\n é\r\n",
        lines.toString());
  }

  @Test
  void whatHasNoSpellingIsLeftOut() {
    assertEquals("ab\tc", ContentLines.escape("a\u0000\u001B\u007F\u0085b\tc"));
    assertEquals("a\\nb\\nc\\nd", ContentLines.escape("a\r\nb\rc\nd"));
    assertEquals("a\uFFFDb", ContentLines.escape("a" + (char) 0xD800 + "b"));
  }

  private static String text(Random random) {
    StringBuilder text = new StringBuilder();
    int length = random.nextInt(120);
    for (int i = 0; i < length; i++) {
      text.append(PIECES.get(random.nextInt(PIECES.size())));
    }
    return text.toString();
  }
}
