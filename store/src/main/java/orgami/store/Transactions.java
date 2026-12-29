package orgami.store;

import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import orgami.orgcore.text.Utf8;
import orgami.store.AtomicReplace.Prepared;
import orgami.store.Evaluator.Base;
import orgami.store.Evaluator.Change;
import orgami.store.Evaluator.Evaluation;
import orgami.store.FileLoader.LoadResult;
import orgami.store.JournalRecord.PairMember;
import orgami.store.Recovery.Finding;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Unconfirmed;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Holds;
import orgami.store.WriteResult.NoChange;
import orgami.store.WriteResult.RecoveryPending;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

/**
 * Executes transactions, one at a time, in the order of the steps of plan/SAFETY.md §3. Every
 * result but {@link Written} and {@link ReplacedNotConfirmed} means that this transaction left the
 * file as it was.
 */
final class Transactions {
  /** The key of the warning that an earlier write was followed by a foreign change. */
  static final String CHANGED_ELSEWHERE = "recovery.changed-elsewhere";

  private static final System.Logger LOG = System.getLogger(WriteCoordinator.class.getName());

  private final FileOps ops;
  private final Workspace workspace;
  private final Evaluator evaluator;
  private final SafetyDirectory directory;
  private final BackupVault vault;
  private final Journal journal;

  /** What was found about earlier writes and that no result has told yet, by real path. */
  private final Map<Path, List<WritePolicy.Reason>> untold = new HashMap<>();

  Transactions(
      Workspace workspace,
      Evaluator evaluator,
      SafetyDirectory directory,
      BackupVault vault,
      Journal journal) {
    this.ops = workspace.ops();
    this.workspace = workspace;
    this.evaluator = evaluator;
    this.directory = directory;
    this.vault = vault;
    this.journal = journal;
  }

  /** Why nothing can be written in the workspace, if so. */
  Optional<Refusal> obstacle() {
    return directory.readOnly().map(Transactions::refusal);
  }

  private static Refusal refusal(ReadOnly reason) {
    Refusal.Part part =
        switch (reason.part()) {
          case BACKUPS -> Refusal.Part.BACKUPS;
          case JOURNAL -> Refusal.Part.JOURNAL;
        };
    return new Refusal.WorkspaceReadOnly(part, reason.reason());
  }

  /** Executes a request; the pair is that of the journal, if it belongs to one. */
  WriteResult run(WriteRequest request, Optional<PairMember> pair) {
    WriteResult result;
    try {
      result =
          switch (attempt(request)) {
            case Attempt.Possible(Change change) -> write(request, change, pair);
            case Attempt.Impossible(WriteResult reason) -> reason;
          };
    } catch (RuntimeException e) {
      // Not from the replacement, which answers for itself: the file was not reached.
      result = Refused.because(new Refusal.Defect(e.getClass().getName()));
    }
    log(request, result);
    return result;
  }

  /** How a request would end if it cannot be written now; empty if nothing is in its way. */
  Optional<WriteResult> impediment(WriteRequest request) {
    return attempt(request) instanceof Attempt.Impossible(WriteResult reason)
        ? Optional.of(reason)
        : Optional.empty();
  }

  private sealed interface Attempt {
    record Possible(Change change) implements Attempt {}

    record Impossible(WriteResult reason) implements Attempt {}
  }

  /** Steps 2 to 8, once earlier transactions of the file are settled. */
  private Attempt attempt(WriteRequest request) {
    if (obstacle().isPresent()) {
      return new Attempt.Impossible(Refused.because(obstacle().get()));
    }
    // Before the file is read: what it shows may not be flushed.
    Optional<WriteResult> unsettled = settle(request.file());
    if (unsettled.isPresent()) {
      return new Attempt.Impossible(unsettled.get());
    }
    return switch (evaluator.evaluate(request)) {
      case Evaluation.Ready(Change change) -> new Attempt.Possible(change);
      case Evaluation.Nothing(Optional<FileSnapshot> snapshot) ->
          new Attempt.Impossible(new NoChange(snapshot));
      case Evaluation.Refused refused -> new Attempt.Impossible(new Refused(refused.reasons()));
    };
  }

