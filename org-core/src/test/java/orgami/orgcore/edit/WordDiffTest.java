package orgami.orgcore.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Random;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.WordDiff.Change;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

class WordDiffTest {
  private static final String[] PIECES = {
    "a",
    "b",
    "word",
    " ",
    "  ",
    "\t",
    "\n",
    "\n",
    "\r\n",
    "\r",
    "-",
    "12",
    "\u6F22\u5B57",
    "\uD83D\uDE00",
    "e\u0301",
    "\u00E9",
    ".",
    "one two three\n"
  };

  @Test
  void showsTheWordsThatChange() {
    assertEquals("", show("a b\n", "a b\n"));
    assertEquals(
        "the {quick>slow} brown fox\n", show("the quick brown fox\n", "the slow brown fox\n"));
    assertEquals("* {TODO>DONE} a\n", show("* TODO a\n", "* DONE a\n"));
    assertEquals("<2026-01-{12 Mon>15 Thu}>\n", show("<2026-01-12 Mon>\n", "<2026-01-15 Thu>\n"));
    assertEquals("a {>b }c\n", show("a c\n", "a b c\n"));
    assertEquals("one\n{>two\n}three\n", show("one\nthree\n", "one\ntwo\nthree\n"));
    assertEquals("one\n{two\n>}three\n", show("one\ntwo\nthree\n", "one\nthree\n"));
    assertEquals("{>a}", show("", "a"));
    assertEquals("{a>}", show("a", ""));
  }

  @Test
  void aNewLineAfterAChangedOneIsNotMixedWithIt() {
    assertEquals("* {TODO>DONE} a\n{>CLOSED: x\n}", show("* TODO a\n", "* DONE a\nCLOSED: x\n"));
  }

  /** A paragraph filled again: only the ends of its lines change. */
  @Test
  void linesMayBreakElsewhere() {
    assertEquals(
        "alpha beta{\n> }gamma{ >\n}delta\n",
        show("alpha beta\ngamma delta\n", "alpha beta gamma\ndelta\n"));
  }

  @Test
  void linesWithLittleInCommonAreReplaced() {
    assertEquals(
        "{alpha beta, gamma delta\n>some other line, epsilon\n}",
        show("alpha beta, gamma delta\n", "some other line, epsilon\n"));
    // The short word in the middle is the same by chance.
    assertEquals(
        "start of a line, {alpha the gamma>delta the omega}, and its end\n",
        show(
            "start of a line, alpha the gamma, and its end\n",
            "start of a line, delta the omega, and its end\n"));
  }

  @Test
  void theEndsOfLinesAreBytes() {
    assertEquals("a{\n>\r\n}", show("a\n", "a\r\n"));
    assertEquals("a{>\n}", show("a", "a\n"));
    assertEquals("a{\n>}", show("a\n", "a"));
  }

  @Test
  void countsTheStretchesOfLines() {
    assertEquals(0, diff("a\nb\n", "a\nb\n").passages());
    assertEquals(2, diff("a b\nc\nd\ne\n", "x b\nc\nd f\ng\ne\n").passages());
  }

  @Test
  void aPartIsComparedWithAPart() {
    WordDiff diff =
        WordDiff.between(
            SourceText.of("x\none two\ny"),
            new Span(2, 10),
            SourceText.of("one ten\n"),
            new Span(0, 8));
    assertEquals(new Change(new Span(6, 9), new Span(4, 7)), diff.changes().getFirst());
    assertEquals(1, diff.changes().size());
  }

  @Test
  void theOldTextCanBeReadBack() {
    for (int seed = 0; seed < 20_000; seed++) {
      Random random = new Random(seed);
      String before = text(random, random.nextInt(30));
      String after =
          random.nextBoolean() ? text(random, random.nextInt(30)) : edited(random, before);
      WordDiff diff = diff(before, after);

      assertEquals(before, readBack(diff, before, after), "seed " + seed);
      assertEquals(before.equals(after), diff.changes().isEmpty(), "seed " + seed);
      assertEquals(before.equals(after), diff.passages() == 0, "seed " + seed);
      int old = -1;
      int now = -1;
      for (Change change : diff.changes()) {
        assertTrue(change.before().start() > old && change.after().start() > now, "seed " + seed);
        old = change.before().end();
        now = change.after().end();
        for (Span span : new Span[] {change.after(), change.before()}) {
          String text = span == change.after() ? after : before;
          assertTrue(isWhole(text, span.start()) && isWhole(text, span.end()), "seed " + seed);
        }
      }
    }
  }

