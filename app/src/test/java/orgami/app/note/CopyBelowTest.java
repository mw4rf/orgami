package orgami.app.note;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/** The text that has both, when the one of the file and the one that was typed have changed. */
class CopyBelowTest {
  private static FileOutline outline(String text) {
    return FileOutline.of(
        new SettingsReader(Preferences.DEFAULTS)
            .read(Path.of("/a.org").toAbsolutePath(), SourceText.of(text)));
  }

  private static Passage subtree(String body) {
    return Passage.subtree(
        new SelectedEntry(
            outline("* a\n" + body + "* z\n:PROPERTIES:\n:ID: z\n:END:\n").entries().getFirst()));
  }

  private static void assertBoth(String expected, String inFile, String mine) {
    assertEquals(new CopyBelow.Result.Text(expected), CopyBelow.of(subtree(inFile), mine));
  }

  @Test
  void theTypedTextIsBelowThatOfTheFileAfterABlankLine() {
    assertBoth("x\n\ny\n", "x\n", "y\n");
    assertBoth("x\n\ny\n", "x\n\n", "y\n");
    assertBoth("x\n\ny\n", "x\n", "y");
  }

  @Test
  void theChildEntriesAreBelowBothTexts() {
    assertBoth("x\n\ny\n** b\n1\n** b\n2\n", "x\n** b\n1\n", "y\n** b\n2\n");
  }

  @Test
  void whatIsTheSameIsThereOnce() {
    assertBoth("x\n** b\n** c\n", "x\n** b\n", "x\n** b\n** c\n");
    assertBoth("x\n** b\n", "x\n** b\n", "** b\n");
    assertBoth("y\n** b\n", "** b\n", "y\n** b\n");
  }

  @Test
  void linesEndAsInTheFile() {
    Passage inFile = Passage.subtree(new SelectedEntry(outline("* a\r\nx").entries().getFirst()));
    assertEquals(new CopyBelow.Result.Text("x\r\n\r\ny\r\n"), CopyBelow.of(inFile, "y"));
  }

  @Test
  void anIdentifierIsNeverThereTwice() {
    String child = "** b\n:PROPERTIES:\n:ID: %s\n:END:\n%s\n";
    assertEquals(
        new CopyBelow.Result.SameIdentifier(),
        CopyBelow.of(subtree(child.formatted("b", "1")), child.formatted("b", "2")));
    assertEquals(
        new CopyBelow.Result.SameIdentifier(),
        CopyBelow.of(subtree("x\n"), child.formatted("z", "2")));
    assertBoth(child.formatted("b", "1"), child.formatted("b", "1"), child.formatted("b", "1"));
  }

  @Test
  void theStartOfAFileAndAWholeFileAreNotThereTwice() {
    FileOutline file = outline("#+TODO: A | B\n* a\n");
    assertFalse(CopyBelow.isPossible(Passage.wholeFile(file)));
    assertFalse(CopyBelow.isPossible(Passage.beforeFirstHeadline(file)));
    assertTrue(CopyBelow.isPossible(subtree("x\n")));
  }

  @Test
  void whatIsWrittenToALogHasNoText() {
    assertFalse(CopyBelow.of(subtree("secret\n"), "secret too\n").toString().contains("secret"));
  }
}
