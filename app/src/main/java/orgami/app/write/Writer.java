package orgami.app.write;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.write.Outcome.Blocked;
import orgami.app.write.Outcome.Finished;
import orgami.app.write.Outcome.GivenUp;
import orgami.app.write.Outcome.Obstacle;
import orgami.app.write.Outcome.Rehearsed;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.Span;
import orgami.store.FileSnapshot;
import orgami.store.OrgText;
import orgami.store.Refusal;
import orgami.store.UndoToken;
import orgami.store.WriteCoordinator;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

/**
 * The only way of the interface to the Org files. It carries what the user asks for to the {@link
 * WriteCoordinator} of the session, and says what became of it; it never says what the files hold:
 * the state of the session does. It keeps what can be undone.
 *
 * <p>For the JavaFX Application Thread, except the methods for the session, which belong to the
 * thread of the session. There the changes are prepared, in the order in which they were asked for.
 */
public final class Writer {
  private static final Logger LOG = System.getLogger(Writer.class.getName());

  /** Older writes can still be undone from their backups. */
  private static final int MAX_UNDO = 200;

  /** The part of the session that writes needs. */
  public interface Host {
    /** Runs something on the thread of the session. */
    void post(Runnable work);

    /**
     * Publishes the state with what was just written, before its result is told: the workspace
     * gives its news later, on a thread of its own.
     */
    void catchUp();

    /** Looks for changes in the files, after a write that did not take place. */
    void rescan();
  }

  /** A write that can be undone, or an undo that can be redone. */
  private record Step(String operation, UndoToken token) {}

  /** What can be written now. */
  private record Target(
      Preferences preferences, OperationRequests requests, Optional<Obstacle> obstacle) {}

  /** Changes that were asked for together. */
  private static final class Batch {
    private final Deque<Change> changes = new ArrayDeque<>();
    private final Target target;
    private final Consumer<List<Outcome>> done;
    private final List<Outcome> outcomes = new ArrayList<>();

    Batch(List<Change> changes, Target target, Consumer<List<Outcome>> done) {
      this.changes.addAll(changes);
      this.target = target;
      this.done = done;
    }
  }

  private final Host host;
  private final ReadOnlyObjectWrapper<Optional<String>> undoable =
      new ReadOnlyObjectWrapper<>(this, "undoable", Optional.empty());
  private final ReadOnlyObjectWrapper<Optional<String>> redoable =
      new ReadOnlyObjectWrapper<>(this, "redoable", Optional.empty());

  // For the JavaFX Application Thread.
  private NotePrompt prompt = (_, _, answer) -> answer.accept(Optional.empty());
  private Consumer<Outcome> listener = _ -> {};

  // For the thread of the session.
  private Optional<Target> target = Optional.empty();
  private Optional<WriteCoordinator> coordinator = Optional.empty();
  private final List<Runnable> waiting = new ArrayList<>();
  private final Deque<Step> undo = new ArrayDeque<>();
  private final Deque<Step> redo = new ArrayDeque<>();

  public Writer(Host host) {
    this.host = host;
  }

  // --- For the interface -----------------------------------------------------

  /** Sets what asks for the note that a change wants. */
  public void setNotePrompt(NotePrompt prompt) {
    this.prompt = prompt;
  }

  /** Sets what tells the user what became of each change, undo and redo. */
  public void setOnOutcome(Consumer<Outcome> listener) {
    this.listener = listener;
  }

  /** The name of the operation that {@link #undo} would undo; empty if there is none. */
  public ReadOnlyObjectProperty<Optional<String>> undoableProperty() {
    return undoable.getReadOnlyProperty();
  }

  /** The name of the operation that {@link #redo} would make again; empty if there is none. */
  public ReadOnlyObjectProperty<Optional<String>> redoableProperty() {
    return redoable.getReadOnlyProperty();
  }

  /** Makes a change. */
  public void submit(Change change, Consumer<Outcome> done) {
    submit(List.of(change), outcomes -> done.accept(outcomes.getLast()));
  }

  /**
   * Makes changes one after the other, one write for each. The first one that is not made ends it.
   *
   * @param done receives what became of those that were tried
   */
  public void submit(List<Change> changes, Consumer<List<Outcome>> done) {
    if (changes.isEmpty()) {
      done.accept(List.of());
      return;
    }
    List<Change> ordered = inTextOrder(changes);
    host.post(() -> {
      if (target.isEmpty()) {
        Outcome closed = new Blocked(changes.getFirst().entry().path(), Obstacle.CLOSED);
        tell(closed);
        Platform.runLater(() -> done.accept(List.of(closed)));
        return;
      }
      next(new Batch(ordered, target.get(), done));
    });
  }