  private static boolean isWhole(String text, int at) {
    if (at == 0 || at == text.length()) {
      return true;
    }
    char left = text.charAt(at - 1);
    char right = text.charAt(at);
    return !Character.isSurrogatePair(left, right)
        && !(left == '\r' && right == '\n')
        && right != '\u0301';
  }

  /** The shortest list of changes, against the plain table. */
  @Test
  void theAlignmentIsTheLongest() {
    for (int seed = 0; seed < 5_000; seed++) {
      Random random = new Random(seed);
      int[] before = random.ints(random.nextInt(12), 0, 4).toArray();
      int[] after = random.ints(random.nextInt(12), 0, 4).toArray();
      int[][] common = new int[before.length + 1][after.length + 1];
      for (int i = before.length - 1; i >= 0; i--) {
        for (int j = after.length - 1; j >= 0; j--) {
          common[i][j] =
              before[i] == after[j]
                  ? common[i + 1][j + 1] + 1
                  : Math.max(common[i + 1][j], common[i][j + 1]);
        }
      }
      int differences = before.length + after.length - 2 * common[0][0];

      int[] matches = Alignment.within(before, after, differences).orElseThrow();
      check(before, after, matches, seed);
      assertEquals(
          common[0][0], Arrays.stream(matches).filter(m -> m >= 0).count(), "seed " + seed);
      if (differences > 0) {
        assertTrue(Alignment.within(before, after, differences - 1).isEmpty(), "seed " + seed);
      }
      check(before, after, Alignment.stepwise(before, after, 1 + random.nextInt(3)), seed);
    }
  }

  private static void check(int[] before, int[] after, int[] matches, int seed) {
    int last = -1;
    for (int i = 0; i < before.length; i++) {
      if (matches[i] >= 0) {
        assertTrue(matches[i] > last && before[i] == after[matches[i]], "seed " + seed);
        last = matches[i];
      }
    }
  }

  /** Two large texts with nothing in common, and one in which every line changes. */
  @Test
  void theTimeIsLimited() {
    Random random = new Random(1);
    String before = text(random, 200_000);
    String after = text(random, 200_000);
    long start = System.nanoTime();
    WordDiff diff = diff(before, after);
    long millis = (System.nanoTime() - start) / 1_000_000;
    assertEquals(before, readBack(diff, before, after));
    assertTrue(millis < 10_000, millis + " ms");
  }

  private static WordDiff diff(String before, String after) {
    return WordDiff.between(SourceText.of(before), SourceText.of(after));
  }

  private static String readBack(WordDiff diff, String before, String after) {
    StringBuilder text = new StringBuilder();
    int at = 0;
    for (Change change : diff.changes()) {
      text.append(after, at, change.after().start());
      text.append(before, change.before().start(), change.before().end());
      at = change.after().end();
    }
    return text.append(after, at, after.length()).toString();
  }

  /** The new text with each change as {@code {old>new}}; nothing if there is none. */
  private static String show(String before, String after) {
    WordDiff diff = diff(before, after);
    StringBuilder text = new StringBuilder();
    int at = 0;
    for (Change change : diff.changes()) {
      text.append(after, at, change.after().start())
          .append('{')
          .append(before, change.before().start(), change.before().end())
          .append('>')
          .append(after, change.after().start(), change.after().end())
          .append('}');
      at = change.after().end();
    }
    return at == 0 && diff.changes().isEmpty() ? "" : text.append(after.substring(at)).toString();
  }

  private static String text(Random random, int pieces) {
    return random
        .ints(pieces, 0, PIECES.length)
        .mapToObj(piece -> PIECES[piece])
        .collect(Collectors.joining());
  }

  private static String edited(Random random, String text) {
    int cut = text.isEmpty() ? 0 : random.nextInt(text.length());
    while (!isWhole(text, cut)) {
      cut--;
    }
    return text.substring(0, cut) + text(random, 1 + random.nextInt(3)) + text.substring(cut);
  }
}
