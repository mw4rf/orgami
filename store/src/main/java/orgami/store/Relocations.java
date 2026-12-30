package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import orgami.store.FilePlanner.Plan;
import orgami.store.JournalRecord.Relocation;
import orgami.store.JournalRecord.What;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Refused;

/**
 * Gives a file or a folder another place, as a transaction of the journal, without touching a byte
 * of any content (DEC-043).
 *
 * <p>Within a volume, a file gets its new name beside the old one, which is then removed: the file
 * system refuses a name that is taken, so that nothing is ever replaced, and the file is under both
 * names for a moment and never under none. Where this cannot be done (see {@link FileOps#rename}),
 * and for a folder, it is one rename, just after a look at the new name.
 *
 * <p>Between two volumes the content of a file is copied beside its new name, flushed, read back
 * and compared, then takes that name; only then, and if the original is still what was read, is the
 * original removed. So a stop leaves the file in both places at worst, and never in none. {@link
 * FolderCopy} does the same with a folder.
 */
final class Relocations {
  /** How it ended. */
  sealed interface Made {
    record Done(UUID transaction) implements Made {}

    /** Everything is as it was. */
    record NotMade(WriteResult why) implements Made {}

    /**
     * It was made or may have been, or the file is in both places: the recovery concludes.
     *
     * @param detail what failed, with its path
     */
    record Open(UUID transaction, String detail) implements Made {}
  }

  private final FileOps ops;
  private final BackupVault vault;
  private final Journal journal;

  Relocations(FileOps ops, BackupVault vault, Journal journal) {
    this.ops = ops;
    this.vault = vault;
    this.journal = journal;
  }

