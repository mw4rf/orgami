package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;
import static orgami.app.editor.KeyStroke.Modifier.SHORTCUT;

import java.util.List;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

/** The events that the platform sends for dead keys, composition and the emoji picker. */
@ExtendWith(HeadlessFx.class)
class EditorInputMethodTest {
  private static final String TEXT = "first\nlast line";

  private EditorDriver driver;
  private EditorControl editor;

  private void show(String text) {
    driver = EditorDriver.show(text);
    editor = driver.editor;
  }

  /** A dead key: the accent is composed, then the letter is committed. */
  @Test
  void theDocumentGetsTheCommittedTextOnly() {
    show(TEXT);
    driver.moveTo(1, 4);

    driver.compose("^", "");
    assertEquals(List.of("first", "last^ line"), driver.displayed());
    assertEquals(TEXT, driver.text());
    assertFalse(canUndo());
    driver.compose("", "ê");
    assertEquals("first\nlastê line", driver.text());
    assertEquals(List.of("first", "lastê line"), driver.displayed());
    assertEquals(new TextPoint(1, 5), driver.caret());

    driver.compose("に", "");
    driver.compose("にほ", "");
    assertEquals("first\nlastê line", driver.text());
    driver.compose("", "日本");
    assertEquals("first\nlastê日本 line", driver.text());

    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals("first\nlastê line", driver.text(), "a long composition is a step of its own");
    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals(TEXT, driver.text());
  }

  @Test
  void aCancelledCompositionLeavesNoTrace() {
    show(TEXT);
    driver.select(1, 0, 1, 4);

    driver.compose("´", "");
    assertEquals(List.of("first", "last´ line"), driver.displayed());
    driver.compose("", "");
    assertEquals(TEXT, driver.text());
    assertFalse(canUndo());
    assertEquals(new Selection(new TextPoint(1, 0), new TextPoint(1, 4)), driver.selection());

    driver.compose("´", "");
    driver.compose("", "é");
    assertEquals("first\né line", driver.text(), "it replaces the selection when committed");
  }

  /** An input method may commit a first clause and go on composing the rest in the same event. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void anEventMayCommitAClauseAndComposeTheRest(boolean commitTheRest) {
    show(TEXT);
    driver.select(1, 0, 1, 4);
    driver.compose("にほんごを", "");

    driver.compose("ごを", "日本");
    assertEquals("first\n日本 line", driver.text());
    assertEquals(List.of("first", "日本ごを line"), driver.displayed());
    assertEquals(new TextPoint(1, 2), driver.caret());
    assertTrue(canUndo());

    driver.compose("", commitTheRest ? "語を" : "");
    String expected = commitTheRest ? "first\n日本語を line" : "first\n日本 line";
    assertEquals(expected, driver.text());
    assertEquals(expected.lines().toList(), driver.displayed());

    // One step, both clauses being of one composition.
    driver.press(KeyCode.Z, SHORTCUT);
    assertEquals(TEXT, driver.text());
    assertFalse(canUndo());
    driver.press(KeyCode.Z, SHORTCUT, SHIFT);
    assertEquals(expected, driver.text());
  }

  /** The caret of the input method moves inside the composed text. */
  @Test
  void theCaretIsWhereTheInputMethodSays() {
    show(TEXT);
    driver.moveTo(1, 0);
    double before = driver.caretBounds().getMinX();
    driver.compose("abc", "", 1);
    double one = driver.caretBounds().getMinX();
    driver.compose("abc", "", 3);
    double three = driver.caretBounds().getMinX();
    assertEquals(before + 3 * (one - before), three, 1);
    assertTrue(one > before);
    driver.compose("abc", "", -1);
    assertEquals(three, driver.caretBounds().getMinX(), "at the end if it is not said");
    assertEquals(new TextPoint(1, 0), driver.caret());
  }

  @Test
  void theClausesOfTheCompositionAreTold() {
    show("");
    driver.compose(
        List.of(
            new InputMethodTextRun("にほん", InputMethodHighlight.UNSELECTED_CONVERTED),
            new InputMethodTextRun("ごを", InputMethodHighlight.SELECTED_CONVERTED)),
        "",
        5);
    HeadlessFx.run(() -> {
      List<Text> runs = EditorDriver.runs(editor.viewport().shown().getFirst()).toList();
      assertEquals(List.of("にほん", "ごを"), runs.stream().map(Text::getText).toList());
      assertTrue(runs.stream().allMatch(Text::isUnderline));
      assertFalse(runs.get(0).getStyleClass().contains("composed-selected"));
      assertTrue(runs.get(1).getStyleClass().contains("composed-selected"));
    });
  }

  /** The list of candidates goes under the composed text, on the line where it wrapped. */
  @Test
  void theCandidatesArePlacedBesideTheText() {
    show("word ".repeat(100) + "\nlast");
    driver.moveTo(0, 300);
    driver.compose("にほん", "", 3);

    HeadlessFx.run(() -> {
      Rectangle2D caret = editor.viewport().caretBounds();
      Point2D bottom = editor.localToScreen(caret.getMinX(), caret.getMaxY());
      var requests = editor.getInputMethodRequests();
      assertEquals(bottom, requests.getTextLocation(3));
      Point2D start = requests.getTextLocation(0);
      assertEquals(bottom.getY(), start.getY());
      assertTrue(start.getX() < bottom.getX() - 10);
      assertTrue(bottom.getY() > 30, "not on the first line of the screen");
    });
    driver.compose("", "");
    driver.select(1, 0, 1, 3);
    assertEquals("las", HeadlessFx.call(() -> editor.getInputMethodRequests().getSelectedText()));
  }

  /** An emoji of the picker comes as committed text, without composition. */
  @Test
  void anEmojiIsOneCluster() {
    show("ab");
    driver.moveTo(0, 1);
    driver.compose("", "👩🏽‍🚀");
    assertEquals("a👩🏽‍🚀b", driver.text());
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("ab", driver.text());
  }

  @Test
  void loadingForgetsTheComposition() {
    show("ab");
    driver.compose("^", "");
    driver.run(() -> editor.load("new"));
    assertEquals(List.of("new"), driver.displayed());
  }

  private boolean canUndo() {
    return HeadlessFx.call(() -> editor.document().canUndo());
  }
}
