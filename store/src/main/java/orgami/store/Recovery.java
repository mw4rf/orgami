package orgami.store;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.Relocation;
import orgami.store.JournalRecord.What;

/**
 * What is done at startup, before any write, about the transactions a stop of the program or of the
 * machine left without completion (plan/SAFETY.md §8).
 *
 * <p>Org files are read and never modified: outside the application directory, the only change is
 * the removal of files that {@link TempFileName#matches} recognises, and the end of a move that is
 * in two places: the original goes if the whole of it is in the new place. Running it again without
 * anything new changes nothing, and a stop at any point only leaves work for the next run.
 */
final class Recovery {
  /** What became of a transaction without completion. */
  sealed interface Finding {
    Begin transaction();

    /**
     * The file held the content before: it was not replaced. Recorded as an abort. A file that was
     * to be created is missing, or empty as a creation starts.
     */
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
     * The file was copied to another volume, and the original not removed; or it has two names of
     * which the old one cannot be removed. Nothing is recorded, as for {@link ChangedElsewhere}.
     */
    record InBothPlaces(Begin transaction) implements Finding {}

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

  /**
   * Concludes on the transactions of one file only, before it is read for the next write, and
   * removes the temp files beside it. Those already left open for the user are not examined again.
   *
   * @param file absolute path with symbolic links resolved
   */
  static List<Finding> settle(FileOps ops, BackupVault vault, Journal journal, Path file) {
    List<Begin> open =
        journal.unfinished().stream()
            .filter(begin -> begin.concerns(file) && !journal.isLeftOpen(begin.transaction()))
            .toList();
    return settle(ops, vault, journal, open, Set.of(file.getParent()));
  }

  /**
   * Does the same for every file, once a command is over: what the user has to see of it is then
   * known at once, and not only when the file is written again.
   */
  static List<Finding> settleAll(FileOps ops, BackupVault vault, Journal journal) {
    List<Begin> open =
        journal.unfinished().stream()
            .filter(begin -> !journal.isLeftOpen(begin.transaction()))
            .toList();
    return settle(ops, vault, journal, open, Set.of());
  }

  private static List<Finding> settle(
      FileOps ops, BackupVault vault, Journal journal, List<Begin> open, Set<Path> directories) {
    if (open.isEmpty()) {
      return List.of();
    }
    Recovery recovery = new Recovery(ops, vault, journal);
    List<Finding> findings = recovery.conclude(open);
    Set<Path> toClean = new TreeSet<>(directories);
    open.forEach(transaction -> toClean.addAll(places(transaction)));
    toClean.forEach(recovery::removeTempFiles);
    return findings;
  }

  /**
   * Looks again at the transactions left open that concern a file or a folder which has just got
   * another place: this may be how the user has dealt with one of two places.
   */
  static List<Finding> lookAgain(FileOps ops, BackupVault vault, Journal journal, Path moved) {
    List<Begin> open =
        journal.unfinished().stream()
            .filter(begin -> begin.relocation().isPresent())
            .filter(begin -> begin.concerns(moved) && journal.isLeftOpen(begin.transaction()))
            .toList();
    return new Recovery(ops, vault, journal).conclude(open);
  }

  /** Where a transaction may have left a temp file. */
  private static Set<Path> places(Begin transaction) {
    Set<Path> places = new TreeSet<>(Set.of(transaction.file().getParent()));
    transaction.relocation().ifPresent(where -> places.add(where.to().getParent()));
    return places;
  }

  private Report run(Collection<Path> workspace) {
    Set<Path> toClean = new TreeSet<>(workspace);
    List<Begin> open = journal.unfinished();
    open.forEach(transaction -> toClean.addAll(places(transaction)));
    List<Finding> findings = conclude(open);
    try {
      toClean.addAll(vault.directories());
    } catch (FileOpsException e) {
      failed(e);
    }
    toClean.forEach(this::removeTempFiles);
    return new Report(findings, journal.damage(), List.copyOf(removed), List.copyOf(failures));
  }

  private List<Finding> conclude(List<Begin> transactions) {
    List<Finding> findings = new ArrayList<>();
    for (Begin transaction : transactions) {
      Finding finding = examine(transaction);
      switch (finding) {
        // A refusal is kept by the directory; the conclusion will be drawn again next time.
        case Finding.NotWritten same -> journal.abort(transaction.transaction());
        case Finding.Written same -> journal.commit(transaction.transaction());
        case Finding.InBothPlaces left -> journal.leaveOpen(transaction.transaction());
        case Finding.ChangedElsewhere left -> journal.leaveOpen(transaction.transaction());
        case Finding.Undetermined left -> {}
      }
      findings.add(finding);
    }
    return List.copyOf(findings);
  }

  /**
   * Compares the recorded fingerprints with what the file held next: what a later transaction found
   * in it if there is one, since the file then went on from there, or else what it holds now.
   */
  private Finding examine(Begin transaction) {
    if (transaction.relocation().isPresent()) {
      try {
        return examineRelocation(transaction, transaction.relocation().get());
      } catch (FileOpsException e) {
        return new Finding.Undetermined(transaction, e.getMessage());
      }
    }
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
    if (transaction.creation() && found.isEmpty()) {
      return absent(transaction);
    }
    if (found.equals(Optional.of(transaction.before()))) {
      return new Finding.NotWritten(transaction);
    }
    if (found.equals(Optional.of(transaction.after()))) {
      return new Finding.Written(transaction);
    }
    return new Finding.ChangedElsewhere(transaction, found, backupOf(transaction));
  }

