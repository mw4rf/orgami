package orgami.app.editor.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.text.BreakIterator;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.editor.text.Boundaries.Range;

class BoundariesTest {
  private static final String ASTRONAUT = "👩🏽‍🚀";
  private static final String FLAGS = "🇫🇷🇩🇪";

  static List<List<String>> clusters() {
    return List.of(
        List.of("a", "b"),
        List.of("e\u0301", "x", "o\u0308\u0323"),
        List.of("a", ASTRONAUT, "b", "👍🏿"),
        List.of("🇫🇷", "🇩🇪", "🇪🇺"),
        List.of("\ud83d", "a", "\ude00", "b"),
        List.of("한", "국", "ש", "ל", "\t", "|"),
        List.of("\r", "\r", "x"));
  }

  @ParameterizedTest
  @MethodSource("clusters")
  void aClusterIsOneStepInBothDirections(List<String> clusters) {
    String line = String.join("", clusters);
    int column = 0;
    for (String cluster : clusters) {
      int next = column + cluster.length();
      assertEquals(next, Boundaries.nextCluster(line, column));
      assertEquals(column, Boundaries.previousCluster(line, next));
      for (int inside = column; inside < next; inside++) {
        assertEquals(column, Boundaries.snap(line, inside));
      }
      column = next;
    }
    assertEquals(line.length(), Boundaries.nextCluster(line, line.length()));
    assertEquals(0, Boundaries.previousCluster(line, 0));
  }

  @Test
  void clustersAreFoundFarInALongLine() {
    String line = "x".repeat(50_000) + FLAGS + "y".repeat(50_000);
    assertEquals(50_004, Boundaries.nextCluster(line, 50_000));
    assertEquals(50_004, Boundaries.previousCluster(line, 50_008));
  }

  @Test
  void wordsEndWhereLettersDo() {
    String line = "  * TODO Water, the plantes d'été  ";
    assertEquals(8, Boundaries.wordEnd(line, 0));
    assertEquals(14, Boundaries.wordEnd(line, 8));
    assertEquals(14, Boundaries.wordEnd(line, 10));
    assertEquals(4, Boundaries.wordStart(line, 8));
    assertEquals(4, Boundaries.wordStart(line, 6));
    assertEquals(-1, Boundaries.wordStart(line, 4));
    assertEquals(-1, Boundaries.wordEnd(line, line.length() - 2));
    assertEquals(line.length() - 2, Boundaries.wordEnd(line, line.length() - 4));
  }

  @Test
  void aDoubleClickSelectsAWordTheBlanksOrASign() {
    String line = "one  two, x";
    assertEquals(new Range(0, 3), Boundaries.wordAt(line, 1));
    assertEquals(new Range(3, 5), Boundaries.wordAt(line, 4));
    assertEquals(new Range(5, 8), Boundaries.wordAt(line, 5));
    assertEquals(new Range(8, 9), Boundaries.wordAt(line, 8));
    assertEquals(new Range(10, 11), Boundaries.wordAt(line, 11));
    assertEquals(new Range(0, 0), Boundaries.wordAt("", 0));
  }

  /** The places are those of the whole line, however long it is and wherever it is looked at. */
  @ParameterizedTest
  @ValueSource(strings = {"🇫🇷", "👨‍👩‍👧", "e\u0301\u0323", "𝔘", "ש", "漢"})
  void aLongLineHasTheSamePlacesAsAShortOne(String cluster) {
    for (String before : List.of("", "a", "🇫")) {
      String line = before + cluster.repeat(1500);
      BreakIterator breaks = BreakIterator.getCharacterInstance(Locale.ROOT);
      breaks.setText(line);
      for (int column = 0; column <= line.length(); column++) {
        int start = breaks.isBoundary(column) ? column : breaks.preceding(column);
        int end = breaks.isBoundary(column) ? column : breaks.following(column);
        assertEquals(start, Boundaries.snap(line, column));
        assertEquals(end, Boundaries.snapForward(line, column));
        if (column < line.length()) {
          assertEquals(breaks.following(column), Boundaries.nextCluster(line, column));
        }
      }
    }
  }
}