  /** Concludes on earlier transactions of a file. Returns the result to give if that fails. */
  private Optional<WriteResult> settle(Path path) {
    if (journal.unfinished().isEmpty()) {
      return Optional.empty();
    }
    Path real;
    try {
      real = realPath(path);
    } catch (FileOpsException e) {
      // Nor can the file be read: the evaluation says why.
      return Optional.empty();
    }
    for (Finding finding : Recovery.settle(ops, vault, journal, real)) {
      switch (finding) {
        case Finding.Undetermined(var transaction, String reason) -> {
          return Optional.of(new RecoveryPending(reason));
        }
        case Finding.ChangedElsewhere foreign ->
            untold
                .computeIfAbsent(real, file -> new ArrayList<>())
                .add(new WritePolicy.Reason(CHANGED_ELSEWHERE, real.toString()));
        case Finding.NotWritten done -> {}
        case Finding.Written done -> {}
      }
    }
    return obstacle().map(Refused::because);
  }

  /** Resolves the links of a path, which may lead to a file that does not exist. */
  Path realPath(Path path) throws FileOpsException {
    try {
      return ops.realPath(path);
    } catch (FileOpsException e) {
      if (e.kind() != FileOpsException.Kind.NOT_FOUND || path.getParent() == null) {
        throw e;
      }
      return ops.realPath(path.getParent()).resolve(path.getFileName());
    }
  }

  /** Steps 9 to 14. */
  private WriteResult write(WriteRequest request, Change change, Optional<PairMember> pair) {
    Base base = change.base();
    byte[] before = Utf8.encode(base.text().source().text());
    UUID transaction;
    switch (vault.store(base.real(), before)) {
      case ReadOnly refused -> {
        return Refused.because(refusal(refused));
      }
      case Backup backup -> {
        switch (journal.begin(
            base.real(),
            backup,
            request.name(),
            change.content(),
            change.inverse(),
            base.isNew(),
            pair)) {
          case ReadOnly refused -> {
            return Refused.because(refusal(refused));
          }
          case Journal.Started(UUID started) -> transaction = started;
        }
      }
    }
    Replacement replacement = new Replacement(change, transaction);
    try {
      return replacement.run();
    } catch (RuntimeException e) {
      return replacement.defect(e);
    }
  }

  /** Steps 10 to 14, for a transaction on record. */
  private final class Replacement {
    private final Change change;
    private final Path path;
    private final Path real;
    private final UUID transaction;

    /** The empty file that a creation starts with, as this transaction has made it. */
    private Optional<FileStat> reserved = Optional.empty();

    /** Whether the replace has begun, after which the file may have changed. */
    private boolean replacing;

    Replacement(Change change, UUID transaction) {
      this.change = change;
      this.path = change.base().path();
      this.real = change.base().real();
      this.transaction = transaction;
    }

    WriteResult run() {
      FileStat expected;
      if (change.base().isNew()) {
        try {
          ops.create(real);
        } catch (FileOpsException e) {
          return e.kind() == FileOpsException.Kind.ALREADY_EXISTS
              ? abort(Refusal.Plain.FILE_EXISTS)
              // It may exist all the same. Whether it is ours cannot be told, so it stays.
              : abort(
                  failed(Refusal.Step.CREATE, e, exists() ? Optional.of(real) : Optional.empty()));
        }
        try {
          expected = ops.stat(real);
        } catch (FileOpsException e) {
          return abort(failed(Refusal.Step.CREATE, e, Optional.of(real)));
        }
        reserved = Optional.of(expected);
      } else {
        expected = change.base().snapshot().flatMap(FileSnapshot::stat).orElseThrow();
      }

      return switch (new AtomicReplace(ops).prepare(real, change.content())) {
        case NotReplaced refused -> abort(refused);
        case Prepared prepared -> commit(prepared, expected);
      };
    }

