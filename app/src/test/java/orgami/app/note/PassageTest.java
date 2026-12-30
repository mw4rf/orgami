package orgami.app.note;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/** Which text of a file is the one that was opened, once the file has changed. */
class PassageTest {
  private static FileOutline outline(String text) {
    return FileOutline.of(
        new SettingsReader(Preferences.DEFAULTS)
            .read(Path.of("/a.org").toAbsolutePath(), SourceText.of(text)));
  }

  private static Passage subtree(String text, String title) {
    return Passage.subtree(
        new SelectedEntry(
            outline(text).entries().stream()
                .filter(entry -> entry.title().equals(title))
                .findFirst()
                .orElseThrow()));
  }

  private static Optional<String> found(Passage passage, String now) {
    return passage.in(outline(now)).map(Passage::text);
  }

  @Test
  void anEntryIsFoundWhereItHasMoved() {
    Passage passage = subtree("* a\n1\n* b\n2\n", "b");
    assertEquals(Optional.of("2\n"), found(passage, "* b\n2\n* c\n* a\n1\n"));
    assertEquals(Optional.of("3\n"), found(passage, "* a\n1\n* b\n3\n"));
  }

  @Test
  void anotherEntryIsNeverTakenForOneThatIsGone() {
    Passage passage = subtree("* a\n1\n* b\n2\n* c\n3\n", "b");
    assertEquals(Optional.empty(), found(passage, "* a\n1\n* c\n3\n"));
    assertEquals(Optional.empty(), found(passage, ""));
    assertEquals(Optional.empty(), found(passage, "* c\n3\n* a\n1\n* d\n4\n"));
  }

  @Test
  void twoThatCannotBeToldApartAreNone() {
    Passage passage = subtree("* a\n1\n* b\n2\n", "b");
    assertEquals(Optional.empty(), found(passage, "* b\n5\n* a\n1\n* b\n6\n"));
  }

  @Test
  void anIdentifierIsFollowedAndNothingElse() {
    String entry = "* %s\n:PROPERTIES:\n:ID: %s\n:END:\n%s\n";
    Passage passage = subtree(entry.formatted("b", "one", "2"), "b");
    assertTrue(
        passage
            .in(outline("* b\n" + entry.formatted("other", "one", "9")))
            .orElseThrow()
            .text()
            .contains("9"));
    assertEquals(Optional.empty(), found(passage, entry.formatted("b", "two", "2")));
  }

  @Test
  void aWholeFileIsAlwaysThere() {
    assertEquals(Optional.of("* c\n"), found(Passage.wholeFile(outline("* a\n")), "* c\n"));
    assertEquals(
        Optional.of("y\n"), found(Passage.beforeFirstHeadline(outline("x\n* a\n")), "y\n* b\n"));
  }

  @Test
  void theEndsOfTheLinesDoNotMakeAnotherText() {
    Passage passage = subtree("* a\r\nx\r\ny\r\n", "a");
    assertTrue(passage.holds("x\ny"));
    assertFalse(passage.holds("x\ny\n\n"));
    assertFalse(passage.holds("x"));
    assertFalse(passage.holds(""));
  }

  @Test
  void whatIsWrittenToALogHasNoText() {
    assertFalse(subtree("* secret\nsecret\n", "secret").toString().contains("secret"));
  }
}
