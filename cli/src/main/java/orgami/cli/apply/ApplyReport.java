package orgami.cli.apply;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import orgami.cli.CommandFiles;
import orgami.engine.links.LinkChanges;
import orgami.engine.operations.Outcome;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.LineDiff.Kind;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.TextPosition;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FilePreview;
import orgami.store.FileResult;
import orgami.store.FileSnapshot;
import orgami.store.Fingerprint;
import orgami.store.GateVerdict;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.StartUp;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/**
 * Prints what became of a change: paths, places, counts, hashes and the names of outcomes. Text of
 * a file is printed only if the user asked for the difference (DEC-017).
 */
final class ApplyReport {
  private final PrintStream out;
  private final Path root;
  private final boolean diff;

  /**
   * @param root paths are printed from there
   * @param diff whether to print the difference, which holds text of the files
   */
  ApplyReport(PrintStream out, Path root, boolean diff) {
    this.out = out;
    this.root = root;
    this.diff = diff;
  }

  void line(String text) {
    out.println(text);
  }

  private void field(String name, String value) {
    out.printf("  %-9s%s%n", name, value);
  }

  private String shown(Path file) {
    return CommandFiles.printable(file.startsWith(root) ? root.relativize(file) : file);
  }

  /** Starts the part of one file. */
  void file(Change change) {
    file(change.operation().name(), change.place().path());
  }

  void file(String operation, Path path) {
    line(operation);
    field("file", shown(path));
  }

  /** Prints the files whose links need the new path of another one. */
  void links(LinkChanges links) {
    links
        .changed()
        .forEach((file, changed) ->
            line(
                "links to change: "
                    + (changed.links() + changed.locations())
                    + " in "
                    + shown(file)));
    links
        .left()
        .forEach((file, reasons) ->
            reasons.forEach((reason, count) ->
                line("links left behind: " + count + " in " + shown(file) + ", " + reason)));
  }

  /** Prints what would become of a file. Returns whether it would be done. */
  boolean files(FileCommand command, FilePreview preview) {
    start(command);
    return switch (preview) {
      case FilePreview.NoChange _ -> {
        outcome("no change");
        yield true;
      }
      case FilePreview.Refused(_, List<Refusal> reasons) -> {
        refused(reasons);
        yield false;
      }
      case FilePreview.Change change -> {
        if (command.operation() instanceof FileOperation.TrashFolder) {
          field("goes", change.files().size() + " Org, " + change.others().size() + " other");
          change.files().forEach(file -> field("org", shown(file)));
          change.others().forEach(file -> field("other", shown(file)));
        }
        outcome("would be done");
        warnings(change.warnings());
        yield true;
      }
    };
  }

  /** Prints what became of a file. Returns whether it is as wanted. */
  boolean files(FileCommand command, FileResult result) {
    start(command);
    return switch (result) {
      case FileResult.Done done -> {
        outcome("done");
        field("write", done.undo().steps().getLast().transaction().toString());
        warnings(done.warnings());
        yield true;
      }
      case FileResult.NoChange _ -> {
        outcome("no change");
        yield true;
      }
      case FileResult.NothingDone(_, WriteResult why) -> {
        why(why);
        yield false;
      }
      case FileResult.HalfDone(_, _, WriteResult why, _) -> {
        why(why);
        yield false;
      }
      case FileResult.NotConfirmed open -> {
        outcome("not confirmed: the next start says where the file is");
        field("write", open.undo().steps().getLast().transaction().toString());
        yield false;
      }
    };
  }

  private void start(FileCommand command) {
    line(command.operation().name());
    field("file", shown(command.operation().subject()));
    if (command.operation() instanceof FileOperation.MoveFile move) {
      field("to", shown(move.to()));
      field("content", hash(move.seen()));
    } else if (command.operation() instanceof FileOperation.TrashFile trash) {
      field("content", hash(trash.seen()));
    }
  }

  private void why(WriteResult why) {
    switch (why) {
      case WriteResult.Refused(List<Refusal> reasons) -> refused(reasons);
      case WriteResult.ChangedOnDisk _ ->
          outcome("not done: another program changed the file meanwhile");
      case WriteResult.RecoveryPending _ ->
          outcome("not done: an earlier write of this file has no conclusion yet");
      case WriteResult.Written _, WriteResult.NoChange _, WriteResult.ReplacedNotConfirmed _ ->
          throw new IllegalStateException("no reason: " + why.getClass().getSimpleName());
    }
  }

  void outcome(String text) {
    field("outcome", text);
  }