    private boolean exists() {
      try {
        ops.stat(real);
        return true;
      } catch (FileOpsException e) {
        return e.kind() != FileOpsException.Kind.NOT_FOUND;
      }
    }

    /**
     * An exception where none is expected. The transaction stays without completion: the recovery
     * concludes on it, and removes the temp file.
     */
    WriteResult defect(RuntimeException exception) {
      String name = exception.getClass().getName();
      return replacing
          ? notConfirmed(WriteResult.Step.REPLACE, name, Optional.empty())
          : Refused.because(new Refusal.Defect(name));
    }

    private WriteResult commit(Prepared prepared, FileStat expected) {
      // The last thing before the replace (SAFETY S7). Nothing may come between the two.
      Recheck recheck = recheck(expected);
      if (recheck != Recheck.SAME) {
        Optional<Path> leftover = prepared.discard();
        if (recheck instanceof Recheck.Failed(FileOpsException e)) {
          return abort(failed(Refusal.Step.RECHECK, e, leftover));
        }
        abort();
        return new ChangedOnDisk(reload());
      }
      replacing = true;
      return switch (prepared.commit()) {
        case NotReplaced refused -> abort(refused);
        case Replaced() ->
            journal
                .commit(transaction)
                .<WriteResult>map(
                    refused -> notConfirmed(WriteResult.Step.RECORD, refused.reason(), reload()))
                .orElseGet(this::written);
        case Unconfirmed(ReplaceOutcome.Step step, String reason) -> {
          // Without this record, the recovery concludes in the same way.
          journal.unconfirmed(transaction);
          yield notConfirmed(
              switch (step) {
                case FORCE_DIRECTORY -> WriteResult.Step.FLUSH;
                case READ_BACK -> WriteResult.Step.READ_BACK;
                case CHECK_TARGET, WRITE_TEMP, MOVE -> WriteResult.Step.REPLACE;
              },
              reason,
              reload());
        }
      };
    }

    /**
     * Compares the file with what was read, down to its time and identity: a file rewritten with
     * the same content was written by someone who is at work on it.
     */
    private Recheck recheck(FileStat expected) {
      try {
        boolean same =
            ops.realPath(path).equals(real)
                && ops.stat(real).equals(expected)
                && Optional.of(Fingerprint.of(ops.read(real)))
                    .equals(change.base().text().fingerprint());
        return same ? Recheck.SAME : Recheck.CHANGED;
      } catch (FileOpsException e) {
        return e.kind() == FileOpsException.Kind.NOT_FOUND
            ? Recheck.CHANGED
            : new Recheck.Failed(e);
      }
    }

    private Refused abort(NotReplaced refused) {
      Refusal.Step step =
          switch (refused.step()) {
            case CHECK_TARGET -> Refusal.Step.CHECK_TARGET;
            case WRITE_TEMP -> Refusal.Step.WRITE_TEMP;
            case MOVE, FORCE_DIRECTORY, READ_BACK -> Refusal.Step.REPLACE;
          };
      return abort(new Refusal.WriteFailed(step, refused.reason(), refused.leftover()));
    }

    private Refused abort(Refusal reason) {
      abort();
      return Refused.because(reason);
    }

    /** Without the record, the next recovery finds out by itself. */
    private void abort() {
      reserved.ifPresent(this::removeReserved);
      journal.abort(transaction);
    }

    /** Removes the empty file if nobody has touched it since it was made. */
    private void removeReserved(FileStat made) {
      try {
        if (ops.stat(real).equals(made)) {
          ops.delete(real);
        }
      } catch (FileOpsException e) {
        LOG.log(Level.WARNING, "an empty file may be left by a creation");
      }
    }

    private Refusal failed(Refusal.Step step, FileOpsException e, Optional<Path> leftover) {
      return new Refusal.WriteFailed(step, e.getMessage(), leftover);
    }

