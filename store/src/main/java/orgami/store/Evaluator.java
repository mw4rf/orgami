package orgami.store;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.orgcore.edit.EditDefect;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.text.SourceText;
import orgami.store.EntryRef.Resolution;
import orgami.store.FileLoader.LoadResult;
import orgami.store.GateTarget.Located;
import orgami.store.Operation.Outcome;
import orgami.store.WritePolicy.Answer;

/**
 * Steps 2 to 8 of a transaction (plan/SAFETY.md §3): from what is on the disk to what would be
 * written. Changes nothing and does not know the vault nor the journal, so that a dry run goes
 * exactly as far as a write before it writes.
 */
final class Evaluator {
  /** What came out of a request. */
  sealed interface Evaluation {
    /** Every check passed. */
    record Ready(Change change) implements Evaluation {}

    /** There is nothing to change. */
    record Nothing(Optional<FileSnapshot> snapshot) implements Evaluation {}

    /**
     * @param rejected what would have changed, if it came that far
     */
    record Refused(List<Refusal> reasons, Optional<Rejected> rejected) implements Evaluation {
      static Refused because(Refusal reason) {
        return new Refused(List.of(reason), Optional.empty());
      }
    }
  }

  /**
   * A change that the gate or the policy refuses.
   *
   * @param policy empty if the gate refuses: the policy was not asked
   */
  record Rejected(
      SourceText before, SourceText after, GateVerdict verdict, Optional<Answer> policy) {}

  /**
   * The file that a change starts from.
   *
   * @param path as in the request
   * @param real with symbolic links resolved
   * @param snapshot the file as read; empty if it is to be created
   * @param text what it holds; an empty text if it is to be created
   */
  record Base(Path path, Path real, Optional<FileSnapshot> snapshot, OrgText text) {
    boolean isNew() {
      return snapshot.isEmpty();
    }
  }

  /**
   * What is to be written.
   *
   * @param content the bytes that the gate has checked
   * @param after the same, parsed with the settings that the new text gives
   * @param inverse leads from the content back to the base
   */
  record Change(
      Base base,
      byte[] content,
      OrgText after,
      List<ByteEdit> inverse,
      GateVerdict verdict,
      Answer policy) {}

  /** A step that ends the evaluation. */
  private static final class Ended extends Exception {
    private static final long serialVersionUID = 1L;
    private final transient Evaluation evaluation;

    Ended(Evaluation evaluation) {
      super(null, null, false, false);
      this.evaluation = evaluation;
    }

    Ended(Refusal reason) {
      this(Evaluation.Refused.because(reason));
    }

    Ended(List<? extends Refusal> reasons) {
      this(new Evaluation.Refused(List.copyOf(reasons), Optional.empty()));
    }
  }

  private final FileOps ops;
  private final FileLoader loader;
  private final WorkspaceScanner scanner;
  private final Gate gate;
  private final WritePolicy policy;

  Evaluator(Workspace workspace, WritePolicy policy) {
    this.ops = workspace.ops();
    this.loader = workspace.loader();
    this.scanner = workspace.scanner();
    this.gate = new Gate(workspace.settings().maxFileSize());
    this.policy = policy;
  }

  Evaluation evaluate(WriteRequest request) {
    try {
      return new Evaluation.Ready(change(request));
    } catch (Ended e) {
      return e.evaluation;
    } catch (RuntimeException e) {
      // The operation, the settings and the policy are foreign code.
      return Evaluation.Refused.because(new Refusal.Defect(e.getClass().getName()));
    }
  }

  private Change change(WriteRequest request) throws Ended {
    if (!scanner.takes(request.file())) {
      throw new Ended(Refusal.Plain.NOT_IN_WORKSPACE);
    }
    boolean create = request.target() instanceof WriteTarget.NewFile;
    Base base = create ? baseOfNewFile(request) : baseOfFile(request);
    OrgText text = base.text();
    GateTarget target = locate(request.target(), text);

    OptionalInt entry =
        target instanceof Located located ? OptionalInt.of(located.entry()) : OptionalInt.empty();
    EditPlan plan =
        switch (request.operation().plan(new Operation.Base(base.path(), text, entry))) {
          case Outcome.Change(EditPlan found) -> found;
          case Outcome.NoChange() -> throw new Ended(new Evaluation.Nothing(base.snapshot()));
          case Outcome.Refused(String key) -> throw new Ended(new Refusal.ByOperation(key));
        };
    if (plan.edits().isEmpty()) {
      throw new Ended(new Evaluation.Nothing(base.snapshot()));
    }
    Optional<EditDefect> defect = plan.defectIn(text.source());
    if (defect.isPresent()) {
      throw new Ended(new Refusal.PlanDoesNotFit(defect.get()));
    }
    SourceText after = plan.apply(text.source()).text();

    GateVerdict verdict =
        gate.check(new GateInput(text.document(), text.settings(), plan, after, target));
    if (!(verdict instanceof GateVerdict.Passed passed)) {
      List<Refusal> reasons =
          ((GateVerdict.Refused) verdict)
              .failures().stream().<Refusal>map(Refusal.ByGate::new).toList();
      Rejected rejected = new Rejected(text.source(), after, verdict, Optional.empty());
      throw new Ended(new Evaluation.Refused(reasons, Optional.of(rejected)));
    }
    byte[] content = passed.content();
    if (after.equals(text.source())) {
      throw new Ended(new Evaluation.Nothing(base.snapshot()));
    }
    OrgText written = readBack(request.file(), content);
    List<ByteEdit> inverse = PlanBytes.of(plan.inverse(text.document(), passed.after()), after);

    Answer answer = policy.mayWrite(base.path(), base.real());
    if (answer instanceof Answer.Refuse(List<WritePolicy.Reason> reasons)) {
      if (!request.overridesPolicy()) {
        Rejected rejected = new Rejected(text.source(), after, verdict, Optional.of(answer));
        throw new Ended(
            new Evaluation.Refused(List.of(new Refusal.ByPolicy(reasons)), Optional.of(rejected)));
      }
      answer = new Answer.Warn(reasons);
    }
    return new Change(base, content, written, inverse, verdict, answer);
  }

