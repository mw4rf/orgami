package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.LineAges.Age;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.LineNumbers;

/** The ages of the lines: beside them, and with them while the text is written. */
@ExtendWith(HeadlessFx.class)
class LineAgesTest {
  private static final Age OLD = new Age("1", "12 Dec 2025", "Friday 12 December 2025");
  private static final Age RECENT = new Age("2", "3 weeks", "Three weeks ago");
  private static final Age TYPED = new Age("", "not committed yet", "Not committed yet");
  private static final String TEXT = "one\ntwo\nthree\nfour\nfive\n";

  private static LineAges ages(Age... lines) {
    return new LineAges(List.of(lines), TYPED);
  }

  private static EditorDriver show() {
    EditorDriver driver = EditorDriver.show(TEXT);
    driver.run(() -> {
      driver.editor.awaitAges();
      driver.editor.setAges(ages(OLD, OLD, RECENT, RECENT, OLD));
    });
    return driver;
  }

  /** The age of each line, by the first letter of its words. */
  private static String ages(EditorDriver driver) {
    return HeadlessFx.call(() ->
        IntStream.range(0, driver.editor.document().lineCount())
            .mapToObj(line -> driver.editor.ageOf(line).orElseThrow().text().substring(0, 1))
            .reduce("", String::concat));
  }

  private static List<String> shown(EditorDriver driver) {
    return HeadlessFx.call(
        () -> driver.editor.agesShown().stream().map(AgeLines.AgeNode::getText).toList());
  }

  @Test
  void anAgeIsAtTheFirstLineOfEachStretch() {
    EditorDriver driver = show();
    assertEquals("113311", ages(driver));
    assertEquals(List.of("12 Dec 2025", "3 weeks", "12 Dec 2025"), shown(driver));
    HeadlessFx.run(() -> {
      AgeLines.AgeNode second = driver.editor.agesShown().get(1);
      assertEquals("Three weeks ago", second.getAccessibleText());
      double middle = second.getBoundsInParent().getCenterY();
      // Beside the third line, all of which are as high.
      double top = driver.editor.agesShown().getFirst().getBoundsInParent().getCenterY();
      double last = driver.editor.agesShown().getLast().getBoundsInParent().getCenterY();
      assertEquals((last - top) / 2, middle - top, 1);
    });
    driver.run(driver.editor::clearAges);
    assertEquals(List.of(), shown(driver));
  }

  @Test
  void whatIsTypedIsNotCommittedAtOnceAndIsAgainWhatItWas() {
    EditorDriver driver = show();
    driver.moveTo(1, 3);
    driver.type("!");
    assertEquals("1n3311", ages(driver));
    assertEquals(
        List.of("12 Dec 2025", "not committed yet", "3 weeks", "12 Dec 2025"), shown(driver));
    driver.press(KeyCode.BACK_SPACE);
    assertEquals("113311", ages(driver));
    // A new line, at the end of one, before one, and within one.
    driver.press(KeyCode.ENTER);
    driver.type("x");
    assertEquals("11n3311", ages(driver));
    driver.replace(1, 3, 2, 1, "");
    assertEquals("113311", ages(driver));
    driver.replace(2, 0, 2, 0, "new\nlines\n");
    assertEquals("11nn3311", ages(driver));
    driver.replace(2, 0, 4, 0, "");
    assertEquals("113311", ages(driver));
    driver.replace(2, 2, 2, 2, "\n");
    assertEquals("11nn311", ages(driver));
    driver.replace(2, 2, 3, 0, "");
    assertEquals("113311", ages(driver));
    // Lines go, and what is around them stays.
    driver.replace(1, 0, 3, 0, "");
    assertEquals("1311", ages(driver));
    driver.run(driver.editor::undo);
    assertEquals("1", ages(driver).substring(0, 1));
    assertEquals("311", ages(driver).substring(3));
  }

  /** The answer comes later than what is typed while git is asked. */
  @Test
  void theAgesAreThoseOfTheLinesThatWereAskedFor() {
    EditorDriver driver = EditorDriver.show(TEXT);
    driver.run(driver.editor::awaitAges);
    driver.replace(0, 0, 0, 0, "zero\n");
    driver.replace(3, 0, 3, 5, "3");
    driver.run(() -> driver.editor.setAges(ages(OLD, OLD, RECENT, RECENT, OLD)));
    assertEquals("n11n311", ages(driver));
  }

  @Test
  void theAgesTheChangesAndTheNumbersAreBesideEachOther() {
    for (boolean page : new boolean[] {false, true}) {
      EditorDriver driver = EditorDriver.show("* One\ntwo\n* Three\nfour\n");
      driver.run(() -> {
        OrgMode mode = OrgMode.install(driver.editor, OrgSample.SETTINGS);
        driver.editor.setPage(page, null);
        mode.setPage(page);
        driver.editor.setLineNumbers(LineNumbers.ABSOLUTE);
        driver.editor.setMarks(LineMarks.of(Collections.nCopies(5, changed())).beside());
        driver.editor.awaitAges();
        driver.editor.setAges(ages(OLD, RECENT, OLD, TYPED));
      });
      HeadlessFx.run(() -> {
        List<Bounds> ages =
            driver.editor.agesShown().stream().map(node -> node.getBoundsInParent()).toList();
        assertEquals(4, ages.size());
        double left =
            Stream.of(".change-mark", ".line-number")
                .flatMap(style -> driver.editor.lookupAll(style).stream())
                .filter(node -> node.isVisible())
                .mapToDouble(node -> node.getBoundsInParent().getMinX())
                .min()
                .orElseThrow();
        for (Bounds age : ages) {
          assertTrue(age.getMinX() >= 0 && age.getMaxX() <= left, age + " before " + left);
        }
      });
    }
  }

  private static LineMarks.Mark changed() {
    return new LineMarks.Mark(
        Optional.of(LineMarks.Kind.CHANGED), false, List.of(), List.of(), List.of());
  }
}
