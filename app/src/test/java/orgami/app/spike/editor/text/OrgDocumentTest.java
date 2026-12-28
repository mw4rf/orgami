package orgami.app.spike.editor.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import orgami.app.spike.editor.text.OrgDocument.Edit;

class OrgDocumentTest {
  private final OrgDocument document = new OrgDocument();

  @BeforeEach
  void load() {
    document.load("zero\none\ntwo\nthree\nfour");
  }

  @Test
  void hidesTheLinesOfAFold() {
    document.fold(1, 3);

    assertEquals(3, document.rowCount());
    assertEquals(4, document.lineOfRow(2));
    assertEquals(1, document.rowOfLine(2));
    assertTrue(document.isHidden(3));
    assertFalse(document.isHidden(1));
    assertEquals("zero\none\ntwo\nthree\nfour", document.text());
    assertThrows(IllegalStateException.class, () -> replace(2, 0, 2, 1, ""));
  }

  @Test
  void keepsAFoldThatAnEditDoesNotCover() {
    document.fold(1, 3);

    replace(0, 0, 0, 0, "new\n");
    assertEquals(List.of(0, 1, 2, 5), shownLines());
    replace(2, 1, 2, 1, "\n");
    assertEquals("new\nzero\no\nne\ntwo\nthree\nfour", document.text());
    assertEquals(List.of(0, 1, 2, 3, 6), shownLines());
  }

  @Test
  void replacesTheHiddenLinesInsideARange() {
    document.fold(1, 3);

    replace(1, 1, 4, 1, "-");
    assertEquals("zero\no-our", document.text());
    undo();
    assertEquals("zero\none\ntwo\nthree\nfour", document.text());
  }

  @Test
  void joinsInsertionsUntilTheStepIsSealed() {
    replace(0, 4, 0, 4, "a");
    replace(0, 5, 0, 5, "\n");
    document.seal();
    replace(1, 0, 1, 0, "b");

    undo();
    assertEquals("zeroa\n", document.text().substring(0, 6));
    undo();
    assertEquals("zero\none\ntwo\nthree\nfour", document.text());
    assertNull(document.nextUndo());
  }

  @Test
  void undoesAndRedoesARandomSequence() {
    Random random = new Random(7);
    List<String> states = new ArrayList<>(List.of(document.text()));
    for (int i = 0; i < 300; i++) {
      TextPoint one = randomPoint(random);
      TextPoint two = randomPoint(random);
      String text = List.of("", "x", "a\nb", "\n").get(random.nextInt(4));
      boolean ordered = one.compareTo(two) <= 0;
      TextPoint end = document.replace(ordered ? one : two, ordered ? two : one, text);
      assertEquals(end, document.clamp(end));
      document.seal();
      states.add(document.text());
    }
    for (int i = states.size() - 2; i >= 0; i--) {
      undo();
      assertEquals(states.get(i), document.text());
    }
    for (int i = 1; i < states.size(); i++) {
      replay(document.nextRedo(), false);
      assertEquals(states.get(i), document.text());
    }
  }

  private TextPoint randomPoint(Random random) {
    int line = random.nextInt(document.lineCount());
    return new TextPoint(line, random.nextInt(document.line(line).length() + 1));
  }

  private void undo() {
    replay(document.nextUndo(), true);
  }

  private void replay(Edit edit, boolean undo) {
    TextPoint end = edit.start().after(edit.removed());
    document.replay(undo, () -> document.replace(edit.start(), end, edit.inserted()));
  }

  private void replace(int line, int column, int endLine, int endColumn, String text) {
    document.replace(new TextPoint(line, column), new TextPoint(endLine, endColumn), text);
  }

  private List<Integer> shownLines() {
    List<Integer> lines = new ArrayList<>();
    for (int row = 0; row < document.rowCount(); row++) {
      lines.add(document.lineOfRow(row));
    }
    return lines;
  }
}
