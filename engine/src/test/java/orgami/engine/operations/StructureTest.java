package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.store.EntryRef;

/** What moving and changing levels answer where no case of the oracle says it. */
class StructureTest {
  /** What orgami, and Emacs before its error, make of {@code demote-subtree-empty-headline}. */
  static final String EMPTY_HEADLINES = "** Walk\n*** \n**** \n";

  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Outcome NOTHING = new Outcome.NoChange();
  private static final NoteInput UNASKED = new NoteInput.Unasked();
  private static final String INDENTED = "format.adapt_indentation = true";

  private static OrgFile file(String preferences, String text) {
    return Harness.file(orgami.engine.Files.preferences(preferences), text);
  }

  private static Outcome outcome(Operation operation, String preferences, String text, int entry) {
    Preferences read = orgami.engine.Files.preferences(preferences);
    return operation.plan(
        new Situation(
            Harness.file(read, text),
            entry < 0 ? OptionalInt.empty() : OptionalInt.of(entry),
            read,
            NOW));
  }

  private static String written(Operation operation, String preferences, String text, int entry) {
    return assertInstanceOf(Outcome.Planned.class, outcome(operation, preferences, text, entry))
        .plan()
        .apply(file(preferences, text).document().source())
        .text()
        .text();
  }

  private static Outcome refused(Refusal reason, int offset) {
    return new Outcome.Refused(reason, offset);
  }

  private static Refile under(String text, int heading) {
    return new Refile(
        Optional.of(EntryRef.capture(file("", text).document(), heading)),
        RefilePlace.LAST,
        LogMode.NONE,
        UNASKED);
  }

  private static Refile toFirstLevel(RefilePlace place) {
    return new Refile(Optional.empty(), place, LogMode.NONE, UNASKED);
  }

  private static MovedSubtree moved(String text) {
    return MovedSubtree.of(file("", text), 0);
  }

  private static RefileAdd add(String moved, boolean underEntry, LogMode log, NoteInput note) {
    return new RefileAdd(moved(moved), underEntry, RefilePlace.LAST, log, note);
  }

  /** Oracle {@code demote-subtree-empty-headline}, which fails in Emacs. */
  @Test
  void demotesEmptyHeadlines() {
    OperationCase one = OperationCase.all().get("demote-subtree-empty-headline");
    for (String profile : one.profiles()) {
      Preferences preferences = Profiles.preferences(profile, one.settings());
      OrgFile file = Harness.file(preferences, one.files().get(OperationCase.INPUT));
      assertEquals(EMPTY_HEADLINES, one.expectedFiles(profile).get(OperationCase.INPUT));
      assertEquals(
          EMPTY_HEADLINES,
          assertInstanceOf(
                  Harness.Result.Written.class,
                  Harness.run(new Demote(true), file, 0, preferences, NOW))
              .after()
              .text());
    }
  }

  @Test
  void theFirstLevelIsNotPromoted() {
    String text = "* a\n* b\n** c\n";
    assertEquals(refused(Refusal.FIRST_LEVEL, 4), outcome(new Promote(true), "", text, 1));
    assertEquals(refused(Refusal.FIRST_LEVEL, 4), outcome(new Promote(false), "", text, 1));
  }

  @Test
  void theLastStartupOptionWins() {
    String odd = "#+STARTUP: odd\n#+startup: overview ODDEVEN\n* a\n";
    assertEquals(odd.replace("* a", "** a"), written(new Demote(true), "", odd, 0));
    String again = odd + "#+STARTUP: odd\n";
    assertEquals(again.replace("* a", "*** a"), written(new Demote(true), "", again, 0));
  }

  /** Org would delete characters of the line. */
  @Test
  void refusesALogbookLineWithoutTheSpaceToLose() {
    String text = "** a\n   :LOGBOOK:\nb\n   :END:\n";
    assertEquals(
        refused(Refusal.UNUSUAL_INDENTATION, text.indexOf("b\n")),
        outcome(new Promote(true), INDENTED, text, 0));
  }

  /** The star before the tab starts a list item then, and the two lines are no drawer any more. */
  @Test
  void refusesAnIndentationThatChangesTheStructure() {
    String text = "* a\n*\tb\n  :END:\n:END:\n";
    assertEquals(
        refused(Refusal.UNUSUAL_INDENTATION, 4), outcome(new Demote(true), INDENTED, text, 0));
    assertEquals("*" + text, written(new Demote(true), "", text, 0));
  }

  /** In a file with mixed line endings; without the preference the text is not touched. */
  @Test
  void refusesToIndentACarriageReturn() {
    String text = "* a\nb\r\n* c\n";
    assertEquals(
        refused(Refusal.UNUSUAL_INDENTATION, 4), outcome(new Demote(true), INDENTED, text, 0));
    assertEquals("*" + text, written(new Demote(true), "", text, 0));
  }

  /** The format of the preferences leaves nothing between the name and the value. */
  @Test
  void refusesAPropertyThatWouldNotBeReadBack() {
    String text = "* a\n  :PROPERTIES:\n  :K: v\n  :END:\n";
    assertEquals(
        refused(Refusal.PROPERTY_READ_DIFFERENTLY, text.indexOf("  :K:")),
        outcome(new Demote(true), INDENTED + "\nformat.property_format = \"%s%s\"", text, 0));
  }

