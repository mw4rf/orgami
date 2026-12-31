package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.history.PassagePlace.Reason;
import orgami.app.history.PassagePlace.Result;
import orgami.engine.history.NoteChanges.Removed;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;

class PassagePlaceTest {
  private static final String BEFORE =
      "* House\nThe roof leaks.\nThe door is blue.\n\nThe wall is dry.\n* Garden\nA pond.\n";

  private static OrgFile read(String text) {
    return new SettingsReader(Preferences.DEFAULTS).read(Path.of("/a.org"), SourceText.of(text));
  }

  private static Comparison compare(String before, String version) {
    return Comparison.between(read(before), read(version));
  }

  /** Takes back all that a version has removed. */
  private static Result place(String before, String version, String today) {
    Comparison shown = compare(before, version);
    return PassagePlace.of(shown, shown.changes().removed(), read(today), "\n");
  }

  private static String apply(Result result, String today) {
    Result.Edits found = assertInstanceOf(Result.Edits.class, result);
    StringBuilder text = new StringBuilder(today);
    for (TextEdit edit : found.edits().reversed()) {
      text.replace(edit.start(), edit.end(), edit.replacement());
    }
    return text.toString();
  }

  private static void assertRefused(Reason reason, Result result) {
    assertEquals(new Result.None(reason), result);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "The roof leaks.\n",
        "The door is blue.\n",
        "The door is blue.\n\n",
        "The wall is dry.\n",
        "* Garden\nA pond.\n",
        "A pond.\n"
      })
  void linesGoBackBetweenThoseTheyStoodBetween(String gone) {
    String version = BEFORE.replace(gone, "");
    Result result = place(BEFORE, version, version);
    assertEquals(BEFORE, apply(result, version));
    Result.Edits edits = (Result.Edits) result;
    String back = BEFORE.substring(edits.back().start(), edits.back().end());
    assertEquals(gone.strip(), back.strip());
  }

  @Test
  void theRestOfTheNoteMayHaveChangedSince() {
    String version = BEFORE.replace("The roof leaks.\n", "");
    String today = "#+title: New\n* Before\n" + version.replace("A pond.", "Two ponds.");
    assertEquals(
        today.replace("* House\n", "* House\nThe roof leaks.\n"),
        apply(place(BEFORE, version, today), today));
  }

  @Test
  void aPlaceWhoseLinesHaveChangedIsNotGuessed() {
    String version = BEFORE.replace("The door is blue.\n", "");
    // The line before, the one after, and one that came between.
    for (String today :
        List.of(
            version.replace("The roof leaks.", "The roof is new."),
            version.replace("The wall is dry.", "The wall is wet."),
            version.replace("The roof leaks.\n", "The roof leaks.\nA window.\n"),
            version.replace("The roof leaks.\n\nThe wall is dry.\n", ""),
            BEFORE,
            "")) {
      assertRefused(Reason.CHANGED, place(BEFORE, version, today));
    }
  }

  @Test
  void theEndOfTheNoteIsAPlaceOnlyWhileTheNoteEndsThere() {
    String version = BEFORE.replace("* Garden\nA pond.\n", "");
    assertRefused(Reason.CHANGED, place(BEFORE, version, version + "* Shed\n"));
    String today = version.stripTrailing();
    assertEquals(BEFORE, apply(place(BEFORE, version, today), today));
  }

  @Test
  void aPartOfALineTakesThePlaceOfWhatWasWrittenInstead() {
    String version =
        BEFORE.replace("The roof leaks.", "The roof is new.").replace("* House", "* DONE House");
    String today = version + "More.\n";
    String line = today.replace("The roof is new.", "The roof leaks.");
    assertEquals(line, apply(place(BEFORE, version, today), today));
    assertRefused(
        Reason.CHANGED, place(BEFORE, version, today.replace("is new.", "is quite new.")));
  }

  @Test
  void aStateIsReplacedAndNotDoubled() {
    String before = "* TODO House\nText.\n";
    String version = before.replace("TODO", "DONE");
    assertEquals(before, apply(place(before, version, version), version));
  }

  @Test
  void aTextThatOnlyMovedIsNotTakenBack() {
    String before =
        "* A\nOne long text of A.\n* B\nOne long text of B.\n* C\nOne long text of C.\n";
    String version =
        "* B\nOne long text of B.\n* C\nOne long text of C.\n* A\nOne long text of A.\n";
    assertRefused(Reason.MOVED, place(before, version, version));
  }

  @Test
  void theLinesEndAsThoseOfToday() {
    String version = BEFORE.replace("The door is blue.\n", "");
    String today = version.replace("\n", "\r\n");
    Comparison shown = compare(BEFORE.replace("\n", "\r\n"), today);
    assertEquals(
        BEFORE.replace("\n", "\r\n"),
        apply(PassagePlace.of(shown, shown.changes().removed(), read(today), "\r\n"), today));
  }

  @Test
  void aLastLineWithoutEndGetsOne() {
    String before = "* A\nOne.\nTwo.";
    assertEquals(
        "* A\nOne.\nTwo.\n", apply(place(before, "* A\nOne.\n", "* A\nOne.\n"), "* A\nOne.\n"));
  }

  @Test
  void anEmptyVersionGivesAllBackToAnEmptyNote() {
    assertEquals(BEFORE, apply(place(BEFORE, "", ""), ""));
    assertRefused(Reason.CHANGED, place(BEFORE, "", "* Other\n"));
  }

  @Test
  void theIdentifiersOfAPassageAreFound() {
    assertEquals(
        List.of("a-1", "b 2"),
        PassagePlace.identifiers(
            "* A\n:PROPERTIES:\n:ID:       a-1\n:END:\nThe :ID: x\n** B\n:PROPERTIES:\r\n  :id: b 2 \r\n:END:\n"));
  }

  @Test
  void oneOfSeveralPassagesGoesBackAlone() {
    String version = BEFORE.replace("The roof leaks.\n", "").replace("A pond.\n", "");
    Comparison shown = compare(BEFORE, version);
    List<Removed> removed = shown.changes().removed();
    assertEquals(2, removed.size());
    assertEquals(
        BEFORE.replace("The roof leaks.\n", ""),
        apply(PassagePlace.of(shown, List.of(removed.getLast()), read(version), "\n"), version));
  }
}