  /** Whether a dry run found that the change would be written; prints nothing. */
  static boolean isPossible(Preview preview, boolean despiteLock) {
    return preview
            instanceof Preview.Change(_, GateVerdict.Passed _, Optional<WritePolicy.Answer> policy)
        && (despiteLock || !(policy.orElseThrow() instanceof WritePolicy.Answer.Refuse));
  }

  /** Prints what a dry run found. Returns whether the change would be written. */
  boolean preview(Preview preview, Watch watched, boolean despiteLock) {
    switch (preview) {
      case Preview.NoChange _ -> outcome("no change");
      case Preview.Refused(List<Refusal> reasons) -> refused(reasons, watched);
      case Preview.Change(_, GateVerdict.Refused(var failures), _) ->
          refused(failures.stream().<Refusal>map(Refusal.ByGate::new).toList(), watched);
      case Preview.Change(_, GateVerdict.Passed _, Optional<WritePolicy.Answer> policy) -> {
        List<WritePolicy.Reason> signs =
            switch (policy.orElseThrow()) {
              case WritePolicy.Answer.Allow _ -> List.of();
              case WritePolicy.Answer.Warn(List<WritePolicy.Reason> reasons) -> reasons;
              case WritePolicy.Answer.Refuse(List<WritePolicy.Reason> reasons) -> reasons;
            };
        if (policy.get() instanceof WritePolicy.Answer.Refuse && !despiteLock) {
          refused(List.of(new Refusal.ByPolicy(signs)), watched);
          return false;
        }
        outcome("would be written");
        warnings(signs);
        change(watched, Optional.empty());
        return true;
      }
    }
    return false;
  }

  /** Prints how a write ended. */
  void result(WriteResult result, Watch watched) {
    switch (result) {
      case WriteResult.Written written -> {
        outcome("written");
        field("write", written.undo().transaction().toString());
        warnings(written.warnings());
        change(watched, Optional.of(written.snapshot()));
      }
      case WriteResult.NoChange _ -> outcome("no change");
      case WriteResult.Refused(List<Refusal> reasons) -> refused(reasons, watched);
      case WriteResult.ChangedOnDisk _ ->
          outcome("not written: another program changed the file meanwhile");
      case WriteResult.ReplacedNotConfirmed open -> {
        outcome("not confirmed at " + open.step() + ": the file holds " + open.holds());
        field("write", open.undo().transaction().toString());
      }
      case WriteResult.RecoveryPending _ ->
          outcome("not written: an earlier write of this file has no conclusion yet");
    }
  }

  private void warnings(List<WritePolicy.Reason> warnings) {
    warnings.forEach(reason -> field("warning", reason.key()));
  }

  private void refused(List<Refusal> reasons) {
    refused(reasons, Optional.empty());
  }

  private void refused(List<Refusal> reasons, Watch watched) {
    refused(reasons, watched.last());
  }

  /**
   * Prints reasons without their details, some of which come from other programs.
   *
   * @param last what the operation answered last, if there is one
   */
  private void refused(List<Refusal> reasons, Optional<Watched.Answer> last) {
    for (Refusal reason : reasons) {
      outcome(
          switch (reason) {
            case Refusal.ByOperation(String key) -> byOperation(key, last);
            case Refusal.Plain plain -> "refused " + plain;
            case Refusal.ReadOnlyFile(var why) ->
                "refused READ_ONLY_FILE " + why.getClass().getSimpleName();
            case Refusal.WouldBeReadOnly(var why) ->
                "refused WOULD_BE_READ_ONLY " + why.getClass().getSimpleName();
            case Refusal.EntryNotResolved(var failure) -> "refused ENTRY_NOT_RESOLVED " + failure;
            case Refusal.ByPolicy(var why) ->
                "refused BY_POLICY "
                    + String.join(" ", why.stream().map(WritePolicy.Reason::key).toList());
            case Refusal.PlanDoesNotFit(var defect) -> "refused PLAN_DOES_NOT_FIT " + defect.kind();
            case Refusal.ByGate(var failure) ->
                "refused BY_GATE " + failure.reason() + " at offset " + failure.offset();
            case Refusal.WorkspaceReadOnly(var part, _) -> "refused WORKSPACE_READ_ONLY " + part;
            case Refusal.OtherInstance(var process) ->
                "refused OTHER_INSTANCE"
                    + (process.isPresent() ? " process " + process.getAsLong() : "");
            case Refusal.WriteFailed(var step, _, _) -> "refused WRITE_FAILED " + step;
            case Refusal.Defect(String exception) -> "refused DEFECT " + exception;
          });
    }
  }