  @Test
  void passesSiblingsOnly() {
    String text = "* a\n** b\n** c\n* d\n";
    assertEquals(NOTHING, outcome(new MoveSubtree(0), "", text, 1));
    assertEquals(refused(Refusal.NO_SIBLING_TO_PASS, 9), outcome(new MoveSubtree(1), "", text, 2));
    assertEquals(refused(Refusal.NO_SIBLING_TO_PASS, 4), outcome(new MoveSubtree(-1), "", text, 1));
    assertEquals(refused(Refusal.NO_SIBLING_TO_PASS, 9), outcome(new MoveSubtree(-2), "", text, 2));
  }

  @Test
  void changingPlacesWithTheSameTextChangesNothing() {
    assertEquals(NOTHING, outcome(new MoveSubtree(1), "", "* a\n* a\n* b\n", 0));
  }

  @Test
  void refusesADestinationInsideTheEntry() {
    String text = "* z\n* a\n** b\n";
    assertEquals(
        refused(Refusal.DESTINATION_INSIDE_ENTRY, 4), outcome(under(text, 1), "", text, 1));
    assertEquals(
        refused(Refusal.DESTINATION_INSIDE_ENTRY, 4), outcome(under(text, 2), "", text, 1));
  }

  @Test
  void refusesADestinationThatIsGone() {
    Refile refile = under("* a\n* b\n", 1);
    assertEquals(refused(Refusal.DESTINATION_NOT_FOUND, 0), outcome(refile, "", "* a\n* c\n", 0));
  }

  /** The place is found again, not the number of the entry. */
  @Test
  void followsADestinationThatMoved() {
    Refile refile = under("* a\n* b\n", 1);
    assertEquals("* c\n* b\n** a\n", written(refile, "", "* a\n* c\n* b\n", 0));
  }

  @Test
  void thePlaceThatItHasChangesNothing() {
    String text = "* a\n** b\n* c\n";
    assertEquals(NOTHING, outcome(under(text, 0), "", text, 1));
    assertEquals(NOTHING, outcome(toFirstLevel(RefilePlace.LAST), "", text, 2));
    assertEquals(NOTHING, outcome(toFirstLevel(RefilePlace.FIRST), "", text, 0));
  }

  /** The children of the moved entry leave with it, and are not those of the first one. */
  @Test
  void theFirstPlaceIsFoundWithoutTheMovedEntry() {
    assertEquals(
        "* a\n* b\n** c\n", written(toFirstLevel(RefilePlace.FIRST), "", "* a\n** b\n*** c\n", 1));
    assertEquals(
        "* b\n* a\n** d\n", written(toFirstLevel(RefilePlace.FIRST), "", "* a\n** b\n** d\n", 1));
  }

  @Test
  void asksForTheNoteOfAMove() {
    Outcome question = new Outcome.NeedsInput(Outcome.Question.REFILE_NOTE);
    String to = "* p\n";
    assertEquals(question, outcome(add("* a\n", true, LogMode.NOTE, UNASKED), "", to, 0));
    assertEquals(
        question,
        outcome(
            add("* a\n", true, LogMode.NONE, UNASKED), "", "#+STARTUP: lognoterefile\n" + to, 0));
    assertEquals(
        refused(Refusal.NOTE_NOT_EXPECTED, 0),
        outcome(add("* a\n", true, LogMode.TIME, new NoteInput.Text("n")), "", to, 0));
  }

  /** In the other file the carriage return would end a line, or be shown. */
  @Test
  void refusesACarriageReturnInAnotherFile() {
    assertEquals(
        refused(Refusal.CARRIAGE_RETURN, 0),
        outcome(add("* a\r\nb\n", true, LogMode.NONE, UNASKED), "", "* p\n", 0));
  }

  @Test
  void removesTheTextThatWasCopiedAndNoOther() {
    String text = "* z\n* a\nb\n** c\nd\n* e\n";
    RefileRemove remove = new RefileRemove(MovedSubtree.of(file("", text), 1));
    assertEquals("* z\n* e\n", written(remove, "", text, 1));
    for (String changed :
        List.of(
            text.replace("d\n", "d\nnew\n"),
            text.replace("d\n", ""),
            text.replace("** c", "** TODO c"),
            text.replace("* e", "** e"),
            text.replace("b\n", "b\n\n"))) {
      assertEquals(
          refused(Refusal.ENTRY_CHANGED_SINCE_COPY, 4), outcome(remove, "", changed, 1), changed);
    }
  }

  /** The line endings of the file are not the text of the entry. */
  @Test
  void removesTheSameTextWithOtherLineEndings() {
    assertEquals("", written(new RefileRemove(moved("* a\nb\n")), "", "* a\r\nb\r\n", 0));
  }

  @Test
  void removesTheOnlyEntryOfAnUnfinishedFile() {
    assertEquals("", written(new RefileRemove(moved("* a\nb")), "", "* a\nb", 0));
    assertEquals("\uFEFF", written(new RefileRemove(moved("* a\nb")), "", "\uFEFF* a\nb", 0));
    assertEquals("x\n", written(new RefileRemove(moved("* a")), "", "x\n* a", 0));
  }

  @Test
  void showsNoText() {
    assertFalse(new RefileRemove(moved("* secret\n")).toString().contains("secret"));
  }
}