  /** Writes what the policy has refused, once the user has decided so. */
  public void submitOverriding(Finished refused) {
    WriteRequest request = refused.overriding().orElseThrow();
    host.post(() ->
        whenOpen(open ->
            open.submit(request)
                .thenAccept(result ->
                    host.post(() -> {
                      record(refused.operation(), result);
                      tell(Finished.of(refused.operation(), refused.file(), result, request));
                    }))));
  }

  /** Undoes the last write. */
  public void undo() {
    host.post(() -> back(undo, redo));
  }

  /** Makes again what was undone last. */
  public void redo() {
    host.post(() -> back(redo, undo));
  }

  /**
   * The changes of a file, in the order of its text: a change of an entry may rewrite the
   * statistics cookie in the title of those above it, which would then not be found.
   */
  private static List<Change> inTextOrder(List<Change> changes) {
    List<Path> files = changes.stream().map(change -> change.entry().path()).distinct().toList();
    return changes.stream()
        .sorted(
            Comparator.<Change>comparingInt(change -> files.indexOf(change.entry().path()))
                .thenComparingInt(change -> change.entry().info().entry().span().start()))
        .toList();
  }

  // --- For the session, on its thread ----------------------------------------

  /**
   * Accepts changes from now on; they wait for {@link #open}. What came before is refused.
   *
   * @param obstacle why nothing may be written, if so; {@link #open} is then not called
   */
  public void prepare(
      Preferences preferences, OperationRequests requests, Optional<Obstacle> obstacle) {
    close();
    target = Optional.of(new Target(preferences, requests, obstacle));
  }

  /** Gives the coordinator that writes. */
  public void open(WriteCoordinator opened) {
    coordinator = Optional.of(opened);
    List<Runnable> ready = List.copyOf(waiting);
    waiting.clear();
    ready.forEach(Runnable::run);
  }

  /** Refuses everything, until the next {@link #prepare}. */
  public void close() {
    target = Optional.empty();
    coordinator = Optional.empty();
    waiting.clear();
    if (!undo.isEmpty() || !redo.isEmpty()) {
      undo.clear();
      redo.clear();
      showSteps();
    }
  }

  private void whenOpen(Consumer<WriteCoordinator> work) {
    if (coordinator.isPresent()) {
      work.accept(coordinator.get());
    } else {
      waiting.add(() -> work.accept(coordinator.orElseThrow()));
    }
  }

  private void next(Batch batch) {
    Change change = batch.changes.poll();
    if (change == null) {
      Platform.runLater(() -> batch.done.accept(List.copyOf(batch.outcomes)));
      return;
    }
    if (batch.target.obstacle().isPresent()) {
      finish(batch, new Blocked(change.entry().path(), batch.target.obstacle().get()));
      return;
    }
    try {
      Operation operation = change.operation().apply(new NoteInput.Unasked());
      Optional<Question> question =
          batch
              .target
              .requests()
              .question(operation, change.entry().file(), change.entry().place());
      if (question.isEmpty()) {
        send(batch, change, operation);
        return;
      }
      Platform.runLater(() ->
          prompt.ask(
              question.get(),
              change.entry(),
              answer ->
                  host.post(() -> {
                    if (answer.isEmpty()) {
                      finish(batch, new GivenUp());
                    } else {
                      send(batch, change, change.operation().apply(answer.get()));
                    }
                  })));
    } catch (RuntimeException e) {
      finish(batch, defect(change, e));
    }
  }

  private void send(Batch batch, Change change, Operation operation) {
    Path file = change.entry().path();
    if (target.filter(now -> now == batch.target).isEmpty()) {
      finish(batch, new Blocked(file, Obstacle.CLOSED));
      return;
    }
    WriteRequest request;
    try {
      request =
          batch
              .target
              .requests()
              .onEntry(
                  operation, file, change.entry().reference(Change.changesIdentifier(operation)));
    } catch (RuntimeException e) {
      finish(batch, defect(change, e));
      return;
    }
    if (batch.target.preferences().safety().dryRun()) {
      whenOpen(open ->
          open.dryRun(request)
              .thenAccept(preview ->
                  host.post(() -> finish(batch, new Rehearsed(operation.name(), file, preview)))));
      return;
    }
    whenOpen(open ->
        open.submit(request)
            .thenAccept(result ->
                host.post(() -> {
                  record(operation.name(), result);
                  if (result instanceof Written written) {
                    follow(batch, written.snapshot());
                  }
                  finish(batch, Finished.of(operation.name(), file, result, request));
                })));
  }

