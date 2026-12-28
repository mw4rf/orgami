package orgami.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import orgami.store.AtomicReplace.Prepared;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Unconfirmed;

/**
 * Plays the part of the write coordinator (M3-T07) in the tests: the steps of plan/SAFETY.md §3
 * that touch the drive, in their order.
 */
final class WriteSequence {
  static final InstantSource CLOCK = () -> Instant.parse("2026-01-02T03:04:05.678Z");

  enum Result {
    COMMITTED,
    /** The file holds the new content, but the journal could not say so. */
    REPLACED_NOT_RECORDED,
    NOT_REPLACED,
    UNCONFIRMED,
    READ_ONLY
  }

  final FileOps ops;
  private final Path application;
  final SafetyDirectory directory;
  final BackupVault vault;
  final Journal journal;

  WriteSequence(FileOps ops, Path application) {
    this(ops, application, CLOCK, Journal.SEGMENT_LIMIT);
  }

  WriteSequence(FileOps ops, Path application, InstantSource clock, int segmentLimit) {
    this.ops = ops;
    this.application = application;
    this.directory = new SafetyDirectory(ops, application);
    this.vault = BackupVault.open(directory, clock);
    this.journal = Journal.open(directory, clock, segmentLimit);
  }

  Result write(Path target, String content) {
    byte[] after = bytes(content);
    Path file;
    byte[] before;
    try {
      file = ops.realPath(target);
      if (!settle(file)) {
        return Result.NOT_REPLACED;
      }
      before = ops.read(file);
    } catch (FileOpsException e) {
      return Result.NOT_REPLACED;
    }
    if (!(vault.store(file, before) instanceof Backup backup)) {
      return Result.READ_ONLY;
    }
    Journal.Begun begun =
        journal.begin(file, backup, "test", after, List.of(inverse(before, after)));
    if (!(begun instanceof Journal.Started(var transaction))) {
      return Result.READ_ONLY;
    }
    ReplaceOutcome outcome =
        switch (new AtomicReplace(ops).prepare(file, after)) {
          case NotReplaced refused -> refused;
          case Prepared prepared -> prepared.commit();
        };
    return switch (outcome) {
      case Replaced() ->
          journal.commit(transaction).isEmpty() ? Result.COMMITTED : Result.REPLACED_NOT_RECORDED;
      case NotReplaced refused -> {
        // Without this record, the next recovery finds out by itself.
        Optional<ReadOnly> ignored = journal.abort(transaction);
        yield Result.NOT_REPLACED;
      }
      case Unconfirmed unconfirmed -> Result.UNCONFIRMED;
    };
  }

  /**
   * Concludes on an earlier transaction of this file left without completion, as {@link
   * Journal#begin} asks. False if that is not possible now.
   */
  private boolean settle(Path file) {
    if (journal.unfinished().stream().noneMatch(begin -> begin.file().equals(file))) {
      return true;
    }
    return recover(List.of()).findings().stream()
        .filter(finding -> finding.transaction().file().equals(file))
        .noneMatch(finding -> finding instanceof Recovery.Finding.Undetermined);
  }

  /** Every recovery of the tests goes through here, and so through {@link #guarded}. */
  Recovery.Report recover(List<Path> workspace) {
    return Recovery.run(guarded(ops, application), vault, journal, workspace);
  }

  /** The edit that leads from the new content to the old one, without what they share. */
  static ByteEdit inverse(byte[] before, byte[] after) {
    int shorter = Math.min(before.length, after.length);
    int start = Arrays.mismatch(before, after);
    start = start < 0 ? shorter : start;
    int tail = 0;
    while (tail < shorter - start
        && before[before.length - 1 - tail] == after[after.length - 1 - tail]) {
      tail++;
    }
    return new ByteEdit(
        start, after.length - tail, Arrays.copyOfRange(before, start, before.length - tail));
  }

  /**
   * Checks that journal and vault are readable and agree with each other: every transaction on
   * record has its backup, intact, and its inverse leads back to it. Returns the history.
   */
  static Journal.History checkRecords(FileOps drive, Path application) throws FileOpsException {
    WriteSequence reader = new WriteSequence(drive, application);
    assertEquals(Optional.empty(), reader.directory.readOnly());
    Journal.History history = reader.journal.read();
    for (Journal.Transaction transaction : history.transactions()) {
      JournalRecord.Begin begin = transaction.begin();
      Optional<Backup> backup = reader.vault.find(begin.file(), begin.before());
      assertTrue(backup.isPresent(), "a transaction on record without its backup");
      byte[] before = reader.vault.read(backup.get());
      ByteEdit edit = begin.inverse().getFirst();
      assertArrayEquals(
          edit.replacement(),
          Arrays.copyOfRange(before, edit.start(), edit.start() + edit.replacement().length));
    }
    return history;
  }

  /**
   * Ends the test at any change outside the application directory, but the removal of a temp file
   * of ours.
   */
  static FileOps guarded(FileOps ops, Path application) {
    return new FaultyFileOps(
        ops,
        call -> {
          boolean allowed =
              !call.kind().mutates()
                  || call.paths().stream().allMatch(path -> path.startsWith(application))
                  || (call.kind() == FaultyFileOps.Kind.DELETE
                      && TempFileName.matches(call.path()));
          assertTrue(allowed, () -> "recovery touches an Org file: " + call);
          return FaultyFileOps.Action.PASS;
        });
  }

  static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  static String text(FileOps ops, Path file) throws FileOpsException {
    return new String(ops.read(file), StandardCharsets.UTF_8);
  }
}
