package orgami.store;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.store.GateTarget.Extent;
import orgami.store.Operation.Outcome;

/** A session of the application on a drive, with a few operations to submit. */
final class Desk {
  static final Path APPLICATION = Path.of("/app").toAbsolutePath();
  static final Path ORG = Path.of("/org").toAbsolutePath();
  static final Path FILE = ORG.resolve("notes.org");
  static final Path OTHER = ORG.resolve("other.org");
  static final String OLD = "* One\nbody\n* Two\nmore\n";
  static final String OTHER_OLD = "* Elsewhere\n";
  static final Retention RETENTION = new Retention(30, 200);

  /** The processes that run, as a test wants them. */
  record Session(long pid) implements InstanceLock.Processes {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    @Override
    public InstanceLock.Owner self() {
      return new InstanceLock.Owner(pid, Optional.of(START.plusSeconds(60 * pid)));
    }

    /** No other process runs: those of earlier sessions have ended. */
    @Override
    public Optional<InstanceLock.Owner> find(long other) {
      return other == pid ? Optional.of(self()) : Optional.empty();
    }
  }

  final FileOps ops;
  final Workspace workspace;
  final WriteCoordinator coordinator;

  Desk(FileOps ops, long pid) {
    this(ops, pid, SyntaxResolver.DEFAULTS, WritePolicy.ALWAYS, Runnable::run);
  }

  Desk(FileOps ops, long pid, SyntaxResolver resolver, WritePolicy policy, Executor executor) {
    this.ops = ops;
    this.workspace = new Workspace(ops, settings(), resolver, Runnable::run);
    // Later in each session, so that a lock cut short by a power loss is stale.
    Instant now = Instant.parse("2026-01-02T03:04:05.678Z").plus(Duration.ofMinutes(pid));
    this.coordinator =
        new WriteCoordinator(
            workspace, APPLICATION, RETENTION, policy, executor, () -> now, new Session(pid));
  }

  static WorkspaceSettings settings() {
    return new WorkspaceSettings(
        List.of(ORG), List.of("**/*.org"), List.of("**/.*"), List.of("**/*.org_archive"), 1 << 20);
  }

  static MemoryFileOps drive() {
    MemoryFileOps memory = new MemoryFileOps(WriteSequence.CLOCK);
    memory.putDirectory(APPLICATION);
    memory.putDirectory(ORG);
    memory.putFile(FILE, WriteSequence.bytes(OLD));
    memory.putFile(OTHER, WriteSequence.bytes(OTHER_OLD));
    return memory;
  }

  /** The result, or the stop of the program that {@link FaultyFileOps} played. */
  static <T> T await(CompletableFuture<T> future) {
    try {
      return future.join();
    } catch (CompletionException e) {
      if (e.getCause() instanceof Error error) {
        throw error;
      }
      throw e;
    }
  }

  WriteResult write(WriteRequest request) {
    return await(coordinator.submit(request));
  }

  // Operations.

  static EntryRef ref(String text, int entry) {
    return EntryRef.capture(Change.parse(text), entry);
  }

  /** Adds a line at the end of the own text of an entry. */
  static Operation line(String line) {
    return base -> new Outcome.Change(linePlan(base.text().document(), base.entry(), line));
  }

  static EditPlan linePlan(Document document, OptionalInt entry, String line) {
    int index = entry.orElseThrow();
    int end = OwnSpans.of(document).entry(index).end();
    return new EditPlan(
        List.of(TextEdit.insert(end, line + "\n")),
        List.of(Region.lines(index, new Span(end, end))),
        StructuralDelta.of(
            FinalNewline.KEPT,
            new Modified(index, DocumentOutline.of(document).entries().get(index))));
  }

  static WriteRequest addLine(Path file, String text, int entry, String line) {
    return WriteRequest.entry("add-line", file, ref(text, entry), Extent.ENTRY, line(line));
  }

  /** Adds a line to the first entry of {@link #OLD}. */
  static WriteRequest addLine(String line) {
    return addLine(FILE, OLD, 0, line);
  }

  /** Adds an entry at the end of a file, which may be empty. */
  static Operation entry(String text) {
    return base -> {
      Document document = base.text().document();
      int count = document.allEntries().size();
      int end = document.source().length();
      return new Outcome.Change(
          new EditPlan(
              List.of(TextEdit.insert(end, text)),
              Region.covering(OwnSpans.of(document), new Span(end, end)),
              StructuralDelta.of(
                  FinalNewline.KEPT, new Added(count, Change.outline(text).entries().getFirst()))));
    };
  }

  /** Removes an entry without child. */
  static Operation removal() {
    return base -> {
      int index = base.entry().orElseThrow();
      Span span = OwnSpans.of(base.text().document()).entry(index);
      return new Outcome.Change(
          new EditPlan(
              List.of(TextEdit.delete(span)),
              List.of(Region.lines(index, span)),
              StructuralDelta.of(FinalNewline.KEPT, new Removed(index))));
    };
  }
}
