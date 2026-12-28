package orgami.store;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import orgami.store.JournalRecord.Begin;

/**
 * What is done at startup, before any write, about the transactions a stop of the program or of the
 * machine left without completion (plan/SAFETY.md §8).
 *
 * <p>Org files are read and never modified: outside the application directory, the only change is
 * the removal of files that {@link TempFileName#matches} recognises. Running it again without
 * anything new changes nothing, and a stop at any point only leaves work for the next run.
 */
final class Recovery {
  /** What became of a transaction without completion. */
  sealed interface Finding {
    Begin transaction();

    /** The file held the content before: it was not replaced. Recorded as an abort. */
    record NotWritten(Begin transaction) implements Finding {}

    /** The file held the intended content: it was replaced. Recorded as a commit. */
    record Written(Begin transaction) implements Finding {}

    /**
     * The file held neither: something else changed it. Nothing is recorded, and every recovery
     * reports the case again until the user has settled it and {@link Journal#abort} says so.
     *
     * @param found what the file holds now, or held when it was next written; empty if it no longer
     *     exists
     * @param backup the content before the transaction, if the vault still has it
     */
    record ChangedElsewhere(Begin transaction, Optional<Fingerprint> found, Optional<Backup> backup)
        implements Finding {}

    /**
     * The file could not be read or its directory not flushed: no conclusion, and nothing recorded.
     *
     * @param reason why; holds paths, never content
     */
    record Undetermined(Begin transaction, String reason) implements Finding {}
  }

  /**
   * What a recovery found and did. Complete only if the {@link SafetyDirectory} is not read-only
   * afterwards: with a journal that cannot be read, there is nothing to find; with one that cannot
   * be written, conclusions are not recorded and will be drawn again.
   *
   * @param findings one per transaction without completion, in the order they started
   * @param damage the unreadable parts of the journal
   * @param removedTempFiles the leftover temp files that were removed
   * @param failures what could not be looked at or removed; paths and reasons, never content
   */
  record Report(
      List<Finding> findings,
      List<Journal.Damage> damage,
      List<Path> removedTempFiles,
      List<String> failures) {}

  private final FileOps ops;
  private final BackupVault vault;
  private final Journal journal;
  private final List<Path> removed = new ArrayList<>();
  private final List<String> failures = new ArrayList<>();

  private Recovery(FileOps ops, BackupVault vault, Journal journal) {
    this.ops = ops;
    this.vault = vault;
    this.journal = journal;
  }

  /**
   * Concludes on every transaction without completion, then removes leftover temp files. No
   * transaction may be under way, in this program or in another one.
   *
   * @param workspace the directories that hold Org files, each searched for temp files without its
   *     subdirectories
   */
  static Report run(FileOps ops, BackupVault vault, Journal journal, Collection<Path> workspace) {
    return new Recovery(ops, vault, journal).run(workspace);
  }

  private Report run(Collection<Path> workspace) {
    Set<Path> toClean = new TreeSet<>(workspace);
    List<Finding> findings = new ArrayList<>();
    for (Begin transaction : journal.unfinished()) {
      toClean.add(transaction.file().getParent());
      Finding finding = examine(transaction);
      switch (finding) {
        // A refusal is kept by the directory; the conclusion will be drawn again next time.
        case Finding.NotWritten same -> journal.abort(transaction.transaction());
        case Finding.Written same -> journal.commit(transaction.transaction());
        case Finding.ChangedElsewhere left -> journal.leaveOpen(transaction.transaction());
        case Finding.Undetermined left -> {}
      }
      findings.add(finding);
    }
    try {
      toClean.addAll(vault.directories());
    } catch (FileOpsException e) {
      failed(e);
    }
    toClean.forEach(this::removeTempFiles);
    return new Report(
        List.copyOf(findings), journal.damage(), List.copyOf(removed), List.copyOf(failures));
  }

  /**
   * Compares the recorded fingerprints with what the file held next: what a later transaction found
   * in it if there is one, since the file then went on from there, or else what it holds now.
   */
  private Finding examine(Begin transaction) {
    Optional<Fingerprint> found;
    try {
      found = foundByNext(transaction);
    } catch (FileOpsException e) {
      return new Finding.Undetermined(transaction, e.getMessage());
    }
    if (found.isEmpty()) {
      try {
        found = Optional.of(Fingerprint.of(ops.read(transaction.file())));
        // The program may have stopped between the replace and its flush. A completion on record
        // while a power loss can still bring the other content back would be a lie.
        ops.forceDirectory(transaction.file().getParent());
      } catch (FileOpsException e) {
        if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
          return new Finding.Undetermined(transaction, e.getMessage());
        }
        found = Optional.empty();
      }
    }
    if (found.equals(Optional.of(transaction.before()))) {
      return new Finding.NotWritten(transaction);
    }
    if (found.equals(Optional.of(transaction.after()))) {
      return new Finding.Written(transaction);
    }
    return new Finding.ChangedElsewhere(transaction, found, backupOf(transaction));
  }

  private Optional<Fingerprint> foundByNext(Begin transaction) throws FileOpsException {
    return journal.read().transactions().stream()
        .map(Journal.Transaction::begin)
        .dropWhile(begin -> !begin.transaction().equals(transaction.transaction()))
        .skip(1)
        .filter(begin -> begin.file().equals(transaction.file()))
        .map(Begin::before)
        .findFirst();
  }

  private Optional<Backup> backupOf(Begin transaction) {
    try {
      return vault.find(transaction.file(), transaction.before());
    } catch (FileOpsException e) {
      failed(e);
      return Optional.empty();
    }
  }

  private void removeTempFiles(Path place) {
    List<Path> entries;
    try {
      entries = ops.list(place);
    } catch (FileOpsException e) {
      failed(e);
      return;
    }
    for (Path entry : entries) {
      if (TempFileName.matches(entry)) {
        try {
          if (ops.stat(entry).type() == FileStat.Type.FILE) {
            ops.delete(entry);
            removed.add(entry);
          }
        } catch (FileOpsException e) {
          failed(e);
        }
      }
    }
  }

  /** What is no longer there needs no cleaning. */
  private void failed(FileOpsException e) {
    if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
      failures.add(e.getMessage());
    }
  }
}
