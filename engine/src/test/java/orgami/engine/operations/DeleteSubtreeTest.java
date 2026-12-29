package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.preferences.Preferences;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** What the cases do not show of the removal of an entry. */
class DeleteSubtreeTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  @TempDir Path directory;

  private static Harness.Result run(int count, String text, int entry) {
    return Harness.run(
        new DeleteSubtree(count),
        Harness.file(Preferences.DEFAULTS, text),
        entry,
        Preferences.DEFAULTS,
        NOW);
  }

  @Test
  void refusesMoreEntriesThanThereAre() {
    var refused = new Harness.Result.Unwritten(new Outcome.Refused(Refusal.TOO_FEW_SIBLINGS, 4));
    assertEquals(refused, run(2, "* a\n** b\n* c\n", 1), "the next entry is not a sibling");
    assertEquals(refused, run(2, "* a\n*** b\n** c\n", 1), "nor one of another level");
    assertEquals(refused, run(2, "* a\n* b\n", 1), "nor the end of the file");
    assertThrows(IllegalArgumentException.class, () -> new DeleteSubtree(0));
  }

  /** The new text has no line at all: neither a newline nor another mark is written. */
  @ParameterizedTest
  @ValueSource(strings = {"* a", "* a\ntext", "* a\n** b\n** c", "* a\r\ntext", "* a\ntext\n"})
  void leavesAnEmptyFile(String text) {
    for (String mark : List.of("", "\uFEFF")) {
      var written = assertInstanceOf(Harness.Result.Written.class, run(1, mark + text, 0));
      assertEquals(mark, written.after().text());
    }
  }

  @Test
  void undoGivesTheBytesBack() {
    for (String text :
        List.of("* a\n** b\n\n* c", "\uFEFF* a\r\nx", "#+title: x\n\n* a\n", "* a\n* b\r\n* c\n")) {
      try (Session session =
          Session.of(directory.resolve("" + text.length()), Preferences.DEFAULTS, text)) {
        var undo = session.written(new DeleteSubtree(), 0);
        assertInstanceOf(
            WriteResult.Written.class, session.coordinator.undo(undo).join(), "undone");
        assertEquals(text, Session.read(session.file));
      }
    }
  }

  @Test
  void archivesAreReadOnly() {
    Map<String, String> files = Map.of("old.org_archive", "* a\n* b\n");
    try (Session session =
        new Session(directory, Preferences.DEFAULTS, files, WritePolicy.ALWAYS)) {
      WriteResult result =
          session
              .coordinator
              .submit(
                  session.request(
                      FileChange.onEntry("old.org_archive", 0, new DeleteSubtree()), NOW))
              .join();
      assertEquals(
          new WriteResult.Refused(
              List.of(
                  new orgami.store.Refusal.ReadOnlyFile(
                      new orgami.store.ReadOnlyReason.Archive()))),
          result);
      assertEquals("* a\n* b\n", Session.read(session.org.resolve("old.org_archive")));
    }
  }
}
