package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.store.JournaledWrite;

class CommitSummaryTest {
  private static final Path A = Path.of("/org/a.org");
  private static final Path B = Path.of("/org/b.org");
  private static final Path C = Path.of("/org/c.org");

  private static JournaledWrite write(String operation, Path file) {
    return new JournaledWrite(operation, file, Optional.empty(), Instant.EPOCH, Optional.empty());
  }

  private static JournaledWrite move(String operation, Path from, Path to) {
    return new JournaledWrite(operation, from, Optional.of(to), Instant.EPOCH, Optional.empty());
  }

  private static JournaledWrite half(String operation, Path file, UUID pair) {
    return new JournaledWrite(operation, file, Optional.empty(), Instant.EPOCH, Optional.of(pair));
  }

  @Test
  void countsByKindInAnOrderThatDoesNotDependOnTheWrites() {
    List<JournaledWrite> writes =
        List.of(
            write("edit-body", B),
            write("capture-entry", A),
            write("set-state", A),
            write("edit-body", A),
            write("edit-body", A),
            write("set-state-with-properties", A),
            write("set-state", B));
    String expected = "3 states, 1 capture, 2 notes edited, 1 changed elsewhere";
    assertEquals(expected, CommitSummary.of(writes, List.of(A, B, C)));
    assertEquals(expected, CommitSummary.of(writes.reversed(), List.of(C, B, A)));
  }

  @Test
  void nothingKnownIsAnUpdate() {
    assertEquals("update", CommitSummary.of(List.of(), List.of()));
    assertEquals("update", CommitSummary.of(List.of(write("set-state", A)), List.of()));
  }

  @Test
  void aFileWithoutAWriteOfOrgamiWasChangedElsewhere() {
    assertEquals("2 changed elsewhere", CommitSummary.of(List.of(), List.of(A, B)));
  }

  @Test
  void aWriteWhoseFileIsNotInTheCommitDoesNotCount() {
    assertEquals(
        "1 state",
        CommitSummary.of(List.of(write("set-state", A), write("set-state", B)), List.of(A)));
  }

  @Test
  void theTwoWritesOfAPairAreOneActOfTheUser() {
    UUID one = new UUID(0, 1);
    UUID other = new UUID(0, 2);
    assertEquals(
        "2 refiles",
        CommitSummary.of(
            List.of(
                half("refile-add", A, one),
                half("refile-remove", B, one),
                half("refile-add", A, other),
                half("refile-remove", B, other)),
            List.of(A, B)));
  }

  @Test
  void aFileIsFollowedThroughItsNames() {
    assertEquals(
        "1 state, 2 file operations",
        CommitSummary.of(
            List.of(write("set-state", A), move("rename-file", A, B), move("rename-file", B, C)),
            List.of(C)));
    Path before = Path.of("/org/old");
    Path after = Path.of("/org/new");
    assertEquals(
        "1 state, 1 file operation",
        CommitSummary.of(
            List.of(
                write("set-state", before.resolve("x.org")), move("rename-folder", before, after)),
            List.of(after.resolve("x.org"), after.resolve("y.org"))));
  }

  @Test
  void aNameIsTheSameWhetherItsLettersAreComposedOrNot() {
    assertEquals(
        "1 state",
        CommitSummary.of(
            List.of(write("set-state", Path.of("/org/e\u0301.org"))),
            List.of(Path.of("/org/\u00e9.org"))));
  }

  @ParameterizedTest
  @CsvSource({
    "set-state, 1 state",
    "set-planning-date, 1 date",
    "remove-planning-date, 1 date",
    "set-warning, 1 date",
    "move-timestamp, 1 date",
    "capture-entry, 1 capture",
    "refile-entry, 1 refile",
    "archive-in-file, 1 archived",
    "archive-to-sibling, 1 archived",
    "set-tags, 1 tag change",
    "toggle-archive-tag, 1 tag change",
    "set-property, 1 property change",
    "ensure-ids, 1 property change",
    "clock-in, 1 clock",
    "edit-body, 1 note edited",
    "set-title, 1 note edited",
    "restore-backup, 1 restored",
    "restore-version, 1 restored",
    "restore-entry, 1 restored",
    "restore-deleted-file, 1 restored",
    "create-day, 1 file operation",
    "trash-file, 1 file operation",
    "undo, 1 other change",
    "delete-subtree, 1 other change",
  })
  void eachOperationHasItsKind(String operation, String summary) {
    assertEquals(summary, CommitSummary.of(List.of(write(operation, A)), List.of(A)));
  }

  /** The message goes to a remote: whatever the journal and git name stays here. */
  @Test
  void nothingOfTheWritesIsInTheSummary() {
    List<JournaledWrite> writes = new ArrayList<>();
    List<Path> files = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      Path file = Path.of("/marker-folder-" + i, "marker-file-" + i + ".org");
      Path to = Path.of("/marker-place-" + i, "marker-name-" + i + ".org");
      files.add(file);
      writes.add(
          switch (i % 3) {
            case 0 -> write("marker-operation-" + i, file);
            case 1 -> move("move-file", file, to);
            default -> half("refile-add", file, new UUID(7, i));
          });
    }
    files.add(Path.of("/marker-elsewhere.org"));
    String summary = CommitSummary.of(writes, files);
    assertEquals("13 refiles, 13 file operations, 14 other changes, 1 changed elsewhere", summary);
    assertTrue(summary.matches("[0-9]+ [a-z ]+(, [0-9]+ [a-z ]+)*"), summary);
  }
}
