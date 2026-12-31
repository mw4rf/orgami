package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.store.EntryRef;

/** What the whole command does is in {@code CarryOverTest}; here are the ends of the operation. */
class RefileToNoteTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final CaptureEntry.Target END = new CaptureEntry.Target.TopLevel();
  private static final CaptureEntry.Target FIRST = new CaptureEntry.Target.UnderFirstHeading();

  private static OrgFile file(String text) {
    return Harness.file(Preferences.DEFAULTS, text);
  }

  private static RefileToNote.Moved from(String text) {
    return new RefileToNote.Moved(Optional.empty(), MovedSubtree.of(file(text), 0));
  }

  private static RefileToNote.Moved here(OrgFile file, int entry) {
    return new RefileToNote.Moved(
        Optional.of(EntryRef.capture(file.document(), entry)), MovedSubtree.of(file, entry));
  }

  private static RefileToNote operation(CaptureEntry.Target target, RefileToNote.Moved... moved) {
    return new RefileToNote(
        target, Optional.empty(), Arrays.asList(moved), LogMode.NONE, new NoteInput.Unasked());
  }

  private static String written(RefileToNote operation, OrgFile file) {
    return assertInstanceOf(
            Harness.Result.Written.class,
            Harness.run(operation, file, -1, Preferences.DEFAULTS, NOW))
        .after()
        .text();
  }

  private static Refusal refusal(RefileToNote operation, OrgFile file) {
    Harness.Result.Unwritten result =
        assertInstanceOf(
            Harness.Result.Unwritten.class,
            Harness.run(operation, file, -1, Preferences.DEFAULTS, NOW));
    return assertInstanceOf(Outcome.Refused.class, result.outcome()).reason();
  }

  @Test
  void entriesOfTheFileAreFollowedFromMoveToMove() {
    OrgFile file = file("* A\n* TODO B\n** x\n* TODO C\n* D\n");
    assertEquals(
        "* A\n** TODO B\n*** x\n** TODO C\n* D\n",
        written(operation(FIRST, here(file, 1), here(file, 3)), file));
    assertEquals(
        "* A\n* D\n* TODO C\n* TODO B\n** x\n",
        written(operation(END, here(file, 3), here(file, 1)), file));
  }

  /** Another program has changed one that is not the first: none is moved. */
  @Test
  void anEntryThatHasChangedStopsAll() {
    OrgFile seen =
        file("* TODO B\n:PROPERTIES:\n:ID: b\n:END:\n* TODO C\n:PROPERTIES:\n:ID: c\n:END:\n");
    RefileToNote operation = operation(END, here(seen, 0), here(seen, 1));
    OrgFile now = file(seen.document().source().text() + "Since.\n");
    assertEquals(Refusal.ENTRY_CONTENT_CHANGED, refusal(operation, now));
    assertEquals("operation.entry-content-changed", refusal(operation, now).key());
    assertInstanceOf(Refusal.class, refusal(operation, file("* TODO B\n")));
  }

  /** As in {@link InTurn}: what follows would be read with other keywords than it was seen with. */
  @Test
  void onlyTheLastMayBringSettings() {
    RefileToNote.Moved settings = from("* A\n#+TODO: WAIT | DONE\n");
    OrgFile file = file("* Morning\n");
    assertEquals(
        Refusal.ENTRIES_CHANGE_SETTINGS, refusal(operation(END, settings, from("* B\n")), file));
    assertEquals(
        "* Morning\n* B\n* A\n#+TODO: WAIT | DONE\n",
        written(operation(END, from("* B\n"), settings), file));
  }

  @Test
  void thePlaceMustBeOneOfTheNoteOfADay() {
    assertEquals(
        Refusal.TARGET_NOT_FOUND, refusal(operation(FIRST, from("* B\n")), file("Text.\n")));
    LocalDate day = NOW.toLocalDate();
    CaptureEntry.Target deeper = new CaptureEntry.Target.InDateTree(day, List.of("Notes"));
    assertThrows(IllegalArgumentException.class, () -> operation(deeper, from("* B\n")));
    assertThrows(IllegalArgumentException.class, () -> operation(END));
    assertFalse(operation(END, from("* Secret\n")).toString().contains("Secret"));
  }
}