  /** Finds out where a file or a folder is that was about to get another place. */
  private Finding examineRelocation(Begin transaction, Relocation where) throws FileOpsException {
    Path from = transaction.file();
    Path to = where.to();
    boolean here;
    boolean there;
    if (where.what() == What.FILE) {
      if (isUnderBothNames(transaction, from, to) && finished(from, to)) {
        flushNames(transaction);
        return new Finding.Written(transaction);
      }
      Optional<Fingerprint> old = heldNext(transaction, from, to);
      Optional<Fingerprint> now = heldNext(transaction, to, from);
      flushNames(transaction);
      // What has another content is another file: a copy takes its name only once it is whole.
      Optional<Fingerprint> moved = Optional.of(transaction.before());
      here = old.equals(moved);
      there = now.equals(moved);
      if (here && there) {
        // One of them may have been removed since, in the application or elsewhere.
        here = Relocations.isAt(ops, from, to);
        there = Relocations.isAt(ops, to, from);
      }
      if (here && there) {
        return new Finding.InBothPlaces(transaction);
      }
      if (!here && !there) {
        return new Finding.ChangedElsewhere(
            transaction, now.isPresent() ? now : old, backupOf(transaction));
      }
    } else if (where.what() == What.COPIED_FOLDER) {
      flushNames(transaction);
      return switch (new FolderCopy(ops, from, to, transaction.transaction()).conclude()) {
        case NOT_MADE -> new Finding.NotWritten(transaction);
        case MADE -> new Finding.Written(transaction);
        case IN_BOTH_PLACES -> new Finding.InBothPlaces(transaction);
        case GONE -> new Finding.ChangedElsewhere(transaction, Optional.empty(), Optional.empty());
      };
    } else {
      here = Relocations.isAt(ops, from, to);
      there = where.what() == What.FOLDER ? Relocations.isAt(ops, to, from) : !here;
      flushNames(transaction);
      if (here == there) {
        // Within a volume it is never in both: another program has made one of them, or none.
        return new Finding.ChangedElsewhere(transaction, Optional.empty(), Optional.empty());
      }
      if (where.what() == What.NEW_FOLDER) {
        there = here;
      }
    }
    return there ? new Finding.Written(transaction) : new Finding.NotWritten(transaction);
  }

  /**
   * Tells whether a stop came between the new name of a file and the removal of the old one. Two
   * files with the same content are not that, nor what a later transaction has found there.
   */
  private boolean isUnderBothNames(Begin transaction, Path from, Path to) throws FileOpsException {
    return after(transaction).stream()
            .noneMatch(later -> later.concerns(from) || later.concerns(to))
        && Relocations.isAt(ops, from, to)
        && Relocations.isAt(ops, to, from)
        && ops.sameFile(from, to);
  }

  /** Removes the old name. The file stays under the new one, which is made to last first. */
  private boolean finished(Path from, Path to) throws FileOpsException {
    ops.forceDirectory(to.getParent());
    try {
      ops.delete(from);
      return true;
    } catch (FileOpsException e) {
      // Under both names it can be used: this is told, and tried again at the next start.
      return !Relocations.isAt(ops, from, to);
    }
  }

  private void flushNames(Begin transaction) throws FileOpsException {
    for (Path directory : places(transaction)) {
      try {
        ops.forceDirectory(directory);
      } catch (FileOpsException e) {
        if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
          throw e;
        }
      }
    }
  }

  /**
   * What a place held after a relocation: what a later transaction found there if there is one, or
   * else what it holds now.
   *
   * @param other the other place of the relocation
   */
  private Optional<Fingerprint> heldNext(Begin transaction, Path place, Path other)
      throws FileOpsException {
    for (Begin later : after(transaction)) {
      if (isPlace(later.file(), place, other)) {
        return later.creation() ? Optional.empty() : Optional.of(later.before());
      }
      if (later.relocation().filter(where -> isPlace(where.to(), place, other)).isPresent()) {
        return Optional.empty();
      }
    }
    return Relocations.isAt(ops, place, other)
        ? Optional.of(Fingerprint.of(ops.read(place)))
        : Optional.empty();
  }

  /** Where the two places differ by their letter case only, what is on record says which one. */
  private static boolean isPlace(Path recorded, Path place, Path other) {
    return recorded.equals(place)
        && (FileNames.same(recorded, place) || !FileNames.alike(place, other));
  }

  private List<Begin> after(Begin transaction) throws FileOpsException {
    return journal.read().transactions().stream()
        .map(Journal.Transaction::begin)
        .dropWhile(begin -> !begin.transaction().equals(transaction.transaction()))
        .skip(1)
        .toList();
  }

  /** A file that was to be created is not there, which must be as durable as the record of it. */
  private Finding absent(Begin transaction) {
    try {
      ops.forceDirectory(transaction.file().getParent());
    } catch (FileOpsException e) {
      if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
        return new Finding.Undetermined(transaction, e.getMessage());
      }
    }
    return new Finding.NotWritten(transaction);
  }

  private Optional<Fingerprint> foundByNext(Begin transaction) throws FileOpsException {
    return after(transaction).stream()
        .filter(begin -> begin.file().equals(transaction.file()))
        .map(Begin::before)
        .findFirst();
  }

  private Optional<Backup> backupOf(Begin transaction) {
    try {
      Optional<Backup> backup = vault.find(transaction.file(), transaction.before());
      // That of a file which was to leave the trash is by its path in the workspace.
      return backup.isEmpty() && transaction.relocation().isPresent()
          ? vault.find(transaction.relocation().get().to(), transaction.before())
          : backup;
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
