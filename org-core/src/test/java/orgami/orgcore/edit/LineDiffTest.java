package orgami.orgcore.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.LineDiff.Kind;
import orgami.orgcore.text.SourceText;

class LineDiffTest {
  @Test
  void showsWhatChanges() {
    LineDiff diff = diff("a\nb\nc\nd\n", "a\nx\nc\nd\ne\n");

    assertEquals("=a -b +x =c =d +e", show(diff));
    assertEquals("=a -b +x =c =d +e", show(diff.withContext(1)));
    assertEquals("-b +x +e", show(diff.withContext(0)));
    assertEquals("-b +x +e", show(diff.withContext(0)));
  }

  @Test
  void aChangeOfTerminatorIsAChange() {
    assertFalse(diff("a\n", "a\r\n").isEmpty());
    assertFalse(diff("a", "a\n").isEmpty());
    assertTrue(diff("a\n", "a\n").isEmpty());
  }

  @Test
  void eachSideCanBeReadBack() {
    for (int seed = 0; seed < 2_000; seed++) {
      Random random = new Random(seed);
      String before = text(random, random.nextInt(9));
      String after = text(random, random.nextInt(9));

      LineDiff diff = diff(before, after);

      assertEquals(before, side(diff, Kind.ADDED), "seed " + seed);
      assertEquals(after, side(diff, Kind.REMOVED), "seed " + seed);
    }
  }

  /** Too many comparisons: one block, and no long wait. */
  @Test
  void largeChangesAreOneBlock() {
    Random random = new Random(1);
    String before = text(random, 50_000);
    String after = "x\n" + text(random, 50_000) + "y\n";

    assertEquals(after, side(diff(before, after), Kind.REMOVED));
  }

  private static LineDiff diff(String before, String after) {
    return LineDiff.between(SourceText.of(before), SourceText.of(after));
  }

  private static String text(Random random, int lines) {
    return random
        .ints(lines, 0, 4)
        .mapToObj(i -> "abcd".charAt(i) + "\n")
        .collect(Collectors.joining());
  }

  private static String side(LineDiff diff, Kind without) {
    return diff.lines().stream()
        .filter(line -> line.kind() != without)
        .map(LineDiff.Line::text)
        .collect(Collectors.joining());
  }

  private static String show(LineDiff diff) {
    return diff.lines().stream()
        .map(line -> "=-+".charAt(line.kind().ordinal()) + line.text().strip())
        .collect(Collectors.joining(" "));
  }
}