  /** The store has the key; the operation knew the place, or the question. */
  private static String byOperation(String key, Optional<Watched.Answer> last) {
    if (last.isPresent()) {
      Watched.Answer answer = last.get();
      if (answer.outcome() instanceof Outcome.Refused(var reason, int offset)
          && reason.key().equals(key)) {
        return "refused " + reason + " at " + place(answer.text(), offset);
      }
      if (answer.outcome() instanceof Outcome.NeedsInput(Outcome.Question question)
          && key.equals(OperationRequests.NEEDS_INPUT)) {
        return "needs input " + question + ": answer with " + options(question);
      }
    }
    return "refused " + key;
  }

  private static String options(Outcome.Question question) {
    return switch (question) {
      case NOTE, STATE_NOTE, CLOSING_NOTE, SCHEDULE_NOTE, DEADLINE_NOTE, REFILE_NOTE, CLOCK_NOTE ->
          "--note, --note-file or --no-note";
      case RUNNING_CLOCK -> OperationTable.RUNNING_CLOCK;
      case MANY_REPETITIONS -> "--continue-far, or leave the entry as it is";
    };
  }

  private static String place(SourceText text, int offset) {
    int at = Math.min(offset, text.length());
    TextPosition position = text.positionAt(at);
    return "line " + (position.line() + 1) + ", byte " + bytes(text, 0, at);
  }

  private static int bytes(SourceText text, int start, int end) {
    return text.text().substring(start, end).getBytes(StandardCharsets.UTF_8).length;
  }

  private static String hash(Fingerprint content) {
    return "sha256 " + content.sha256() + ", " + content.size() + " bytes";
  }

  private static Fingerprint fingerprint(SourceText text) {
    return Fingerprint.of(text.text().getBytes(StandardCharsets.UTF_8));
  }

  /**
   * @param written the file as it was read again; without it, the hash is that of the planned text
   */
  private void change(Watch watched, Optional<FileSnapshot> written) {
    Watched.Answer answer = watched.last().orElseThrow();
    if (!(answer.outcome() instanceof Outcome.Planned(EditPlan plan))) {
      throw new IllegalStateException("a change without a plan");
    }
    SourceText before = answer.text();
    SourceText after = plan.apply(before).text();
    field("before", hash(fingerprint(before)));
    field(
        "after",
        written
            .map(file ->
                file.content().fingerprint().map(ApplyReport::hash).orElse("cannot be read"))
            .orElseGet(() -> hash(fingerprint(after))));
    edits(plan, before, after);
    LineDiff lines = LineDiff.between(before, after);
    field("lines", "+" + count(lines, Kind.ADDED) + " -" + count(lines, Kind.REMOVED));
    if (diff) {
      UnifiedDiff.lines(lines).forEach(this::line);
    }
  }

  private static long count(LineDiff diff, Kind kind) {
    return diff.lines().stream().filter(line -> line.kind() == kind).count();
  }

  private void edits(EditPlan plan, SourceText before, SourceText after) {
    int shift = 0;
    for (TextEdit edit : plan.edits()) {
      int start = edit.start() + shift;
      int end = start + edit.replacement().length();
      field("edit", range(before, edit.start(), edit.end()) + " -> " + range(after, start, end));
      shift += edit.growth();
    }
  }

  /** Bytes from 0, the end excluded; lines from 1, both included. */
  private static String range(SourceText text, int start, int end) {
    int first = text.positionAt(start).line() + 1;
    int last = text.positionAt(end > start ? end - 1 : end).line() + 1;
    int from = bytes(text, 0, start);
    return "bytes "
        + from
        + "-"
        + (from + bytes(text, start, end))
        + (first == last ? " line " + first : " lines " + first + "-" + last);
  }

  /** Prints what opening the application directory found, if anything. */
  void startUp(StartUp found) {
    if (!found.interrupted().isEmpty()) {
      field("found", found.interrupted().size() + " interrupted writes");
    }
    long twice =
        found.interrupted().stream()
            .filter(one -> one.conclusion() == StartUp.Conclusion.IN_BOTH_PLACES)
            .count();
    if (twice > 0) {
      field("found", twice + " files in two places, on their way to another volume");
    }
    if (!found.halfPairs().isEmpty()) {
      field("found", found.halfPairs().size() + " moves to another file that were half done");
    }
    if (found.damagedParts() > 0 || !found.problems().isEmpty()) {
      field(
          "found",
          found.damagedParts()
              + " damaged parts of the journal, "
              + found.problems().size()
              + " problems");
    }
  }
}
