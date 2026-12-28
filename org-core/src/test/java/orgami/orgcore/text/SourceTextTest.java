package orgami.orgcore.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.LineEndings.Style;

class SourceTextTest {
  @Test
  void linesKeepTheirTerminators() {
    SourceText source = SourceText.of("ab\r\n\r\nc\rd\r\nlast");

    assertEquals(4, source.lineCount());
    assertEquals(new Span(0, 4), source.lineSpan(0));
    assertEquals(new Span(4, 6), source.lineSpan(1));
    assertEquals(new Span(6, 11), source.lineSpan(2));
    assertEquals(new Span(11, 15), source.lineSpan(3));
    assertEquals(2, source.lineContentEnd(0));
    assertEquals(4, source.lineContentEnd(1));
    assertEquals(9, source.lineContentEnd(2));
    assertEquals(15, source.lineContentEnd(3));
    assertThrows(IndexOutOfBoundsException.class, () -> source.lineStart(4));
  }

  /** Read from Emacs 32.0.50: the buffer of such a file shows the carriage returns. */
  @Test
  void carriageReturnBelongsToTheLineWhenEndingsAreMixed() {
    SourceText source = SourceText.of("a\r\nb\nc\r\n");

    assertEquals(2, source.lineContentEnd(0));
    assertEquals(4, source.lineContentEnd(1));
    assertEquals(7, source.lineContentEnd(2));
    assertEquals(new Span(0, 3), source.lineSpan(0));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "a", "\n", "\r", "\r\n", "a\n", "a\r\nbc\n\nd", "\n\n", "a\r"})
  void everyOffsetHasOnePosition(String text) {
    checkPositions(SourceText.of(text), "case");
  }

  @ParameterizedTest
  @MethodSource("orgami.orgcore.Fixtures#all")
  void everyOffsetOfTheFixturesHasOnePosition(String path) {
    checkPositions(Fixtures.source(path), path);
  }

  private static void checkPositions(SourceText source, String name) {
    int line = 0;
    int column = 0;
    for (int offset = 0; offset <= source.length(); offset++) {
      var expected = new TextPosition(line, column);
      assertEquals(expected, source.positionAt(offset), name + " at " + offset);
      assertEquals(offset, source.offsetOf(expected), name + " at " + offset);
      if (offset < source.length() && source.charAt(offset) == '\n') {
        line++;
        column = 0;
      } else {
        column++;
      }
    }
    assertThrows(IndexOutOfBoundsException.class, () -> source.positionAt(source.length() + 1));
  }

  @Test
  void positionsOutsideTheTextAreRejected() {
    SourceText closed = SourceText.of("ab\n");
    assertThrows(IndexOutOfBoundsException.class, () -> closed.offsetOf(new TextPosition(0, 3)));
    assertThrows(IndexOutOfBoundsException.class, () -> closed.offsetOf(new TextPosition(1, 1)));

    SourceText open = SourceText.of("ab");
    assertThrows(IndexOutOfBoundsException.class, () -> open.offsetOf(new TextPosition(0, 3)));
    assertThrows(IndexOutOfBoundsException.class, () -> open.offsetOf(new TextPosition(1, 0)));
  }

  @Test
  void lineEndingsAreCounted() {
    assertEquals(new LineEndings(0, 0, 0, false), SourceText.of("").lineEndings());
    assertEquals(new LineEndings(1, 2, 1, false), SourceText.of("a\nb\r\n\r\nc\rd").lineEndings());
    assertEquals(new LineEndings(1535, 0, 0, true), Fixtures.source(Fixtures.DEMO).lineEndings());
  }

  @Test
  void lineEndingStyle() {
    assertEquals(Style.NONE, SourceText.of("a\rb").lineEndings().style());
    assertEquals(Style.LF, SourceText.of("a\nb").lineEndings().style());
    assertEquals(Style.CRLF, SourceText.of("a\r\nb").lineEndings().style());
    assertEquals(Style.MIXED, SourceText.of("a\r\nb\n").lineEndings().style());
  }

  @Test
  void descriptionHasNoContent() {
    assertEquals("SourceText[length=7, lines=1]", SourceText.of("private").toString());
  }

  @Test
  void spanRejectsReversedBounds() {
    assertThrows(IllegalArgumentException.class, () -> new Span(2, 1));
    assertThrows(IllegalArgumentException.class, () -> new Span(-1, 1));
  }
}