    /**
     * Reads the file again and gives it to the workspace. The bytes written were confirmed by the
     * read-back; reading them once more ties them to the description of the file system, without
     * which a change made in between would be taken for ours.
     */
    private Optional<FileSnapshot> reload() {
      Optional<FileSnapshot> snapshot =
          workspace.loader().load(path, Optional.empty()) instanceof LoadResult.Loaded loaded
              ? Optional.of(loaded.snapshot())
              : Optional.empty();
      snapshot.ifPresent(workspace::add);
      return snapshot;
    }

    private Written written() {
      FileSnapshot snapshot =
          reload()
              .orElseGet(() -> {
                // Gone already, or being written by another program: without a description, the
                // workspace finds it changed and looks again.
                FileSnapshot ours =
                    new FileSnapshot(
                        path, Optional.of(real), Optional.empty(), change.after(), List.of());
                workspace.add(ours);
                return ours;
              });
      List<WritePolicy.Reason> warnings = new ArrayList<>();
      if (change.policy() instanceof WritePolicy.Answer.Warn(WritePolicy.Reason reason)) {
        warnings.add(reason);
      }
      Optional.ofNullable(untold.remove(real)).ifPresent(warnings::addAll);
      return new Written(snapshot, new UndoToken(transaction, path), warnings);
    }

    private ReplacedNotConfirmed notConfirmed(
        WriteResult.Step step, String detail, Optional<FileSnapshot> snapshot) {
      Optional<Fingerprint> found = snapshot.flatMap(file -> file.content().fingerprint());
      Holds holds;
      if (found.isEmpty()) {
        holds = Holds.UNKNOWN;
      } else if (found.equals(change.after().fingerprint())) {
        holds = Holds.NEW_CONTENT;
      } else {
        holds =
            found.equals(change.base().text().fingerprint())
                ? Holds.OLD_CONTENT
                : Holds.OTHER_CONTENT;
      }
      return new ReplacedNotConfirmed(
          step, detail, holds, snapshot, new UndoToken(transaction, path));
    }
  }

  /** The result of the last look at the file before it is replaced. */
  private sealed interface Recheck {
    Recheck SAME = new Same();
    Recheck CHANGED = new Changed();

    record Same() implements Recheck {}

    record Changed() implements Recheck {}

    record Failed(FileOpsException failure) implements Recheck {}
  }

  /** Names, kinds, numbers and offsets only (SAFETY §4, S12). */
  private static void log(WriteRequest request, WriteResult result) {
    String name = request.name();
    switch (result) {
      case Written written -> LOG.log(Level.DEBUG, () -> name + ": written");
      case NoChange none -> LOG.log(Level.DEBUG, () -> name + ": no change");
      case Refused(List<Refusal> reasons) ->
          LOG.log(Level.WARNING, () -> name + ": refused, file untouched: " + describe(reasons));
      case ChangedOnDisk changed ->
          LOG.log(Level.WARNING, () -> name + ": given up, another program changed the file");
      case ReplacedNotConfirmed unconfirmed ->
          LOG.log(
              Level.WARNING,
              () ->
                  name
                      + ": replaced, not confirmed at "
                      + unconfirmed.step()
                      + ", the file holds "
                      + unconfirmed.holds());
      case RecoveryPending pending ->
          LOG.log(Level.WARNING, () -> name + ": refused, an earlier write has no conclusion");
    }
  }

  private static String describe(List<Refusal> reasons) {
    return reasons.stream()
        .map(reason ->
            switch (reason) {
              case Refusal.ByGate(GateFailure failure) ->
                  failure.check() + " " + failure.reason() + " at " + failure.offset();
              case Refusal.ByOperation(String key) -> key;
              case Refusal.Defect(String exception) -> exception;
              case Refusal.PlanDoesNotFit(var defect) -> defect.toString();
              case Refusal.Plain plain -> plain.toString();
              case Refusal other -> other.getClass().getSimpleName();
            })
        .collect(Collectors.joining(", "));
  }
}
