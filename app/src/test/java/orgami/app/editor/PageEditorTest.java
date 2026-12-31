package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** The text written as on a page: marks without width, signs in the place of characters. */
@ExtendWith(HeadlessFx.class)
class PageEditorTest {
  /** Invented. */
  private static final String TEXT =
      """
      #+title: House by the lake
      The scaffold is *up* on the south side, and the first beams of the roof
      are there. See also [[*Choose the tiles][the tiles]] and [[Visit]].

      Another one with ~code~ and /care/, [[https://example.org/a/long/address]].
      #+begin_quote
      The light comes from the lake in the morning, so
      the large window stays where it is.
      #+end_quote
      * Observations
      The floor of the kitchen is /two centimetres/ too low.
      * TODO To check                                              :house:
      SCHEDULED: <2026-12-02 Wed 09:30>
      :PROPERTIES:
      :CUSTOM_ID: visit
      :END:
      - [X] Way to the yard
      - [ ] Height of the rails
        and of the *stairs*
        - deeper
      1. [ ] Numbered
      2. Two
      - Term :: what it is
      #+begin_src sh
      ls -l
      echo one
      #+end_src
      | a | b |
      |---+---|
      | 1 | 2 |
      ** Deeper
      -----
      Last words.
      """;

  private EditorDriver driver;

  private void open(String text) {
    driver = EditorDriver.show("");
    HeadlessFx.run(() -> {
      OrgMode mode = OrgMode.install(driver.editor, OrgSample.SETTINGS);
      driver.editor.load(text);
      driver.editor.setPage(true, null);
      mode.setPage(true);
    });
    HeadlessFx.awaitLayout(driver.scene);
  }

  private static double widthOf(RowView row, String text) {
    return EditorDriver.runs(row)
        .filter(run -> run.getText().equals(text))
        .mapToDouble(run -> run.getLayoutBounds().getWidth())
        .findFirst()
        .orElseThrow();
  }

  private double widthIn(int line, String text) {
    RowView row =
        driver.rows().stream().filter(one -> one.line() == line).findFirst().orElseThrow();
    return HeadlessFx.call(() -> widthOf(row, text));
  }

  /** What has no fold: the keys go over the lines of one. */
  private static final String UNFOLDED = TEXT.replaceAll("(?s):PROPERTIES:.*:END:\\n", "");

  @Test
  void marksHaveNoRoomButOnTheLineOfTheCaret() {
    open("First.\n\nSome *bold* words.\n");
    driver.moveTo(0, 2);
    assertEquals(0, widthIn(2, "*"), 0.5);
    driver.moveTo(2, 0);
    assertTrue(widthIn(2, "*") > 2);
    // A selection that has something of the line shows them too.
    driver.moveTo(0, 0);
    assertEquals(0, widthIn(2, "*"), 0.5);
    driver.select(0, 0, 2, 3);
    assertTrue(widthIn(2, "*") > 2);
  }

  @Test
  void theArrowsReachEveryPlaceAndACopyIsTheText() {
    String text = UNFOLDED;
    open(text);
    driver.moveTo(0, 0);
    for (int offset = 0; offset < text.length(); offset++) {
      int expected = offset;
      TextPoint caret = driver.caret();
      assertEquals(expected, HeadlessFx.call(() -> driver.editor.document().offsetOf(caret)));
      driver.press(KeyCode.RIGHT);
    }
    driver.run(driver.editor::selectAll);
    assertEquals(text, driver.selectedText());
  }

  @Test
  void upAndDownGoThroughEveryLine() {
    open(UNFOLDED);
    driver.moveTo(0, 0);
    int lines = UNFOLDED.split("\n", -1).length;
    for (int i = 0; i < 2 * lines && driver.caret().line() < lines - 1; i++) {
      int before = driver.caret().line();
      int below = HeadlessFx.call(() -> driver.editor.viewport().lastLineWith(before)) + 1;
      driver.press(KeyCode.DOWN);
      int now = driver.caret().line();
      assertTrue(now >= before && now <= below, before + " to " + now);
    }
    assertEquals(lines - 1, driver.caret().line());
  }

  @Test
  void image() {
    open(TEXT);
    driver.moveTo(1, 0);
    Snapshots.save("page-editor", driver.scene);
    driver.moveTo(11, 10);
    Snapshots.save("page-editor-heading", driver.scene);
    driver.moveTo(17, 12);
    driver.run(() -> driver.editor.scrollByPixels(400));
    Snapshots.save("page-editor-end", driver.scene);
  }
}