  /** The message of an exception may hold a text of a file. */
  private static Outcome defect(Change change, RuntimeException e) {
    LOG.log(Level.ERROR, "A change could not be prepared: {0}", e.getClass().getName());
    return new Finished(
        "",
        change.entry().path(),
        new WriteResult.Refused(List.of(new Refusal.Defect(e.getClass().getName()))),
        Optional.empty());
  }

  private void finish(Batch batch, Outcome outcome) {
    batch.outcomes.add(outcome);
    if (!outcome.goesOn()) {
      batch.changes.clear();
    }
    tell(outcome);
    next(batch);
  }

  private void tell(Outcome outcome) {
    if (outcome instanceof Finished finished) {
      host.catchUp();
      if (!finished.goesOn()) {
        host.rescan();
      }
    }
    Platform.runLater(() -> listener.accept(outcome));
  }

  /**
   * Looks for the other entries of a batch in the file that was just written: the write may have
   * changed what designates them, such as a statistics cookie in the title of their parent. An
   * entry whose own text is not what was selected stays as it was, and is refused if the store does
   * not find it.
   */
  private static void follow(Batch batch, FileSnapshot written) {
    if (batch.changes.stream().noneMatch(change -> change.entry().path().equals(written.path()))
        || !(written.content() instanceof OrgText text)) {
      return;
    }
    OrgFile file =
        new OrgFile(
            written.path(),
            text.document(),
            new SettingsReader(batch.target.preferences()).settings(text.document()));
    List<EntryInfo> now = FileOutline.of(file).entries();
    List<Change> changes = List.copyOf(batch.changes);
    batch.changes.clear();
    for (Change change : changes) {
      SelectedEntry entry = change.entry();
      int index = entry.path().equals(written.path()) ? entry.index() : now.size();
      boolean same = index < now.size() && ownText(now.get(index)).equals(ownText(entry.info()));
      batch.changes.add(
          same ? new Change(new SelectedEntry(now.get(index)), change.operation()) : change);
    }
  }

  private static String ownText(EntryInfo entry) {
    Span span = entry.entry().ownSpan();
    return entry.file().document().source().text(span);
  }

  // --- Undo ------------------------------------------------------------------

  /** Remembers a write, which is not one of an undo. */
  private void record(String operation, WriteResult result) {
    token(result)
        .ifPresent(token -> {
          push(undo, new Step(operation, token));
          redo.clear();
          showSteps();
        });
  }

  private static Optional<UndoToken> token(WriteResult result) {
    return switch (result) {
      case Written written -> Optional.of(written.undo());
      case ReplacedNotConfirmed open when open.holds() == WriteResult.Holds.NEW_CONTENT ->
          Optional.of(open.undo());
      default -> Optional.empty();
    };
  }

  private static void push(Deque<Step> steps, Step step) {
    steps.push(step);
    if (steps.size() > MAX_UNDO) {
      steps.removeLast();
    }
  }

  private void back(Deque<Step> from, Deque<Step> to) {
    Step step = from.peek();
    if (step == null || target.isEmpty()) {
      return;
    }
    Path file = step.token().file();
    if (target.get().preferences().safety().dryRun()) {
      tell(new Blocked(file, Obstacle.DRY_RUN));
      return;
    }
    Target asked = target.get();
    from.pop();
    showSteps();
    whenOpen(open -> {
      CompletableFuture<WriteResult> result = open.undo(step.token());
      result.thenAccept(ended ->
          host.post(() -> {
            if (target.filter(now -> now == asked).isPresent()) {
              token(ended).ifPresent(token -> push(to, new Step(step.operation(), token)));
              if (mayPass(ended)) {
                push(from, step);
              }
              showSteps();
            }
            tell(new Finished("undo", file, ended, Optional.empty()));
          }));
    });
  }

  /** Whether the same undo may succeed later. */
  private static boolean mayPass(WriteResult result) {
    return switch (result) {
      case WriteResult.RecoveryPending _ -> true;
      case WriteResult.Refused(List<Refusal> reasons) ->
          reasons.stream()
              .allMatch(reason ->
                  reason instanceof Refusal.ByPolicy
                      || reason instanceof Refusal.WriteFailed
                      || reason == Refusal.Plain.FILE_KEEPS_CHANGING);
      default -> false;
    };
  }

  private void showSteps() {
    Optional<String> toUndo = Optional.ofNullable(undo.peek()).map(Step::operation);
    Optional<String> toRedo = Optional.ofNullable(redo.peek()).map(Step::operation);
    Platform.runLater(() -> {
      undoable.set(toUndo);
      redoable.set(toRedo);
    });
  }
}