  /** The file as it is on the disk now (SAFETY S6), whatever the workspace shows. */
  private Base baseOfFile(WriteRequest request) throws Ended {
    FileSnapshot snapshot =
        switch (loader.load(request.file(), Optional.empty())) {
          case LoadResult.Loaded loaded -> loaded.snapshot();
          case LoadResult.Missing() -> throw new Ended(Refusal.Plain.FILE_NOT_FOUND);
          case LoadResult.Unstable() -> throw new Ended(Refusal.Plain.FILE_KEEPS_CHANGING);
        };
    boolean archive = request.target() instanceof WriteTarget.WholeFile(boolean yes) && yes;
    refuse(snapshot.readOnlyReasons(), archive);
    // Without a reason to be read-only, there is a text and a real path.
    return new Base(
        request.file(),
        snapshot.realPath().orElseThrow(),
        Optional.of(snapshot),
        (OrgText) snapshot.content());
  }

  private Base baseOfNewFile(WriteRequest request) throws Ended {
    Path file = request.file();
    // First, as to look for a device under its name would open it. The operation is not asked.
    if (!FileNames.fit(ops, file)) {
      throw new Ended(Refusal.Plain.FILE_NAME);
    }
    if (!FileNames.reachable(ops, file)) {
      throw new Ended(Refusal.Plain.PATH_TOO_LONG);
    }
    Path real;
    try {
      real = ops.realPath(file.getParent()).resolve(file.getFileName());
    } catch (FileOpsException e) {
      throw new Ended(
          e.kind() == FileOpsException.Kind.NOT_FOUND
              ? Refusal.Plain.DIRECTORY_NOT_FOUND
              : located(e));
    }
    try {
      ops.stat(real);
      throw new Ended(Refusal.Plain.FILE_EXISTS);
    } catch (FileOpsException e) {
      if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
        throw new Ended(located(e));
      }
    }
    WriteTarget.NewFile target = (WriteTarget.NewFile) request.target();
    if (target.distinct()) {
      requireNoNameAlike(real);
    }
    refuse(loader.reasonsNotToCreate(file, real), target.archive());
    return new Base(file, real, Optional.empty(), readBack(file, new byte[0]));
  }

  private void requireNoNameAlike(Path real) throws Ended {
    try {
      for (Path taken : ops.list(real.getParent())) {
        if (FileNames.alike(taken, real)) {
          throw new Ended(Refusal.Plain.FILE_EXISTS);
        }
      }
    } catch (FileOpsException e) {
      throw new Ended(located(e));
    }
  }

  private static Refusal located(FileOpsException e) {
    return new Refusal.WriteFailed(Refusal.Step.LOCATE, e.getMessage(), Optional.empty());
  }

  private static void refuse(List<ReadOnlyReason> reasons, boolean archive) throws Ended {
    List<Refusal.ReadOnlyFile> refusals =
        reasons.stream()
            .filter(reason -> !(archive && reason instanceof ReadOnlyReason.Archive))
            .map(Refusal.ReadOnlyFile::new)
            .toList();
    if (!refusals.isEmpty()) {
      throw new Ended(refusals);
    }
  }

  /** Reads bytes as the file will be read once it holds them: it must still be writable. */
  private OrgText readBack(Path file, byte[] content) throws Ended {
    FileContent read = loader.read(file, content);
    if (read.readOnlyReason().isPresent()) {
      throw new Ended(new Refusal.WouldBeReadOnly(read.readOnlyReason().get()));
    }
    return (OrgText) read;
  }

  private static GateTarget locate(WriteTarget target, OrgText text) throws Ended {
    if (!(target instanceof WriteTarget.Entry(EntryRef ref, GateTarget.Extent extent))) {
      return new GateTarget.WholeFile();
    }
    return switch (ref.resolve(text.document())) {
      case Resolution.Found(int entry) -> new Located(entry, ref.reference(), extent);
      case Resolution.Failure failure -> throw new Ended(new Refusal.EntryNotResolved(failure));
    };
  }
}
