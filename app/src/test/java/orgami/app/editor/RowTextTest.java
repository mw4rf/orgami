package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

class RowTextTest {
  private static TextDocument document(String text) {
    TextDocument document = new TextDocument();
    document.load(text);
    return document;
  }

  @Test
  void everyPlaceOfTheLinesIsOneOfTheRowAndBack() {
    for (String text :
        new String[] {
          "above\none two\n  three\n\nfour \uD83D\uDE00\u0001\nbelow",
          "above\r\none two\r\n  three\r\n\r\nfour \uD83D\uDE00\u0001\r\nbelow",
          "above\none two\r\n  three\n\r\nfour \uD83D\uDE00\u0001\nbelow"
        }) {
      TextDocument document = document(text);
      RowText row = RowText.of(document, 1, 4);
      assertEquals("one two   three  four \uD83D\uDE00\u2401", row.shown());
      assertEquals(row.length(), row.shown().length());
      int place = 0;
      for (int line = 1; line <= 4; line++) {
        assertEquals(place, row.start(line));
        assertTrue(row.has(line));
        for (int column = 0; column <= document.line(line).length(); column++) {
          TextPoint point = new TextPoint(line, column);
          assertEquals(place, row.place(point));
          assertEquals(point, row.point(place));
          assertEquals(line, row.lineOf(place));
          place++;
        }
      }
      assertEquals(place - 1, row.length());
      assertFalse(row.has(0));
      assertFalse(row.has(5));
    }
  }

  @Test
  void aRowOfOneLineHasTheColumnsOfTheLine() {
    RowText row = RowText.of(document("one\ntwo"), 1, 1);
    assertEquals("two", row.shown());
    for (int column = 0; column <= 3; column++) {
      assertEquals(new TextPoint(1, column), row.point(column));
      assertEquals(column, row.place(new TextPoint(1, column)));
    }
  }

  @Test
  void theSameTextIsTheSameLinesWhateverTheirNumbers() {
    TextDocument document = document("one\ntwo\nthree");
    RowText before = RowText.of(document, 1, 2);
    TextPoint start = TextPoint.START;
    document.replace(start, start, "more\n", Selection.at(start));
    assertTrue(before.isSameText(RowText.of(document, 2, 2)));
    assertTrue(before.isTextOf(document, 2, 2));
    assertFalse(before.isTextOf(document, 2, 1));
    TextPoint last = document.endOf(3);
    document.replace(last, last, "!", Selection.at(last));
    assertFalse(before.isSameText(RowText.of(document, 2, 2)));
    assertFalse(before.isTextOf(document, 2, 2));
    assertFalse(before.toString().contains("two"), "no text in a log");
  }
}
