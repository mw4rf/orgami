package orgami.app.note;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class InsertedLinesTest {
  private static OptionalInt now(String before, String after, int offset) {
    return InsertedLines.between(before, after)
        .map(lines -> lines.now(offset))
        .orElseGet(OptionalInt::empty);
  }

  @ParameterizedTest
  @CsvSource({
    // Something was removed, replaced, added within a line or added twice.
    "'a\nb\n', 'a\n'",
    "'a\nb\n', 'a\nb\n'",
    "'a\nb\n', 'a\nc\nd\n'",
    "'a\nb\n', 'a\nxb\n'",
    "'a\nb\n', 'a\nbx\n'",
    "'a\nb\n', 'x\na\ny\nb\n'",
    "'a',      'a b'"
  })
  void anotherChangeThanLinesThatAreAddedHasNoPlaces(String before, String after) {
    assertEquals(Optional.empty(), InsertedLines.between(before, after));
  }

  @Test
  void aLineBreakThatWasMissingIsPartOfIt() {
    assertEquals(OptionalInt.of(3), now("a\nb", "a\nb\nx", 3));
    assertEquals(OptionalInt.of(1), now("a\nb", "a\nb\nx", 1));
  }

  /** A first character that is the same does not cut the line. */
  @Test
  void theLinesAreWholeOnes() {
    assertEquals(OptionalInt.of(5), now("a\n:b\n", "a\n:x\n:b\n", 2));
    assertEquals(OptionalInt.of(6), now("a\n:b\n", "a\n:x\n:b\n", 3));
  }

  @Test
  void betweenEqualLinesItIsNotCertain() {
    String before = "a\nx\nb\n";
    String after = "a\nx\nx\nb\n";
    assertEquals(OptionalInt.of(1), now(before, after, 1));
    assertEquals(OptionalInt.empty(), now(before, after, 2));
    assertEquals(OptionalInt.empty(), now(before, after, 3));
    assertEquals(OptionalInt.of(6), now(before, after, 4));
  }

  /** A place that is told is the right one, and it is told whenever the new lines are new. */
  @Test
  void everyPlaceKeepsWhatIsAroundIt() {
    Random random = new Random(7);
    int told = 0;
    for (int run = 0; run < 5_000; run++) {
      List<String> lines =
          IntStream.range(0, random.nextInt(6))
              .mapToObj(_ -> List.of("a\n", ":\n", ":PROPERTIES:\n", "\n").get(random.nextInt(4)))
              .toList();
      int at = random.nextInt(lines.size() + 1);
      boolean fresh = random.nextBoolean();
      String added = fresh ? ":PROPERTIES:\n:ID: new\n:END:\n" : "a\n";
      String above = lines.stream().limit(at).collect(Collectors.joining());
      String below = lines.stream().skip(at).collect(Collectors.joining());
      String before = above + below;
      for (int offset = 0; offset <= before.length(); offset++) {
        OptionalInt now = now(before, above + added + below, offset);
        if (now.isEmpty()) {
          assertTrue(!fresh || below.startsWith(":PROPERTIES:\n"));
          continue;
        }
        told++;
        assertEquals(offset < above.length() ? offset : offset + added.length(), now.getAsInt());
      }
    }
    assertTrue(told > 10_000);
  }

  /** A write ends the last line, which is a second change after every place. */
  @Test
  void theBreakOfTheLastLineIsNoOtherChange() {
    for (String end : java.util.List.of("\n", "\r\n")) {
      InsertedLines lines =
          InsertedLines.between("a" + end + "bc", "a" + end + "x" + end + "bc" + end).orElseThrow();
      int start = 1 + end.length();
      assertEquals(java.util.OptionalInt.of(1), lines.now(1));
      assertEquals(java.util.OptionalInt.of(start + start), lines.now(start));
      assertEquals(java.util.OptionalInt.of(start + start + 2), lines.now(start + 2));
    }
    assertEquals(java.util.Optional.empty(), InsertedLines.between("a\nbc", "a\nx\nbd\n"));
    assertEquals(java.util.Optional.empty(), InsertedLines.between("a\nbc", "a\nx\nbc\n\ny"));
  }
}
