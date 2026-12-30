package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.orgcore.edit.LineDiff;
import orgami.store.Evaluator.Evaluation;

/**
 * Says what a change would do, as {@link WriteCoordinator#dryRun} does and with the same checks,
 * without a coordinator. It needs no application directory, takes no lock and starts no recovery:
 * it only reads. So it does not know what would keep a coordinator from writing at all, such as
 * another instance or an unsettled write.
 */
public final class DryRun {
  private final Evaluator evaluator;
  private final FilePlanner planner;

  /**
   * @param policy asked as before a write
   */
  public DryRun(Workspace workspace, WritePolicy policy) {
    this(
        new Evaluator(workspace, Objects.requireNonNull(policy)),
        new FilePlanner(workspace, policy, Optional.empty()));
  }

  DryRun(Evaluator evaluator, FilePlanner planner) {
    this.evaluator = evaluator;
    this.planner = planner;
  }

  /**
   * Says what a command would do with a file or a folder, and what each of its writes would change.
   * A write that is refused is told in its place; the command would then not be made at all.
   */
  public FilePreview of(FileCommand command) {
    FilePlanner.Wanted wanted = FilePlanner.Wanted.of(command.operation());
    return switch (planner.plan(wanted)) {
      case FilePlanner.Planned.Nothing() -> new FilePreview.NoChange();
      case FilePlanner.Planned.Refused(Path file, List<Refusal> reasons) ->
          new FilePreview.Refused(file, reasons);
      case FilePlanner.Planned.Ready(FilePlanner.Plan plan) ->
          new FilePreview.Change(
              command.operation().subject(),
              wanted.what() == JournalRecord.What.NEW_FOLDER
                  ? Optional.of(wanted.from())
                  : wanted.to(),
              plan.files(),
              plan.others(),
              plan.warnings(),
              command.writes().stream()
                  .map(write -> FilePreview.Write.of(write, of(write)))
                  .toList());
    };
  }

  /** Reads the file on the calling thread, and writes nothing anywhere. */
  public Preview of(WriteRequest request) {
    return switch (evaluator.evaluate(request)) {
      case Evaluation.Ready(Evaluator.Change change) ->
          new Preview.Change(
              LineDiff.between(change.base().text().source(), change.after().source()),
              change.verdict(),
              Optional.of(change.policy()));
      case Evaluation.Nothing nothing -> new Preview.NoChange();
      case Evaluation.Refused(List<Refusal> reasons, Optional<Evaluator.Rejected> rejected) ->
          rejected
              .<Preview>map(change ->
                  new Preview.Change(
                      LineDiff.between(change.before(), change.after()),
                      change.verdict(),
                      change.policy()))
              .orElseGet(() -> new Preview.Refused(reasons));
    };
  }
}