  /**
   * Tells whether something has this name.
   *
   * @param other the name that it had or gets: if a file system may take both for one, the
   *     directory says how the name is written
   */
  static boolean isAt(FileOps ops, Path path, Path other) throws FileOpsException {
    try {
      ops.stat(path);
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
    return FileNames.same(path, other)
        || !FileNames.alike(path, other)
        || ops.list(path.getParent()).stream().anyMatch(entry -> FileNames.same(entry, path));
  }

  /**
   * Carries out a plan that was just made.
   *
   * @param realTo the new place, that of the plan or one in the trash; the folder itself if it is
   *     made or removed
   * @param inWorkspace which of the two places is in the workspace: the backup is one of that file
   */
  Made run(Plan plan, Path realTo, Path inWorkspace, Supplier<UUID> identifiers) {
    Optional<Backup> backup = Optional.empty();
    byte[] content = {};
    if (plan.source().isPresent()) {
      try {
        content = ops.read(plan.realFrom());
      } catch (FileOpsException e) {
        return new Made.NotMade(
            e.kind() == FileOpsException.Kind.NOT_FOUND
                ? new ChangedOnDisk(Optional.empty())
                : Refused.because(failed(Refusal.Step.LOCATE, e)));
      }
      if (!plan.source()
          .get()
          .content()
          .fingerprint()
          .equals(Optional.of(Fingerprint.of(content)))) {
        return new Made.NotMade(new ChangedOnDisk(Optional.empty()));
      }
      switch (vault.store(inWorkspace, content)) {
        case ReadOnly refused -> {
          return new Made.NotMade(Refused.because(Transactions.refusal(refused)));
        }
        case Backup stored -> backup = Optional.of(stored);
      }
    }
    What what = plan.wanted().what();
    return switch (journal.beginRelocation(
        plan.realFrom(),
        new Relocation(plan.copies() ? What.COPIED_FOLDER : what, realTo),
        backup,
        plan.wanted().operation(),
        identifiers)) {
      case ReadOnly refused -> new Made.NotMade(Refused.because(Transactions.refusal(refused)));
      case Journal.Started(UUID transaction) -> {
        Move move = new Move(plan, realTo, content, transaction);
        try {
          yield move.run();
        } catch (RuntimeException e) {
          // The transaction stays without completion: the recovery concludes on it.
          yield new Made.Open(transaction, e.getClass().getName());
        }
      }
    };
  }

  private static Refusal failed(Refusal.Step step, FileOpsException e) {
    return new Refusal.WriteFailed(step, e.getMessage(), Optional.empty());
  }

  /** What follows the record of the journal. */
  private final class Move {
    private final Plan plan;
    private final Path from;
    private final Path to;
    private final byte[] content;
    private final UUID transaction;

    Move(Plan plan, Path to, byte[] content, UUID transaction) {
      this.plan = plan;
      this.from = plan.realFrom();
      this.to = to;
      this.content = content;
      this.transaction = transaction;
    }

    Made run() {
      return switch (plan.wanted().what()) {
        case FILE -> {
          // The last thing before the rename, as before a write (SAFETY S7).
          try (FileOps.Turn _ = ops.alone(from)) {
            Recheck.Result found = recheck();
            yield found == Recheck.Result.UNCHANGED ? rename() : abort(whyNot(found));
          }
        }
        case FOLDER -> {
          if (plan.copies()) {
            yield copyFolder();
          }
          // Nothing below it may be replaced either, from the last look to the rename.
          try (FileOps.Turn _ = ops.alone(from)) {
            Recheck.Result found = recheck();
            yield found == Recheck.Result.UNCHANGED ? rename() : abort(whyNot(found));
          }
        }
        case COPIED_FOLDER -> throw new IllegalArgumentException("that is for the journal");
        case NEW_FOLDER -> change(() -> ops.createDirectory(from), true, Refusal.Step.CREATE);
        case REMOVED_FOLDER -> change(() -> ops.deleteDirectory(from), false, Refusal.Step.REMOVE);
      };
    }

    private Recheck.Result recheck() {
      return plan.tree().isPresent()
          ? Recheck.ofFolder(ops, plan.sources(), plan.tree().get(), from)
          : Recheck.of(ops, plan.source().orElseThrow(), from);
    }

    private WriteResult whyNot(Recheck.Result found) {
      return found == Recheck.Result.UNKNOWN
          ? Refused.because(
              new Refusal.WriteFailed(
                  Refusal.Step.RECHECK, "cannot look again at " + from, Optional.empty()))
          : new ChangedOnDisk(Optional.empty());
    }

    private Made rename() {
      try {
        if (plan.wanted().what() != What.FILE) {
          ops.rename(from, to);
        } else if (name(from, to)) {
          return removeOriginal();
        }
      } catch (FileOpsException e) {
        switch (e.kind()) {
          case OTHER_VOLUME -> {
            return plan.wanted().what() == What.FILE
                ? copy()
                : abort(Refused.because(Refusal.Plain.OTHER_VOLUME));
          }
          case ALREADY_EXISTS -> {
            return abort(Refused.because(Refusal.Plain.FILE_EXISTS));
          }
          default -> {
            // It may have been made all the same, on a network volume for example.
            try {
              boolean here = isAt(ops, from, to);
              boolean there = isAt(ops, to, from);
              if (here && !there) {
                return abort(
                    Refused.because(
                        failed(
                            e.kind() == FileOpsException.Kind.IN_USE
                                ? Refusal.Step.FILE_IN_USE
                                : Refusal.Step.MOVE,
                            e)));
              }
              if (here || !there) {
                return open(e.getMessage());
              }
            } catch (FileOpsException again) {
              return open(e.getMessage());
            }
          }
        }
      }
      return confirm();
    }

    /**
     * Gives a file a new name.
     *
     * @return whether it has the other one too, which is then to be removed
     */
    private boolean name(Path file, Path name) throws FileOpsException {
      if (ops.posix()) {
        try {
          ops.link(file, name);
          return true;
        } catch (FileOpsException e) {
          if (isAt(ops, name, file)) {
            if (ops.sameFile(file, name)) {
              // It was made all the same.
              return true;
            }
            throw new FileOpsException(
                FileOpsException.Kind.ALREADY_EXISTS, "link", name, "the name is taken", e);
          }
          // No links here, or the present name in other letters.
        }
      }
      ops.rename(file, name);
      return false;
    }

    private Made copy() {
      Path temp = TempFileName.nextTo(to);
      try {
        if (ops.posix()) {
          ops.create(temp);
        } else {
          ops.createLike(temp, from);
        }
        ops.append(temp, content);
        ops.setPermissions(temp, plan.source().orElseThrow().stat().orElseThrow().permissions());
        ops.force(temp);
        requireCopied(temp);
      } catch (FileOpsException e) {
        return abort(
            Refused.because(
                new Refusal.WriteFailed(Refusal.Step.WRITE_TEMP, e.getMessage(), remove(temp))));
      }
      CreationTime.keep(ops, from, temp);
      boolean twice;
      try {
        twice = name(temp, to);
      } catch (FileOpsException e) {
        try {
          boolean taken = e.kind() == FileOpsException.Kind.ALREADY_EXISTS;
          if (isAt(ops, temp, temp) && (taken || !isAt(ops, to, temp))) {
            Optional<Path> leftover = remove(temp);
            return abort(
                Refused.because(
                    taken
                        ? Refusal.Plain.FILE_EXISTS
                        : new Refusal.WriteFailed(Refusal.Step.MOVE, e.getMessage(), leftover)));
          }
          if (isAt(ops, temp, temp)) {
            // Under its new name too, perhaps: the recovery looks.
            return open(e.getMessage());
          }
          twice = false;
        } catch (FileOpsException again) {
          return open(e.getMessage());
        }
      }
      if (twice) {
        Optional<Path> leftover = remove(temp);
        if (leftover.isPresent()) {
          return takeBack(
              Refused.because(
                  new Refusal.WriteFailed(Refusal.Step.MOVE, "cannot remove " + temp, leftover)));
        }
      }
      return removeOriginal();
    }

    /** Takes a folder to another volume. */
    private Made copyFolder() {
      FolderCopy copy = new FolderCopy(ops, from, to, transaction);
      try {
        copy.prepare(plan.tree().orElseThrow());
      } catch (FileOpsException e) {
        return discard(copy, Refused.because(failed(Refusal.Step.WRITE_TEMP, e)));
      }
      // Not while the copy is made, which may take long: what has changed then is seen here.
      try (FileOps.Turn _ = ops.alone(from)) {
        Recheck.Result found = recheck();
        if (found != Recheck.Result.UNCHANGED) {
          return discard(copy, whyNot(found));
        }
        try {
          copy.place();
        } catch (FileOpsException e) {
          if (copy.isPrepared()) {
            return discard(
                copy,
                Refused.because(
                    e.kind() == FileOpsException.Kind.ALREADY_EXISTS
                        ? Refusal.Plain.FILE_EXISTS
                        : failed(Refusal.Step.MOVE, e)));
          }
        }
        try {
          copy.setAside();
        } catch (FileOpsException e) {
          if (!copy.isSetAside()) {
            copy.takeOut();
            return discard(
                copy,
                Refused.because(
                    failed(
                        e.kind() == FileOpsException.Kind.IN_USE
                            ? Refusal.Step.FILE_IN_USE
                            : Refusal.Step.REMOVE,
                        e)));
          }
        }
        copy.removeOriginal();
      } catch (FileOpsException e) {
        return open(e.getMessage());
      }
      return confirm();
    }

    /** Nothing was moved, unless what was copied cannot be removed: the recovery does it. */
    private Made discard(FolderCopy copy, WriteResult why) {
      try {
        copy.discard();
      } catch (FileOpsException e) {
        return open(e.getMessage());
      }
      return abort(why);
    }

    /** Ends a move whose file is under its new name, as a copy or as itself, and the old one. */
    private Made removeOriginal() {
      try {
        // Before the original goes, the new name is there for good.
        ops.forceDirectory(to.getParent());
        requireCopied(to);
      } catch (FileOpsException e) {
        return takeBack(Refused.because(failed(Refusal.Step.MOVE, e)));
      }
      Recheck.Result found = recheck();
      if (found == Recheck.Result.GONE) {
        // Another program has removed the original: what is under the new name is all there is.
        return confirm();
      }
      if (found != Recheck.Result.UNCHANGED) {
        return takeBack(whyNot(found));
      }
      try {
        ops.delete(from);
      } catch (FileOpsException e) {
        try {
          if (isAt(ops, from, from)) {
            return takeBack(Refused.because(failed(Refusal.Step.REMOVE, e)));
          }
        } catch (FileOpsException again) {
          return open(e.getMessage());
        }
      }
      return confirm();
    }

    private void requireCopied(Path copy) throws FileOpsException {
      if (!Fingerprint.of(ops.read(copy)).equals(Fingerprint.of(content))) {
        throw new FileOpsException(
            FileOpsException.Kind.OTHER, "compare", copy, "it does not hold what was copied");
      }
    }

    /**
     * Removes the copy, or the second name, that was just made. The original is there: this is
     * looked at first.
     */
    private Made takeBack(WriteResult why) {
      try {
        ops.stat(from);
        // Under a second name is whatever was written meanwhile under the first one.
        if (!ops.sameFile(from, to)) {
          requireCopied(to);
        }
        ops.delete(to);
        // Without this, a power loss could bring back a copy that nobody is told of.
        ops.forceDirectory(to.getParent());
      } catch (FileOpsException e) {
        return open(e.getMessage());
      }
      return abort(why);
    }

    private Optional<Path> remove(Path temp) {
      try {
        ops.delete(temp);
        return Optional.empty();
      } catch (FileOpsException e) {
        return e.kind() == FileOpsException.Kind.NOT_FOUND ? Optional.empty() : Optional.of(temp);
      }
    }

    private interface Change {
      void run() throws FileOpsException;
    }

    /** Makes or removes the folder. */
    private Made change(Change change, boolean there, Refusal.Step step) {
      try {
        change.run();
      } catch (FileOpsException e) {
        if (e.kind() == FileOpsException.Kind.ALREADY_EXISTS) {
          return abort(Refused.because(Refusal.Plain.FILE_EXISTS));
        }
        try {
          if (isAt(ops, from, from) != there) {
            return abort(Refused.because(failed(step, e)));
          }
        } catch (FileOpsException again) {
          return open(e.getMessage());
        }
      }
      return confirm();
    }

    private Made confirm() {
      Optional<String> problem = Optional.empty();
      for (Path directory :
          List.of(to.getParent(), from.getParent()).stream().distinct().toList()) {
        try {
          ops.forceDirectory(directory);
        } catch (FileOpsException e) {
          problem = Optional.of(e.getMessage());
        }
      }
      if (plan.wanted().what() == What.FILE) {
        try {
          requireCopied(to);
        } catch (FileOpsException e) {
          problem = Optional.of(e.getMessage());
        }
      }
      if (problem.isPresent()) {
        return open(problem.get());
      }
      return journal
          .commit(transaction)
          .<Made>map(refused -> new Made.Open(transaction, refused.reason()))
          .orElseGet(() -> new Made.Done(transaction));
    }

    /** Without the record, the recovery finds out by itself. */
    private Made abort(WriteResult why) {
      journal.abort(transaction);
      return new Made.NotMade(why);
    }

    private Made open(String detail) {
      journal.unconfirmed(transaction);
      return new Made.Open(transaction, detail);
    }
  }
}
