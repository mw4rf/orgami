package orgami.app.write;

import java.nio.file.Path;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import orgami.app.write.Capture.Ready;
import orgami.app.write.Capture.Rehearsal;
import orgami.app.write.Change.Answers;
import orgami.app.write.EachEntry.Answered;
import orgami.app.write.EachEntry.Done;
import orgami.app.write.EachEntry.Left;
import orgami.app.write.EachEntry.Possible;
import orgami.app.write.EachEntry.Sifted;
import orgami.app.write.Outcome.Blocked;
import orgami.app.write.Outcome.Finished;
import orgami.app.write.Outcome.GivenUp;
import orgami.app.write.Outcome.Obstacle;
import orgami.app.write.Outcome.Rehearsed;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.preferences.EditPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.engine.write.OperationRequests.Pair;
import orgami.orgcore.tree.Document;
import orgami.store.BackupComparison;
import orgami.store.BackupList;
import orgami.store.FileCommand;
import orgami.store.FilePreview;
import orgami.store.FileResult;
import orgami.store.FileSnapshot;
import orgami.store.FileUndo;
import orgami.store.GateVerdict;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.OrgText;
import orgami.store.PairResult;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.StoredBackup;
import orgami.store.TrashList;
import orgami.store.UndoToken;
import orgami.store.WriteCoordinator;
import orgami.store.WriteCoordinator.Command;
import orgami.store.WriteCoordinator.Course;
import orgami.store.WriteDetails;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;
import orgami.store.WriteTarget;

/**
 * The only way of the interface to the Org files. It carries what the user asks for to the {@link
 * WriteCoordinator} of the session, and says what became of it; it never says what the files hold:
 * the state of the session does. It keeps what can be undone.
 *
 * <p>For the JavaFX Application Thread, except the methods for the session, which belong to the
 * thread of the session. There the changes are prepared, in the order in which they were asked for.
 */
public final class Writer {
  private static final Log LOG = Log.of(Writer.class);

  private static final int MAX_INCIDENTS = 50;

  private static final Concern UNDO = Concern.ofFile("undo");

  /** The text that says why an entry was not tried any more. */
  private static final String NOT_TRIED = "not-tried";

  /** The part of the session that writes needs. */
  public interface Host {
    /** Runs something on the thread of the session. */
    void post(Runnable work);

    /**
     * Publishes the state with what was just written, before its result is told: the workspace
     * gives its news later, on a thread of its own.
     */
    void catchUp();

    /** Returns a file as it was read last. */
    Optional<FileSnapshot> current(Path file);

    /** Looks for changes in the files, after a write that did not take place. */
    void rescan();
  }

  /**
   * What can be undone at once, or an undo that can be redone.
   *
   * @param operation what the user has asked for
   * @param units in the order in which they were written, at least one
   * @param files in place of the units, what a {@link FileCommand} has done
   */
  private record Step(String operation, List<Unit> units, Optional<FileUndo> files) {
    Step(String operation, List<Unit> units) {
      this(operation, units, Optional.empty());
    }

    Step(FileUndo files) {
      this(files.operation(), List.of(), Optional.of(files));
    }

    Step(String operation, UndoToken token) {
      this(operation, token, Optional.empty());
    }

    Step(String operation, UndoToken token, Optional<Second> second) {
      this(operation, List.of(new Unit(token, second, false)));
    }
  }

  /**
   * One write, or two that go together.
   *
   * @param token of the first write, if there are two
   * @param creates whether it created a file: the store does not undo it
   */
  private record Unit(UndoToken token, Optional<Second> second, boolean creates) {}

  /**
   * The second of two writes that go together, and are undone together.
   *
   * @param before the name of the first one
   * @param operation the name of this one
   */
  private record Second(String before, String operation, UndoToken token) {}

  /** The preferences that changes are made with. */
  private record Target(Preferences preferences, OperationRequests requests) {}

  /**
   * What cannot be done before there is a coordinator.
   *
   * @param closed runs in its place if there will be none
   */
  private record Waiting(Consumer<WriteCoordinator> work, Runnable closed) {}

  /** What a change was asked for with. */
  private static final class Asked {
    private Target target;
    private final int history;
    private final Consumer<Outcome> done;

    Asked(Target target, int history, Consumer<Outcome> done) {
      this.target = target;
      this.history = history;
      this.done = done;
    }
  }

  private final Host host;
  private final InstantSource clock;

  /** The latest last. Guarded by itself, as both threads use it. */
  private final Deque<Incident> incidents = new ArrayDeque<>();

  private final ReadOnlyObjectWrapper<Optional<String>> undoable =
      new ReadOnlyObjectWrapper<>(this, "undoable", Optional.empty());
  private final ReadOnlyObjectWrapper<Optional<String>> redoable =
      new ReadOnlyObjectWrapper<>(this, "redoable", Optional.empty());

  /** On the JavaFX thread, as the two properties. */
  private Optional<Path> fileToUndo = Optional.empty();

  private Optional<Path> fileToRedo = Optional.empty();

  private final ReadOnlyBooleanWrapper written = new ReadOnlyBooleanWrapper(this, "written");

  // For the JavaFX Application Thread.
  private Prompt prompt =
      new Prompt() {
        @Override
        public void askNote(
            Question question, SelectedEntry entry, Consumer<Optional<NoteInput>> answer) {
          answer.accept(Optional.empty());
        }

        @Override
        public void askAgain(
            Question question,
            SelectedEntry entry,
            NoteInput.Text typed,
            Outcome refused,
            Consumer<Optional<Again>> answer) {
          answer.accept(Optional.empty());
        }

        @Override
        public void confirm(Question question, SelectedEntry entry, Consumer<Boolean> answer) {
          answer.accept(false);
        }
      };
  private BiConsumer<Outcome, Concern> listener = (_, _) -> {};
  private BiConsumer<String, PairOutcome.HalfMade> onHalfUndone = (_, _) -> {};
  private Consumer<PartsOutcome.PartlyMade> onPartlyUndone = _ -> {};

  // For the thread of the session.
  private Optional<Target> target = Optional.empty();

  /** How many steps can be undone; older writes can still be from their backups. */
  private int undoLevels = EditPreferences.DEFAULTS.undoLevels();

  private Optional<Obstacle> obstacle = Optional.empty();
  private Optional<WriteCoordinator> coordinator = Optional.empty();
  private final List<Waiting> waiting = new ArrayList<>();

  private final Deque<Step> undo = new ArrayDeque<>();
  private final Deque<Step> redo = new ArrayDeque<>();

  /**
   * The last write of all, an undo included; with those that were asked for together with it, in
   * their order.
   */
  private List<UndoToken> last = List.of();

  /** Counts the folders: a write in one is no step of the next. */
  private int history;

  /** How many batches, undos and redos are on their way. */
  private int running;

  /** The files whose entries could not be given identifiers, as the user has been told. */
  private final Set<Path> incomplete = new HashSet<>();

  /**
   * The files that were written while other changes were on their way. They are given identifiers
   * once: after the first of two writes, the entry of the second would be another one, and the
   * second could not be undone after them.
   */
  private final Map<Path, Owed> owed = new LinkedHashMap<>();

  /** Whether another program works on the files: every write is refused. */
  private boolean held;

  /** The commands of this run of the application: it says itself what becomes of them. */
  private final Set<UUID> begun = new HashSet<>();

  /** Completes when no write is under way. */
  private CompletableFuture<?> underWay = CompletableFuture.completedFuture(null);

  /** Undos and redos that wait: which write they are about is not known before the others end. */
  private final Deque<Runnable> afterwards = new ArrayDeque<>();

  /**
   * @param clock says when something went wrong
   */
  public Writer(Host host, InstantSource clock) {
    this.host = host;
    this.clock = clock;
  }

  // --- For the interface -----------------------------------------------------

  /** Sets what asks the user what a change must know. */
  public void setPrompt(Prompt prompt) {
    this.prompt = prompt;
  }

  /**
   * Sets what tells the user what became of each change, undo and redo, and what it was for. Those
   * of a command on several entries, and two that go together, are told as changes of their files.
   */
  public void setOnOutcome(BiConsumer<Outcome, Concern> listener) {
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

  /** The file that {@link #undo} would change, with {@link #undoableProperty}. */
  public Optional<Path> fileToUndo() {
    return fileToUndo;
  }

  /** The file that {@link #redo} would change, with {@link #redoableProperty}. */
  public Optional<Path> fileToRedo() {
    return fileToRedo;
  }

  /**
   * What was refused or failed since the application started, the latest last; the oldest are
   * forgotten. It is kept in memory only. For any thread.
   */
  public List<Incident> incidents() {
    synchronized (incidents) {
      return List.copyOf(incidents);
    }
  }

  private void note(Outcome outcome) {
    Incident.of(clock.instant(), outcome)
        .ifPresent(incident -> {
          synchronized (incidents) {
            incidents.add(incident);
            if (incidents.size() > MAX_INCIDENTS) {
              incidents.remove();
            }
          }
        });
  }

  private void note(PairOutcome outcome) {
    switch (outcome) {
      // The listener is told of each, and so are the incidents.
      case PairOutcome.Made _ -> {}
      case PairOutcome.NotMade(Outcome cause, _) -> note(cause);
      case PairOutcome.HalfMade(_, Finished first, Optional<Finished> second) -> {
        note(first);
        second.ifPresent(this::note);
      }
    }
  }

  /**
   * Makes a change of one entry, with the questions that it has.
   *
   * @param done receives what became of it
   */
  public void submit(Change change, Consumer<Outcome> done) {
    host.post(() -> {
      if (target.isEmpty()) {
        Outcome closed = new Blocked(change.entry().path(), Obstacle.CLOSED);
        tell(closed, concern(change));
        Platform.runLater(() -> done.accept(closed));
        return;
      }
      running++;
      prepare(new Asked(target.get(), history, done), change, Answers.NONE);
    });
  }

  /** Says what a change of some entries is for, on the JavaFX Application Thread. */
  public void concerning(String operation, List<SelectedEntry> entries, Consumer<Concern> then) {
    host.post(() -> {
      Concern concern = Concern.of(operation, entries);
      Platform.runLater(() -> then.accept(concern));
    });
  }

  /** Writes what the policy has refused, once the user has decided so. */
  public void submitOverriding(Finished refused, Concern concern) {
    write(
        refused.operation(),
        refused.file(),
        refused.overriding().orElseThrow(),
        true,
        outcome -> Platform.runLater(() -> listener.accept(outcome, concern)));
  }

  /**
   * Gives a file the content of a backup.
   *
   * @param request that of {@link #compare}
   * @param done receives what became of it, in place of the listener
   */
  public void restore(Path file, WriteRequest request, Consumer<Outcome> done) {
    write(
        request.name(),
        file,
        request,
        false,
        outcome -> Platform.runLater(() -> done.accept(outcome)));
  }

  /**
   * @param completes whether the file is then given the identifiers that it wants; one that gets
   *     the content of a backup is to have that and nothing else
   */
  private void write(
      String operation,
      Path file,
      WriteRequest request,
      boolean completes,
      Consumer<Outcome> outcomes) {
    Consumer<Outcome> done =
        outcome -> {
          settle(outcome);
          outcomes.accept(outcome);
        };
    host.post(() -> {
      Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        done.accept(new Blocked(file, blocked.get()));
        return;
      }
      running++;
      Consumer<Obstacle> refused =
          why -> {
            done.accept(new Blocked(file, why));
            ended();
          };
      if (target.get().preferences().safety().dryRun()) {
        whenOpen(
            open ->
                open.dryRun(request)
                    .thenAccept(preview ->
                        host.post(() -> {
                          done.accept(new Rehearsed(operation, file, preview));
                          ended();
                        })),
            () -> refused.accept(Obstacle.CLOSED));
        return;
      }
      int asked = history;
      BiConsumer<WriteResult, List<Completion>> end =
          (result, completions) -> {
            record(
                operation,
                result,
                asked,
                request.target() instanceof WriteTarget.NewFile,
                completions);
            done.accept(Finished.of(operation, file, result, request));
            ended();
          };
      toWrite(
          open ->
              completes
                  ? submit(open, target.get(), request, end)
                  : open.submit(request)
                      .thenAccept(result -> host.post(() -> end.accept(result, List.of()))),
          refused);
    });
  }

  /**
   * Says what a new entry would write, without writing anything.
   *
   * @param done called once
   */
  public void rehearse(Capture capture, Consumer<Rehearsal> done) {
    Path file = capture.file();
    Consumer<Rehearsal> answer = given -> Platform.runLater(() -> done.accept(given));
    host.post(() -> {
      Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        answer.accept(new Rehearsal(new Blocked(file, blocked.get()), Optional.empty()));
        return;
      }
      Target origin = target.get();
      WriteRequest request;
      try {
        request = request(origin.requests(), capture);
      } catch (RuntimeException e) {
        answer.accept(new Rehearsal(defect(file, e), Optional.empty()));
        return;
      }
      whenOpen(
          open ->
              open.dryRun(request)
                  .thenAccept(preview ->
                      answer.accept(
                          new Rehearsal(
                              new Rehearsed(request.name(), file, preview),
                              Optional.of(new Ready(request, origin))))),
          () -> answer.accept(new Rehearsal(new Blocked(file, Obstacle.CLOSED), Optional.empty())));
    });
  }

  /**
   * Says what a change of an entry would write, without writing anything: with an empty note if it
   * asks for one, and as if the user agreed to what it asks otherwise.
   *
   * <p>It is no change on its way: it does not wait for {@link #alone}, and neither that nor an
   * undo waits for it. The lines are those for the file as it is at that moment.
   *
   * @param done called once
   */
  public void rehearse(Change change, Consumer<Change.Rehearsal> done) {
    Path file = change.entry().path();
    Consumer<Outcome> refused =
        why ->
            Platform.runLater(
                () -> done.accept(new Change.Rehearsal(why, false, Optional.empty())));
    host.post(() -> {
      Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        refused.accept(new Blocked(file, blocked.get()));
        return;
      }
      Target origin = target.get();
      WriteRequest request;
      boolean asks;
      try {
        OperationRequests requests = origin.requests();
        Set<Question> questions = EnumSet.noneOf(Question.class);
        Operation operation = assumed(requests, change, questions);
        asks = !questions.isEmpty();
        request =
            requests.onEntry(
                operation, file, change.entry().reference(Change.changesIdentifier(operation)));
      } catch (RuntimeException e) {
        refused.accept(defect(file, e));
        return;
      }
      whenOpen(
          open ->
              open.dryRun(request)
                  .thenAccept(preview ->
                      Platform.runLater(() ->
                          done.accept(
                              new Change.Rehearsal(
                                  new Rehearsed(request.name(), file, preview),
                                  asks,
                                  Optional.of(new Change.Basis(origin)))))),
          () -> refused.accept(new Blocked(file, Obstacle.CLOSED)));
    });
  }

  /**
   * Returns the operation of a change as if the user agreed to everything and wrote an empty note.
   *
   * @param questions receives what the user will be asked
   */
  private static Operation assumed(
      OperationRequests requests, Change change, Set<Question> questions) {
    Answers answers = Answers.NONE;
    Operation operation = change.operation().apply(answers);
    Optional<Question> question =
        requests.question(operation, change.entry().file(), change.entry().place());
    if (question.filter(Question.MANY_REPETITIONS::equals).isPresent()) {
      questions.add(question.get());
      answers = answers.goingFar();
      operation = change.operation().apply(answers);
      question = requests.question(operation, change.entry().file(), change.entry().place());
    }
    if (question.isPresent()) {
      questions.add(question.get());
      operation = change.operation().apply(answers.with(new NoteInput.Text("")));
    }
    return operation;
  }

  private static WriteRequest request(OperationRequests requests, Capture capture) {
    CaptureEntry operation = capture.operation();
    return capture
        .under()
        .map(entry ->
            requests.onEntry(
                operation, capture.file(), entry.reference(Change.changesIdentifier(operation))))
        .orElseGet(() ->
            capture.creates()
                ? requests.creating(operation, capture.file())
                : requests.onFile(operation, capture.file()));
  }

  /**
   * Writes a new entry, as it was rehearsed. The listener of {@link #setOnOutcome} is not told: who
   * asks still has the text of the user, and is the one to say what became of it.
   *
   * @param done called once, after the state of the session that has the entry
   */
  public void write(Ready ready, Consumer<Outcome> done) {
    write(
        ready.request().file(),
        now -> Optional.of(now).filter(ready::isFrom).map(_ -> ready.request()),
        (outcome, _) -> done.accept(outcome));
  }

  /**
   * Writes the text of an editor. As for {@link #write}, the listener is not told: the editor still
   * has the text.
   *
   * @param maker makes the request with the preferences of the moment
   * @param done called once, after the state of the session that has the text
   */
  public void save(
      Path file, Function<OperationRequests, WriteRequest> maker, Consumer<Outcome> done) {
    save(file, maker, (outcome, _) -> done.accept(outcome));
  }

  /**
   * Does the same for an editor that must know the file as it is in the end.
   *
   * @param done also receives the file after the write that gave identifiers to its entries, if
   *     there was one
   */
  public void save(
      Path file,
      Function<OperationRequests, WriteRequest> maker,
      BiConsumer<Outcome, Optional<FileSnapshot>> done) {
    write(file, now -> Optional.of(maker.apply(now.requests())), done);
  }

  /**
   * @param maker nothing if the request is not for the folder that is open
   */
  private void write(
      Path file,
      Function<Target, Optional<WriteRequest>> maker,
      BiConsumer<Outcome, Optional<FileSnapshot>> done) {
    host.post(() -> {
      running++;
      int asked = history;
      BiConsumer<Outcome, Optional<FileSnapshot>> over =
          (outcome, completed) -> {
            settle(outcome);
            Platform.runLater(() -> done.accept(outcome, completed));
            ended();
          };
      Consumer<Outcome> end = outcome -> over.accept(outcome, Optional.empty());
      Optional<WriteRequest> made;
      try {
        made = target.flatMap(maker);
      } catch (RuntimeException e) {
        end.accept(defect(file, e));
        return;
      }
      Optional<Obstacle> blocked = made.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        end.accept(new Blocked(file, blocked.get()));
        return;
      }
      WriteRequest request = made.get();
      Consumer<Obstacle> refused = why -> end.accept(new Blocked(file, why));
      if (target.get().preferences().safety().dryRun()) {
        whenOpen(
            open ->
                open.dryRun(request)
                    .thenAccept(preview ->
                        host.post(() -> end.accept(new Rehearsed(request.name(), file, preview)))),
            () -> refused.accept(Obstacle.CLOSED));
        return;
      }
      toWrite(
          open ->
              submit(
                  open,
                  target.get(),
                  request,
                  (result, completions) -> {
                    record(
                        request.name(),
                        result,
                        asked,
                        request.target() instanceof WriteTarget.NewFile,
                        completions);
                    over.accept(
                        Finished.of(request.name(), file, result, request),
                        completions.stream().findFirst().map(Completion::snapshot));
                  }),
          refused);
    });
  }

  // What is known of the writes. These read, and never write.

  /** Whether something was written in the folders that are open. */
  public ReadOnlyBooleanProperty writtenProperty() {
    return written.getReadOnlyProperty();
  }

  /**
   * Says what the last write changed, and those that were asked for together with it, in their
   * order.
   *
   * @param answer receives those that are still on record
   */
  public void describeLast(Consumer<List<WriteDetails>> answer) {
    host.post(() -> {
      List<UndoToken> writes = last;
      if (writes.isEmpty()) {
        Platform.runLater(() -> answer.accept(List.of()));
        return;
      }
      look(
          open -> {
            CompletableFuture<List<WriteDetails>> all =
                CompletableFuture.completedFuture(List.of());
            for (UndoToken write : writes) {
              all =
                  all.thenCombine(
                      open.details(write),
                      (before, one) -> Stream.concat(before.stream(), one.stream()).toList());
            }
            return all;
          },
          answer,
          _ -> answer.accept(List.of()));
    });
  }

  /**
   * Lists the backups of a file.
   *
   * @param blocked receives why there is no answer
   */
  public void backups(Path file, Consumer<BackupList> answer, Consumer<Obstacle> blocked) {
    host.post(() -> look(open -> open.backups(file), answer, blocked));
  }

  /** Says what a backup would change in its file. */
  public void compare(
      Path file,
      StoredBackup backup,
      Consumer<BackupComparison> answer,
      Consumer<Obstacle> blocked) {
    host.post(() -> look(open -> open.compare(file, backup), answer, blocked));
  }

  /** Lists the files that were put in the trash, in the same way as {@link #backups}. */
  public void trash(Consumer<TrashList> answer, Consumer<Obstacle> blocked) {
    host.post(() -> look(WriteCoordinator::trash, answer, blocked));
  }

  private <T> void look(
      Function<WriteCoordinator, CompletableFuture<T>> question,
      Consumer<T> answer,
      Consumer<Obstacle> blocked) {
    // With an obstacle from the start, no coordinator comes: there is nothing to wait for.
    if (coordinator.isEmpty() && (target.isEmpty() || obstacle.isPresent())) {
      Obstacle reason = target.isEmpty() ? Obstacle.CLOSED : obstacle.orElseThrow();
      Platform.runLater(() -> blocked.accept(reason));
      return;
    }
    whenOpen(
        open ->
            question.apply(open).thenAccept(found -> Platform.runLater(() -> answer.accept(found))),
        () -> Platform.runLater(() -> blocked.accept(Obstacle.CLOSED)));
  }

  /**
   * Gives a file or a folder another place, with the writes that go with it: one step to undo. It
   * waits for what is on its way. The store does not know the text that an editor has not saved:
   * whoever asks has seen to it.
   *
   * @param done receives what became of it, in place of the listener
   */
  public void submitFiles(FileCommand command, Consumer<FilesOutcome> done) {
    host.post(() ->
        whenIdle(() -> {
          Consumer<FilesOutcome> answer = outcome -> Platform.runLater(() -> done.accept(outcome));
          Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
          if (blocked.isPresent()) {
            answer.accept(new FilesOutcome.Blocked(blocked.get()));
            return;
          }
          int asked = history;
          running++;
          Consumer<Obstacle> refused =
              why -> {
                answer.accept(new FilesOutcome.Blocked(why));
                ended();
              };
          if (target.get().preferences().safety().dryRun()) {
            rehearse(
                command,
                preview -> {
                  answer.accept(new FilesOutcome.Rehearsed(preview));
                  ended();
                },
                () -> refused.accept(Obstacle.CLOSED));
            return;
          }
          toWrite(
              open ->
                  open.submit(command)
                      .thenAccept(result ->
                          host.post(() -> {
                            if (asked == history) {
                              undo(result)
                                  .ifPresent(made -> {
                                    last = tokens(made);
                                    push(undo, new Step(made));
                                    redo.clear();
                                    showSteps();
                                  });
                            }
                            follow(command.operation().subject(), result);
                            answer.accept(new FilesOutcome.Finished(result));
                            ended();
                          })),
              refused);
        }));
  }

  /**
   * Says what such a command would do, without doing anything: for the question before it.
   *
   * @param done called once, unless the folder is closed before
   */
  public void rehearseFiles(FileCommand command, Consumer<FilePreview> done) {
    host.post(() ->
        rehearse(command, preview -> Platform.runLater(() -> done.accept(preview)), () -> {}));
  }

  private void rehearse(FileCommand command, Consumer<FilePreview> done, Runnable closed) {
    whenOpen(
        open -> open.dryRun(command).thenAccept(preview -> host.post(() -> done.accept(preview))),
        closed);
  }

  /** What a command has done, if it has done anything. */
  private static Optional<FileUndo> undo(FileResult result) {
    return switch (result) {
      case FileResult.Done done -> Optional.of(done.undo());
      case FileResult.HalfDone half -> Optional.of(half.undo());
      case FileResult.NotConfirmed open -> Optional.of(open.undo());
      case FileResult.NoChange _, FileResult.NothingDone _ -> Optional.empty();
    };
  }

  private static List<UndoToken> tokens(FileUndo made) {
    return made.steps().stream()
        .map(step -> new UndoToken(step.transaction(), step.file()))
        .toList();
  }

  /** Has the state of the session follow the files, and keeps what went wrong. */
  private void follow(Path subject, FileResult result) {
    settle(asWrite("files", subject, result));
  }

  /** Returns what became of a {@link FileCommand} as that of the write that says the most of it. */
  public static Finished asWrite(String operation, Path subject, FileResult result) {
    return switch (result) {
      case FileResult.Done done when !done.files().isEmpty() ->
          new Finished(
              operation,
              done.files().getLast().path(),
              new Written(done.files().getLast(), tokens(done.undo()).getLast(), done.warnings()),
              Optional.empty());
      case FileResult.Done _, FileResult.NoChange _ ->
          new Finished(
              operation, subject, new WriteResult.NoChange(Optional.empty()), Optional.empty());
      case FileResult.NothingDone(Path file, WriteResult why) ->
          new Finished(operation, file, why, Optional.empty());
      case FileResult.HalfDone(_, Path file, WriteResult why, _) ->
          new Finished(operation, file, why, Optional.empty());
      case FileResult.NotConfirmed(FileUndo made, Path file, String detail, _) ->
          new Finished(
              operation,
              file,
              new ReplacedNotConfirmed(
                  WriteResult.Step.REPLACE,
                  detail,
                  WriteResult.Holds.UNKNOWN,
                  Optional.empty(),
                  tokens(made).getLast()),
              Optional.empty());
    };
  }

  /** Undoes what a {@link FileCommand} has done, or does it again. */
  private void backFiles(Step step, FileUndo made, Deque<Step> from, Deque<Step> to) {
    Path file = made.steps().getLast().file();
    int asked = history;
    running++;
    from.pop();
    showSteps();
    toWrite(
        open ->
            open.undo(made)
                .thenAccept(result ->
                    host.post(() -> {
                      if (asked == history) {
                        undo(result)
                            .ifPresent(undone -> {
                              last = tokens(undone);
                              push(to, new Step(undone));
                            });
                        left(step, result).ifPresent(rest -> push(from, rest));
                        showSteps();
                      }
                      tell(asWrite("undo", file, result));
                      ended();
                    })),
        why -> {
          push(from, step);
          showSteps();
          tell(new Blocked(file, why), UNDO);
          ended();
        });
  }

  /** What of a step can still be undone after this. */
  private static Optional<Step> left(Step step, FileResult result) {
    return switch (result) {
      case FileResult.NothingDone(_, WriteResult why) ->
          mayPass(why) ? Optional.of(step) : Optional.empty();
      case FileResult.HalfDone half -> half.left().map(Step::new);
      case FileResult.NotConfirmed open -> open.left().map(Step::new);
      case FileResult.Done _, FileResult.NoChange _ -> Optional.empty();
    };
  }

  /** Undoes the last write. */
  public void undo() {
    host.post(() -> whenIdle(() -> back(undo, redo)));
  }

  /** Makes again what was undone last. */
  public void redo() {
    host.post(() -> whenIdle(() -> back(redo, undo)));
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

  // --- Two changes that go together ------------------------------------------

  /**
   * Sets what tells the user that only one of two changes that go together was undone, or made
   * again. It also receives the name of the second one.
   */
  public void setOnHalfUndone(BiConsumer<String, PairOutcome.HalfMade> listener) {
    onHalfUndone = listener;
  }

  /**
   * Runs something when nothing is on its way: the state of the session then has every change that
   * was asked for before. Undos and redos that are asked for meanwhile wait until it is over.
   *
   * @param work receives what it must run once it is over
   */
  public void alone(Consumer<Runnable> work) {
    host.post(() ->
        whenIdle(() -> {
          running++;
          Platform.runLater(() -> work.accept(() -> host.post(this::ended)));
        }));
  }

  /**
   * Makes two changes of two files, the first one first, which are undone together.
   *
   * @param file that of the second one
   * @param maker makes them with the preferences of the moment
   */
  public void submitPair(
      Path file, Function<OperationRequests, Pair> maker, Consumer<PairOutcome> done) {
    host.post(() -> {
      Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        answer(done, new PairOutcome.NotMade(new Blocked(file, blocked.get()), Optional.empty()));
        return;
      }
      Pair pair = maker.apply(target.get().requests());
      running++;
      Consumer<PairOutcome> over =
          outcome -> {
            answer(done, outcome);
            ended();
          };
      Consumer<Obstacle> refused =
          why -> over.accept(new PairOutcome.NotMade(new Blocked(file, why), Optional.empty()));
      if (target.get().preferences().safety().dryRun()) {
        whenOpen(open -> rehearse(open, pair, over), () -> refused.accept(Obstacle.CLOSED));
        return;
      }
      int asked = history;
      Target origin = target.get();
      toWrite(
          open -> {
            Command command =
                begin(
                    open,
                    pair.second().name(),
                    Course.CHANGE,
                    Stream.of(pair.first(), pair.second()).map(WriteRequest::file).toList());
            CompletableFuture<Void> last = new CompletableFuture<>();
            command
                .submitPair(pair.first(), pair.second())
                .thenAccept(result ->
                    host.post(() -> {
                      command.end();
                      complete(
                          open,
                          origin,
                          result instanceof PairResult.Done(Written first, Written second)
                              ? List.of(first, second)
                              : List.of(),
                          pair.first().overridesPolicy(),
                          completions -> {
                            over.accept(conclude(pair, result, asked, completions));
                            last.complete(null);
                          });
                    }));
            return last;
          },
          refused);
    });
  }

  /**
   * Announces a command to the store.
   *
   * @param files one for each write, in their order
   */
  private Command begin(WriteCoordinator open, String operation, Course course, List<Path> files) {
    Command command = open.command(operation, course, files);
    begun.add(command.id());
    return command;
  }

  private void answer(Consumer<PairOutcome> done, PairOutcome outcome) {
    note(outcome);
    Platform.runLater(() -> done.accept(outcome));
  }

  private void rehearse(WriteCoordinator open, Pair pair, Consumer<PairOutcome> over) {
    open.dryRun(pair.first())
        .thenCombine(
            open.dryRun(pair.second()),
            (first, second) ->
                List.of(rehearsed(pair.first(), first), rehearsed(pair.second(), second)))
        .thenAccept(previews ->
            host.post(() -> {
              Optional<Rehearsed> refused =
                  previews.stream().filter(preview -> !preview.goesOn()).findFirst();
              if (refused.isPresent()) {
                over.accept(new PairOutcome.NotMade(refused.get(), Optional.empty()));
              } else {
                previews.forEach(this::tell);
                over.accept(new PairOutcome.Made());
              }
            }));
  }

  private static Rehearsed rehearsed(WriteRequest request, Preview preview) {
    return new Rehearsed(request.name(), request.file(), preview);
  }

  /** Remembers what was written, and has the state of the session follow it. */
  private PairOutcome conclude(
      Pair pair, PairResult result, int asked, List<Completion> completions) {
    return switch (result) {
      case PairResult.Done(Written first, Written second) -> {
        if (asked == history) {
          Step step = step(pair, first.undo(), second.undo());
          List<Unit> units = new ArrayList<>(step.units());
          units.addAll(units(completions));
          last = tokens(units);
          push(undo, new Step(step.operation(), List.copyOf(units)));
          redo.clear();
          showSteps();
        }
        tell(finished(pair.first(), first));
        tell(finished(pair.second(), second));
        yield new PairOutcome.Made();
      }
      case PairResult.NothingDone(PairResult.Member cause, WriteResult ended) -> {
        Finished finished =
            finished(cause == PairResult.Member.FIRST ? pair.first() : pair.second(), ended);
        host.catchUp();
        host.rescan();
        yield new PairOutcome.NotMade(
            finished,
            finished
                .overriding()
                .map(_ ->
                    new Pair(pair.first().overridingPolicy(), pair.second().overridingPolicy())));
      }
      case PairResult.HalfDone(_, Written first, Optional<WriteResult> second)
          when second.flatMap(Writer::perhaps).isPresent() -> {
        if (asked == history) {
          UndoToken ended = perhaps(second.get()).get();
          last = List.of(first.undo(), ended);
          push(undo, step(pair, first.undo(), ended));
          redo.clear();
          showSteps();
        }
        tell(finished(pair.first(), first));
        host.catchUp();
        host.rescan();
        yield new PairOutcome.NotMade(finished(pair.second(), second.get()), Optional.empty());
      }
      case PairResult.HalfDone half -> {
        record(pair.first().name(), half.first(), asked);
        host.catchUp();
        host.rescan();
        yield new PairOutcome.HalfMade(
            half.pair(),
            finished(pair.first(), half.first()),
            half.second().map(second -> finished(pair.second(), second)));
      }
    };
  }

  private static Step step(Pair pair, UndoToken first, UndoToken second) {
    String started = pair.second().name();
    return new Step(started, first, Optional.of(new Second(pair.first().name(), started, second)));
  }

  /**
   * Returns the second of two writes if it is not certain and may have been made. The first is then
   * not undone without it: what went from one file to the other would be in none (SAFETY §8).
   */
  private static Optional<UndoToken> perhaps(WriteResult second) {
    return second instanceof ReplacedNotConfirmed open
            && open.holds() != WriteResult.Holds.OLD_CONTENT
        ? Optional.of(open.undo())
        : Optional.empty();
  }

  private static Finished finished(WriteRequest request, WriteResult result) {
    return Finished.of(request.name(), request.file(), result, request);
  }

  // --- Several changes that are one ------------------------------------------

  /**
   * Sets what tells the user that a step of several writes was undone, or made again, in some files
   * only. What was not is still a step, unless it can never be.
   */
  public void setOnPartlyUndone(Consumer<PartsOutcome.PartlyMade> listener) {
    onPartlyUndone = listener;
  }

  /**
   * Makes the changes of one command, one part after the other, which are undone together. If there
   * are several, each is tried first without writing: nothing is written if one is refused. One
   * that is refused later ends it; what was written before stays, and is one step.
   *
   * @param parts at least one that does not only make a file for the others ({@link Part#stays})
   * @param overriding whether the user has decided against the advice of the policy
   * @param done called once, after the state of the session that has the changes
   */
  public void submitParts(List<Part> parts, boolean overriding, Consumer<PartsOutcome> done) {
    host.post(() -> {
      running++;
      Consumer<PartsOutcome> over =
          outcome -> {
            note(outcome);
            Platform.runLater(() -> done.accept(outcome));
            ended();
          };
      Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      Consumer<Obstacle> refused =
          why -> over.accept(notMade(new Blocked(parts.getFirst().file(), why)));
      if (blocked.isPresent()) {
        refused.accept(blocked.get());
        return;
      }
      List<Outcome> known =
          parts.stream()
              .flatMap(part -> part.obstacle().stream())
              .map(Outcome.class::cast)
              .toList();
      if (!known.isEmpty()) {
        over.accept(new PartsOutcome.NotMade(known, false));
        return;
      }
      Parts all = new Parts(parts, overriding, target.get(), history);
      List<WriteRequest> requests = new ArrayList<>();
      for (Part part : parts) {
        try {
          List<WriteRequest> ofPart = all.requests(part);
          if (all.operation.isEmpty() && !part.stays()) {
            all.operation = ofPart.getLast().name();
          }
          requests.addAll(ofPart);
        } catch (RuntimeException e) {
          over.accept(notMade(defect(part.file(), e)));
          return;
        }
      }
      if (target.get().preferences().safety().dryRun()) {
        whenOpen(
            open ->
                rehearse(open, requests)
                    .thenAccept(previews -> host.post(() -> over.accept(rehearsed(previews)))),
            () -> refused.accept(Obstacle.CLOSED));
        return;
      }
      toWrite(
          open -> {
            // A synchronisation waits for the last part, not for the one under way.
            CompletableFuture<Void> last = new CompletableFuture<>();
            Consumer<PartsOutcome> end =
                outcome -> {
                  over.accept(outcome);
                  last.complete(null);
                };
            List<Path> files = requests.stream().map(WriteRequest::file).toList();
            if (parts.size() == 1) {
              all.command = begin(open, all.operation, Course.CHANGE, files);
              writeNext(open, all, end);
            } else {
              rehearse(open, requests)
                  .thenAccept(previews ->
                      host.post(() -> {
                        List<Finished> refusals = refusals(requests, previews);
                        if (refusals.isEmpty()) {
                          all.command = begin(open, all.operation, Course.CHANGE, files);
                          writeNext(open, all, end);
                        } else {
                          host.rescan();
                          end.accept(notMade(refusals));
                        }
                      }));
            }
            return last;
          },
          refused);
    });
  }

  /** The parts of one command on their way. */
  private static final class Parts {
    private final Deque<Part> left;
    private Command command;
    private final boolean overriding;
    private final Target target;
    private final int history;
    private final Map<Path, Document> written = new HashMap<>();

    /** The last write of each file. */
    private final Map<Path, Written> last = new LinkedHashMap<>();

    private final List<Unit> units = new ArrayList<>();
    private final List<Finished> writes = new ArrayList<>();

    /** For a command that leaves entries out: what each part does to which. */
    private final Map<Part, List<Answered>> steps = new IdentityHashMap<>();

    private final List<Left> leftOut = new ArrayList<>();
    private String operation = "";
    private int entries;
    private int made;
    private boolean isUndoable;

    /** Says of the entries of a part that they are as they were. */
    void leaveOut(Part part, Outcome why) {
      steps.get(part).forEach(step -> leftOut.add(new Left(step.entry(), why)));
      left.remove(part);
    }

    Parts(List<Part> parts, boolean overriding, Target target, int history) {
      this.left = new ArrayDeque<>(parts);
      this.overriding = overriding;
      this.target = target;
      this.history = history;
      this.entries = parts.stream().mapToInt(Part::entries).sum();
    }

    List<WriteRequest> requests(Part part) {
      List<WriteRequest> made = part.maker().make(target.requests(), written);
      return overriding ? made.stream().map(WriteRequest::overridingPolicy).toList() : made;
    }

    void add(WriteRequest request, Written result) {
      writes.add(finished(request, result));
      last.put(request.file(), result);
      if (result.snapshot().content() instanceof OrgText text) {
        written.put(request.file(), text.document());
      }
    }
  }

  private static CompletableFuture<List<Rehearsed>> rehearse(
      WriteCoordinator open, List<WriteRequest> requests) {
    CompletableFuture<List<Rehearsed>> all = CompletableFuture.completedFuture(List.of());
    for (WriteRequest request : requests) {
      all =
          all.thenCombine(
              open.dryRun(request),
              (before, preview) ->
                  Stream.concat(before.stream(), Stream.of(rehearsed(request, preview))).toList());
    }
    return all;
  }

  private static PartsOutcome rehearsed(List<Rehearsed> previews) {
    List<Outcome> refused =
        previews.stream().filter(preview -> !preview.goesOn()).map(Outcome.class::cast).toList();
    return refused.isEmpty()
        ? new PartsOutcome.Rehearsed(previews)
        : new PartsOutcome.NotMade(refused, false);
  }

  /** Returns what would be refused, as the write itself would say it. */
  private static List<Finished> refusals(List<WriteRequest> requests, List<Rehearsed> previews) {
    List<Finished> refusals = new ArrayList<>();
    for (int i = 0; i < requests.size(); i++) {
      WriteRequest request = requests.get(i);
      List<Refusal> reasons =
          switch (previews.get(i).preview()) {
            case Preview.Refused(List<Refusal> refused) -> refused;
            case Preview.Change(_, GateVerdict.Refused(var failures), _) ->
                failures.stream().<Refusal>map(Refusal.ByGate::new).toList();
            case Preview.Change(_, _, var policy) ->
                policy.orElse(null) instanceof WritePolicy.Answer.Refuse(var advice)
                        && !request.overridesPolicy()
                    ? List.of(new Refusal.ByPolicy(advice))
                    : List.of();
            case Preview.NoChange _ -> List.of();
          };
      if (!reasons.isEmpty()) {
        refusals.add(finished(request, new WriteResult.Refused(reasons)));
      }
    }
    return refusals;
  }

  private static PartsOutcome notMade(Outcome cause) {
    return cause instanceof Finished finished
        ? notMade(List.of(finished))
        : new PartsOutcome.NotMade(List.of(cause), false);
  }

  private static PartsOutcome notMade(List<Finished> causes) {
    return new PartsOutcome.NotMade(
        List.copyOf(causes), causes.stream().allMatch(cause -> cause.overriding().isPresent()));
  }

  private void writeNext(WriteCoordinator open, Parts parts, Consumer<PartsOutcome> over) {
    Part part = parts.left.peek();
    if (part == null) {
      complete(
          open,
          parts.target,
          parts.last.values(),
          parts.overriding,
          completions -> {
            parts.units.addAll(units(completions));
            over.accept(conclude(parts, Optional.empty()));
          });
      return;
    }
    Consumer<PairOutcome> stop = why -> over.accept(conclude(parts, Optional.of(why)));
    if (target.filter(now -> now == parts.target).isEmpty() || obstacle.isPresent()) {
      stop.accept(
          new PairOutcome.NotMade(
              new Blocked(part.file(), obstacle.orElse(Obstacle.CLOSED)), Optional.empty()));
      return;
    }
    List<WriteRequest> requests;
    try {
      requests = parts.requests(part);
    } catch (RuntimeException e) {
      stop.accept(new PairOutcome.NotMade(defect(part.file(), e), Optional.empty()));
      return;
    }
    WriteRequest first = requests.getFirst();
    boolean creates = first.target() instanceof WriteTarget.NewFile;
    Runnable next =
        () -> {
          parts.left.remove();
          parts.made += part.entries();
          writeNext(open, parts, over);
        };
    if (requests.size() == 1) {
      parts
          .command
          .submit(first)
          .thenAccept(result ->
              host.post(() -> {
                token(result)
                    .filter(_ -> !part.stays())
                    .ifPresent(
                        token -> parts.units.add(new Unit(token, Optional.empty(), creates)));
                switch (result) {
                  case Written written -> {
                    parts.add(first, written);
                    next.run();
                  }
                  case WriteResult.NoChange _ -> next.run();
                  default -> {
                    if (parts.steps.containsKey(part)) {
                      leaveOut(open, parts, part, finished(first, result), over);
                    } else {
                      stop.accept(
                          new PairOutcome.NotMade(finished(first, result), Optional.empty()));
                    }
                  }
                }
              }));
      return;
    }
    WriteRequest second = requests.getLast();
    parts
        .command
        .submitPair(first, second)
        .thenAccept(result ->
            host.post(() -> {
              switch (result) {
                case PairResult.Done(Written added, Written removed) -> {
                  parts.units.add(
                      new Unit(
                          added.undo(),
                          Optional.of(new Second(first.name(), second.name(), removed.undo())),
                          creates));
                  parts.add(first, added);
                  parts.add(second, removed);
                  next.run();
                }
                case PairResult.NothingDone(PairResult.Member cause, WriteResult ended) ->
                    stop.accept(
                        new PairOutcome.NotMade(
                            finished(cause == PairResult.Member.FIRST ? first : second, ended),
                            Optional.empty()));
                case PairResult.HalfDone(_, Written added, Optional<WriteResult> removed)
                    when removed.flatMap(Writer::perhaps).isPresent() -> {
                  parts.units.add(
                      new Unit(
                          added.undo(),
                          perhaps(removed.get())
                              .map(token -> new Second(first.name(), second.name(), token)),
                          creates));
                  parts.add(first, added);
                  stop.accept(
                      new PairOutcome.NotMade(finished(second, removed.get()), Optional.empty()));
                }
                case PairResult.HalfDone half -> {
                  token(half.first())
                      .ifPresent(
                          token -> parts.units.add(new Unit(token, Optional.empty(), creates)));
                  stop.accept(
                      new PairOutcome.HalfMade(
                          half.pair(),
                          finished(first, half.first()),
                          half.second().map(ended -> finished(second, ended))));
                }
              }
            }));
  }

  // --- One change for each of several entries -------------------------------

  /**
   * Says which changes of several entries can be made, and what they ask, without writing anything:
   * as if the user agreed to everything and left every note empty. Like {@link #rehearse}, it is no
   * change on its way.
   *
   * @param overriding whether the user has decided against the advice of the policy
   * @param done called once
   */
  public void sift(List<Change> changes, boolean overriding, Consumer<Sifted> done) {
    host.post(() -> {
      Consumer<Obstacle> refused =
          why ->
              Platform.runLater(() ->
                  done.accept(
                      new Sifted(
                          List.of(),
                          changes.stream()
                              .map(change ->
                                  new Left(change.entry(), new Blocked(change.entry().path(), why)))
                              .toList())));
      Optional<Obstacle> blocked = target.isEmpty() ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        refused.accept(blocked.get());
        return;
      }
      OperationRequests requests = target.get().requests();
      Map<Answered, Possible> ready = new IdentityHashMap<>();
      List<Left> left = new ArrayList<>();
      Map<Path, List<Answered>> files = new LinkedHashMap<>();
      for (Change change : inTextOrder(changes)) {
        SelectedEntry entry = change.entry();
        try {
          Set<Question> questions = EnumSet.noneOf(Question.class);
          Answered step = new Answered(entry, assumed(requests, change, questions));
          ready.put(step, new Possible(change, questions));
          files.computeIfAbsent(entry.path(), _ -> new ArrayList<>()).add(step);
        } catch (RuntimeException e) {
          left.add(new Left(entry, defect(entry.path(), e)));
        }
      }
      whenOpen(
          open -> {
            CompletableFuture<List<Kept>> all = CompletableFuture.completedFuture(List.of());
            for (List<Answered> steps : files.values()) {
              all =
                  all.thenCombine(
                      sift(open, requests, steps, overriding),
                      (before, one) -> Stream.concat(before.stream(), Stream.of(one)).toList());
            }
            all.thenAccept(kept ->
                Platform.runLater(() ->
                    done.accept(
                        new Sifted(
                            kept.stream()
                                .flatMap(one -> one.steps().stream())
                                .map(ready::get)
                                .toList(),
                            Stream.concat(
                                    left.stream(),
                                    kept.stream().flatMap(one -> one.left().stream()))
                                .toList()))));
          },
          () -> refused.accept(Obstacle.CLOSED));
    });
  }

  /**
   * What can be made of the changes of one file.
   *
   * @param preview what those that can be do together; empty if there is none
   */
  private record Kept(List<Answered> steps, List<Left> left, Optional<Rehearsed> preview) {}

  /** Tries all the changes of a file at once, and one by one only if that is not possible. */
  private static CompletableFuture<Kept> sift(
      WriteCoordinator open, OperationRequests requests, List<Answered> steps, boolean overriding) {
    WriteRequest request;
    try {
      request = StructureChanges.request(requests, steps);
    } catch (RuntimeException e) {
      return CompletableFuture.completedFuture(
          new Kept(
              List.of(),
              left(steps, defect(steps.getFirst().entry().path(), e)),
              Optional.empty()));
    }
    WriteRequest wanted = overriding ? request.overridingPolicy() : request;
    return open.dryRun(wanted)
        .thenCompose(preview -> {
          Rehearsed rehearsed = rehearsed(wanted, preview);
          List<Finished> refusals = refusals(List.of(wanted), List.of(rehearsed));
          if (refusals.isEmpty()) {
            return CompletableFuture.completedFuture(
                new Kept(steps, List.of(), Optional.of(rehearsed)));
          }
          Finished why = refusals.getFirst();
          if (steps.size() == 1 || !isAboutEntries(why)) {
            return CompletableFuture.completedFuture(
                new Kept(List.of(), left(steps, why), Optional.empty()));
          }
          CompletableFuture<List<Kept>> each = CompletableFuture.completedFuture(List.of());
          for (Answered step : steps) {
            each =
                each.thenCombine(
                    sift(open, requests, List.of(step), overriding),
                    (before, one) -> Stream.concat(before.stream(), Stream.of(one)).toList());
          }
          return each.thenCompose(all -> {
            List<Answered> kept = all.stream().flatMap(one -> one.steps().stream()).toList();
            List<Left> left = all.stream().flatMap(one -> one.left().stream()).toList();
            if (kept.isEmpty() || left.isEmpty()) {
              // Alone each could be changed, and together they cannot.
              return CompletableFuture.completedFuture(
                  new Kept(List.of(), left.isEmpty() ? left(steps, why) : left, Optional.empty()));
            }
            return sift(open, requests, kept, overriding)
                .thenApply(rest ->
                    new Kept(
                        rest.steps(),
                        Stream.concat(left.stream(), rest.left().stream()).toList(),
                        rest.preview()));
          });
        });
  }

  private static List<Left> left(List<Answered> steps, Outcome why) {
    return steps.stream().map(step -> new Left(step.entry(), why)).toList();
  }

  /** Whether another entry of the same file may fare better than the one that was refused. */
  private static boolean isAboutEntries(Finished refused) {
    return refused.result() instanceof WriteResult.Refused(List<Refusal> reasons)
        && reasons.stream()
            .anyMatch(reason ->
                switch (reason) {
                  case Refusal.ByOperation _,
                      Refusal.EntryNotResolved _,
                      Refusal.ByGate _,
                      Refusal.PlanDoesNotFit _,
                      Refusal.WouldBeReadOnly _,
                      Refusal.Defect _ ->
                      true;
                  default -> false;
                });
  }

  /**
   * Makes the changes of several entries, one write for each file, which are undone together. An
   * entry that cannot be changed is left out, and the others are written: nothing is tried first,
   * as {@link #sift} has done it. Each file that is refused is looked at again entry by entry.
   *
   * @param steps at least one
   * @param overriding whether the user has decided against the advice of the policy
   * @param done called once, after the state of the session that has the changes
   */
  public void submitEach(List<Answered> steps, boolean overriding, Consumer<Done> done) {
    host.post(() -> {
      running++;
      Consumer<Done> over =
          outcome -> {
            outcome.writes().forEach(this::note);
            outcome.left().stream().map(Left::why).distinct().forEach(this::note);
            Platform.runLater(() -> done.accept(outcome));
            ended();
          };
      Consumer<Obstacle> refused =
          why ->
              over.accept(
                  new Done(
                      List.of(),
                      List.of(),
                      left(steps, new Blocked(steps.getFirst().entry().path(), why)),
                      false));
      boolean outdated =
          target
              .filter(now ->
                  steps.stream()
                      .flatMap(step -> step.basis().stream())
                      .allMatch(shown -> shown.isFrom(now)))
              .isEmpty();
      Optional<Obstacle> blocked = outdated ? Optional.of(Obstacle.CLOSED) : obstacle;
      if (blocked.isPresent()) {
        refused.accept(blocked.get());
        return;
      }
      Map<Path, List<Answered>> files = new LinkedHashMap<>();
      steps.forEach(
          step -> files.computeIfAbsent(step.entry().path(), _ -> new ArrayList<>()).add(step));
      Target asked = target.get();
      if (asked.preferences().safety().dryRun()) {
        whenOpen(
            open -> {
              CompletableFuture<Done> all =
                  CompletableFuture.completedFuture(
                      new Done(List.of(), List.of(), List.of(), false));
              for (List<Answered> inFile : files.values()) {
                all =
                    all.thenCombine(
                        sift(open, asked.requests(), inFile, overriding),
                        (before, one) ->
                            new Done(
                                List.of(),
                                Stream.concat(before.previews().stream(), one.preview().stream())
                                    .toList(),
                                Stream.concat(before.left().stream(), one.left().stream()).toList(),
                                false));
              }
              all.thenAccept(outcome -> host.post(() -> over.accept(outcome)));
            },
            () -> refused.accept(Obstacle.CLOSED));
        return;
      }
      Map<Part, List<Answered>> parts = new LinkedHashMap<>();
      files.values().forEach(inFile -> parts.put(StructureChanges.part(inFile), inFile));
      Parts all = new Parts(List.copyOf(parts.keySet()), overriding, asked, history);
      all.steps.putAll(parts);
      all.operation = StructureChanges.kind(steps);
      toWrite(
          open -> {
            // A synchronisation waits for the last part, not for the one under way.
            CompletableFuture<Void> last = new CompletableFuture<>();
            all.command =
                begin(
                    open,
                    all.operation,
                    Course.CHANGE,
                    parts.keySet().stream().map(Part::file).toList());
            writeNext(
                open,
                all,
                outcome -> {
                  over.accept(done(all, outcome));
                  last.complete(null);
                });
            return last;
          },
          refused);
    });
  }

  private Done done(Parts parts, PartsOutcome outcome) {
    Optional<Outcome> cause =
        switch (outcome) {
          case PartsOutcome.PartlyMade partly -> Optional.of(partly.cause());
          case PartsOutcome.NotMade(List<Outcome> causes, _) -> Optional.of(causes.getFirst());
          case PartsOutcome.Made _, PartsOutcome.Rehearsed _ -> Optional.empty();
        };
    // Something in the way of every write came up, such as another folder.
    cause.ifPresent(why -> List.copyOf(parts.left).forEach(part -> parts.leaveOut(part, why)));
    if (outcome instanceof PartsOutcome.PartlyMade) {
      // The other outcomes are told, or have nothing to tell.
      parts.writes.forEach(this::tellAlone);
    }
    return new Done(
        List.copyOf(parts.writes),
        List.of(),
        List.copyOf(parts.leftOut),
        !parts.units.isEmpty() && parts.isUndoable);
  }

  /** Leaves out of a part what stands in the way of the rest, and goes on. */
  private void leaveOut(
      WriteCoordinator open, Parts parts, Part part, Finished why, Consumer<PartsOutcome> over) {
    host.rescan();
    if (why.result() instanceof ReplacedNotConfirmed) {
      // As for the other commands: nothing more is written after what is not certain.
      parts.leaveOut(part, why);
      List.copyOf(parts.left)
          .forEach(later ->
              parts.steps.get(later).stream()
                  .map(step -> Left.of(step.entry(), NOT_TRIED))
                  .forEach(parts.leftOut::add));
      parts.left.clear();
      writeNext(open, parts, over);
      return;
    }
    List<Answered> steps = parts.steps.get(part);
    boolean changed = why.result() instanceof WriteResult.ChangedOnDisk;
    if (!changed && (steps.size() == 1 || !isAboutEntries(why))) {
      parts.leaveOut(part, why);
      writeNext(open, parts, over);
      return;
    }
    sift(open, parts.target.requests(), steps, parts.overriding)
        .thenAccept(kept ->
            host.post(() -> {
              if (kept.left().isEmpty()) {
                // Nothing is in the way now: it is not for this command to try for ever.
                parts.leaveOut(part, why);
              } else {
                parts.leftOut.addAll(kept.left());
                parts.left.remove(part);
                if (!kept.steps().isEmpty()) {
                  Part rest = StructureChanges.part(kept.steps());
                  parts.steps.put(rest, kept.steps());
                  parts.left.push(rest);
                }
              }
              writeNext(open, parts, over);
            }));
  }

  /** Remembers what was written as one step, and has the state of the session follow it. */
  private PartsOutcome conclude(Parts parts, Optional<PairOutcome> stopped) {
    parts.command.end();
    boolean undoable = !parts.units.isEmpty() && parts.history == history;
    parts.isUndoable = undoable;
    if (undoable) {
      last = tokens(parts.units);
      push(undo, new Step(parts.operation, List.copyOf(parts.units)));
      redo.clear();
      showSteps();
    }
    host.catchUp();
    if (stopped.isEmpty()) {
      parts.writes.forEach(write -> tellAlone(write));
      return new PartsOutcome.Made(List.copyOf(parts.writes));
    }
    host.rescan();
    if (parts.writes.isEmpty() && stopped.get() instanceof PairOutcome.NotMade(Outcome cause, _)) {
      return notMade(cause);
    }
    return new PartsOutcome.PartlyMade(
        List.copyOf(parts.writes),
        parts.made,
        parts.entries,
        parts.left.stream().map(Part::file).distinct().toList(),
        undoable && parts.units.stream().noneMatch(Unit::creates),
        stopped.get());
  }

  private void note(PartsOutcome outcome) {
    switch (outcome) {
      case PartsOutcome.Made(List<Finished> writes) -> writes.forEach(this::note);
      case PartsOutcome.Rehearsed _ -> {}
      case PartsOutcome.NotMade(List<Outcome> causes, _) -> causes.forEach(this::note);
      case PartsOutcome.PartlyMade partly -> {
        partly.writes().forEach(this::note);
        note(partly.stopped());
      }
    }
  }

  /**
   * Undoes the writes of a step, the last one first. One that is refused ends it: what was undone
   * can be made again, and the rest is still a step.
   */
  private void backAll(Step step, Deque<Step> from, Deque<Step> to) {
    Deque<Unit> left = new ArrayDeque<>();
    step.units().forEach(left::push);
    // The store refuses to undo it, which must be known before anything else is.
    step.units().stream()
        .filter(Unit::creates)
        .findFirst()
        .ifPresent(unit -> {
          left.remove(unit);
          left.push(unit);
        });
    running++;
    from.pop();
    showSteps();
    Back back = new Back(step, left, from, to, history);
    toWrite(
        open -> {
          CompletableFuture<Void> last = new CompletableFuture<>();
          back.command =
              begin(
                  open,
                  step.operation(),
                  course(to),
                  left.stream()
                      .flatMap(unit -> tokens(List.of(unit)).reversed().stream())
                      .map(UndoToken::file)
                      .toList());
          backNext(
              open,
              back,
              () -> {
                back.command.end();
                showSteps();
                ended();
                last.complete(null);
              });
          return last;
        },
        why -> {
          push(from, step);
          showSteps();
          tell(new Blocked(left.getFirst().token().file(), why), UNDO);
          ended();
        });
  }

  /** A step of several writes that is being undone. */
  private static final class Back {
    private final Step step;
    private final Deque<Unit> left;
    private Command command;
    private final Deque<Step> from;
    private final Deque<Step> to;
    private final int history;
    private final List<Unit> undone = new ArrayList<>();
    private final List<Finished> writes = new ArrayList<>();

    Back(Step step, Deque<Unit> left, Deque<Step> from, Deque<Step> to, int history) {
      this.step = step;
      this.left = left;
      this.from = from;
      this.to = to;
      this.history = history;
    }
  }

  private void backNext(WriteCoordinator open, Back back, Runnable over) {
    Unit unit = back.left.peek();
    if (unit == null) {
      if (back.history == history) {
        this.last = tokens(back.undone);
        push(back.to, new Step(back.step.operation(), List.copyOf(back.undone)));
      }
      back.writes.forEach(this::tell);
      over.run();
      return;
    }
    Runnable next =
        () -> {
          back.left.remove();
          backNext(open, back, over);
        };
    if (unit.second().isEmpty()) {
      back.command
          .undo(unit.token())
          .thenAccept(result ->
              host.post(() -> {
                token(result)
                    .ifPresent(token -> back.undone.add(new Unit(token, Optional.empty(), false)));
                if (result instanceof Written) {
                  back.writes.add(undone(unit.token(), result));
                  next.run();
                } else {
                  stop(
                      back,
                      unit,
                      mayPass(result) ? Optional.of(unit) : Optional.empty(),
                      new PairOutcome.NotMade(undone(unit.token(), result), Optional.empty()));
                  over.run();
                }
              }));
      return;
    }
    Second last = unit.second().get();
    UndoToken first = unit.token();
    UndoToken second = last.token();
    back.command
        .undoPair(first, second)
        .thenAccept(ended ->
            host.post(() -> {
              switch (ended) {
                case PairResult.Done(Written undone, Written other) -> {
                  back.undone.add(
                      new Unit(
                          undone.undo(),
                          Optional.of(new Second(last.operation(), last.before(), other.undo())),
                          false));
                  back.writes.add(undone(second, undone));
                  back.writes.add(undone(first, other));
                  next.run();
                }
                case PairResult.NothingDone(PairResult.Member cause, WriteResult result) -> {
                  stop(
                      back,
                      unit,
                      mayPass(result) ? Optional.of(unit) : Optional.empty(),
                      new PairOutcome.NotMade(
                          undone(cause == PairResult.Member.FIRST ? second : first, result),
                          Optional.empty()));
                  over.run();
                }
                case PairResult.HalfDone(_, Written undone, Optional<WriteResult> other)
                    when other.flatMap(Writer::perhaps).isPresent() -> {
                  back.undone.add(
                      new Unit(
                          undone.undo(),
                          perhaps(other.get())
                              .map(token -> new Second(last.operation(), last.before(), token)),
                          false));
                  back.writes.add(undone(second, undone));
                  stop(
                      back,
                      unit,
                      Optional.empty(),
                      new PairOutcome.NotMade(undone(first, other.get()), Optional.empty()));
                  over.run();
                }
                case PairResult.HalfDone half -> {
                  token(half.first())
                      .ifPresent(
                          token -> back.undone.add(new Unit(token, Optional.empty(), false)));
                  stop(
                      back,
                      unit,
                      rest(half)
                          .map(whole ->
                              whole ? unit : new Unit(first, Optional.empty(), unit.creates())),
                      new PairOutcome.HalfMade(
                          half.pair(),
                          undone(second, half.first()),
                          half.second().map(result -> undone(first, result))));
                  over.run();
                }
              }
            }));
  }

  /**
   * Ends an undo at a write that was refused.
   *
   * @param again what of it can still be undone
   */
  private void stop(Back back, Unit unit, Optional<Unit> again, PairOutcome why) {
    boolean nothing = back.undone.isEmpty();
    List<Unit> rest = new ArrayList<>();
    for (Unit one : back.step.units()) {
      if (one == unit) {
        again.ifPresent(rest::add);
      } else if (back.left.contains(one)) {
        rest.add(one);
      }
    }
    // Without the write that created a file, the rest would be half of what the user asked for.
    boolean never = unit.creates() && again.isEmpty();
    if (back.history == history) {
      if (!nothing) {
        last = tokens(back.undone);
        push(back.to, new Step(back.step.operation(), List.copyOf(back.undone)));
      }
      if (!rest.isEmpty() && !never) {
        push(back.from, new Step(back.step.operation(), List.copyOf(rest)));
      }
    }
    if (nothing && why instanceof PairOutcome.NotMade(Outcome cause, _)) {
      tell(cause);
      return;
    }
    host.catchUp();
    host.rescan();
    PartsOutcome.PartlyMade partly =
        new PartsOutcome.PartlyMade(
            List.copyOf(back.writes),
            0,
            0,
            back.left.stream().flatMap(Writer::files).distinct().toList(),
            true,
            why);
    note(partly);
    Platform.runLater(() -> onPartlyUndone.accept(partly));
  }

  private static Stream<Path> files(Unit unit) {
    return tokens(List.of(unit)).stream().map(UndoToken::file);
  }

  /** Returns the writes of some units, in their order. */
  private static List<UndoToken> tokens(List<Unit> units) {
    return units.stream()
        .flatMap(unit ->
            Stream.concat(Stream.of(unit.token()), unit.second().map(Second::token).stream()))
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
    target = Optional.of(new Target(preferences, requests));
    this.obstacle = obstacle;
    follow(preferences.edit());
  }

  /** Keeps as many steps to undo as the preferences say; the oldest ones go first. */
  public void follow(EditPreferences preferences) {
    undoLevels = preferences.undoLevels();
    trim(undo);
    trim(redo);
    showSteps();
  }

  /**
   * Whether a command was one of this run of the application, which says what became of it even if
   * the folder was closed meanwhile.
   */
  public boolean hasBegun(UUID command) {
    return begun.contains(command);
  }

  /** Says that nothing may be written from now on, or that this is over. */
  public void obstruct(Optional<Obstacle> obstacle) {
    this.obstacle = obstacle;
  }

  /** Gives the coordinator that writes. */
  public void open(WriteCoordinator opened) {
    coordinator = Optional.of(opened);
    List<Waiting> ready = List.copyOf(waiting);
    waiting.clear();
    ready.forEach(one -> one.work().accept(opened));
  }

  /**
   * Refuses everything, until the next {@link #prepare}. What was written can still be undone then,
   * as the journal is the same.
   */
  public void close() {
    target = Optional.empty();
    coordinator = Optional.empty();
    List<Waiting> left = List.copyOf(waiting);
    waiting.clear();
    left.forEach(one -> one.closed().run());
  }

  /**
   * Refuses every write until {@link #release}, whatever is opened or closed meanwhile: another
   * program is about to work on the files. What was only rehearsed goes on, as it writes nothing.
   *
   * @return completes when the last write that was let through has ended
   */
  public CompletionStage<?> hold() {
    held = true;
    return underWay;
  }

  /** Lets writes through again. */
  public void release() {
    held = false;
  }

  /**
   * Lets a write of another file than an Org file through, unless writes are held: it may be among
   * the files that the other program works on.
   *
   * @param write starts it, and completes when it has ended
   * @param held runs in its place
   */
  public void besides(Supplier<CompletionStage<?>> write, Runnable held) {
    letThrough(write, _ -> held.run());
  }

  /** Forgets what can be undone: other folders are opened. */
  public void forgetSteps() {
    history++;
    incomplete.clear();
    owed.clear();
    last = List.of();
    undo.clear();
    redo.clear();
    showSteps();
  }

  /**
   * The way of every write to the coordinator. One that is refused is not kept for later: it was
   * asked for on a text that may be another one by then.
   *
   * @param write submits it, and completes when it has ended
   * @param refused runs in its place
   */
  private void toWrite(
      Function<WriteCoordinator, CompletionStage<?>> write, Consumer<Obstacle> refused) {
    whenOpen(
        open -> letThrough(() -> write.apply(open), refused),
        () -> refused.accept(Obstacle.CLOSED));
  }

  private void letThrough(Supplier<CompletionStage<?>> write, Consumer<Obstacle> refused) {
    if (held) {
      refused.accept(Obstacle.SYNCHRONISING);
      return;
    }
    CompletableFuture<?> ended = write.get().toCompletableFuture();
    underWay = underWay.isDone() ? ended : CompletableFuture.allOf(underWay, ended);
  }

  /** For what writes nothing; see {@link #toWrite} for the rest. */
  private void whenOpen(Consumer<WriteCoordinator> work, Runnable closed) {
    if (coordinator.isPresent()) {
      work.accept(coordinator.get());
    } else {
      waiting.add(new Waiting(work, closed));
    }
  }

  private void whenIdle(Runnable work) {
    if (running == 0) {
      work.run();
    } else {
      afterwards.add(work);
    }
  }

  private void ended() {
    if (running == 1 && !owed.isEmpty()) {
      completeOwed();
      return;
    }
    running--;
    while (running == 0 && !afterwards.isEmpty()) {
      afterwards.poll().run();
    }
  }

  /** Asks what the operation wants to know, one question after the other, then submits it. */
  private void prepare(Asked asked, Change change, Answers answers) {
    if (isBlocked(asked, change)) {
      return;
    }
    try {
      Operation operation = change.operation().apply(answers);
      Optional<WriteResult> clock = ClockChanges.obstacle(operation, change.entry());
      if (clock.isPresent()) {
        finish(
            asked,
            change,
            new Finished(operation.name(), change.entry().path(), clock.get(), Optional.empty()));
        return;
      }
      Optional<Question> question =
          asked
              .target
              .requests()
              .question(operation, change.entry().file(), change.entry().place());
      if (question.isEmpty()) {
        send(asked, change, operation, Optional.empty(), change.overriding());
      } else {
        Platform.runLater(() -> ask(asked, change, answers, question.get()));
      }
    } catch (RuntimeException e) {
      finish(asked, change, defect(change.entry().path(), e));
    }
  }

  private void ask(Asked asked, Change change, Answers answers, Question question) {
    switch (question) {
      case MANY_REPETITIONS ->
          prompt.confirm(
              question,
              change.entry(),
              yes ->
                  host.post(() -> {
                    if (yes) {
                      prepare(asked, change, answers.goingFar());
                    } else {
                      finish(asked, change, new GivenUp(true));
                    }
                  }));
      case NOTE, STATE_NOTE, CLOSING_NOTE, SCHEDULE_NOTE, DEADLINE_NOTE, REFILE_NOTE, CLOCK_NOTE ->
          prompt.askNote(
              question,
              change.entry(),
              note ->
                  host.post(() -> {
                    if (note.isPresent()) {
                      sendNote(asked, change, answers.with(note.get()), question, false);
                    } else {
                      finish(asked, change, new GivenUp(false));
                    }
                  }));
      // Whoever starts a clock says what becomes of the other: this one has started since.
      case RUNNING_CLOCK ->
          host.post(() ->
              send(
                  asked,
                  change,
                  change.operation().apply(answers),
                  Optional.empty(),
                  change.overriding()));
    }
  }

  /** A note that the user has typed, to be asked for again if the change is refused. */
  private record Typed(Question question, Answers answers, NoteInput.Text text) {}

  private void sendNote(
      Asked asked, Change change, Answers answers, Question question, boolean overriding) {
    Optional<Typed> typed =
        answers.note() instanceof NoteInput.Text text && !text.text().isBlank()
            ? Optional.of(new Typed(question, answers, text))
            : Optional.empty();
    Operation operation;
    try {
      operation = change.operation().apply(answers);
    } catch (RuntimeException e) {
      end(asked, change, typed, defect(change.entry().path(), e));
      return;
    }
    send(asked, change, operation, typed, overriding);
  }

  /** Ends a change; one that is refused with a note goes back to the user, note included. */
  private void end(Asked asked, Change change, Optional<Typed> typed, Outcome outcome) {
    if (typed.isEmpty() || !outcome.isRefusal()) {
      finish(asked, change, outcome);
      return;
    }
    settle(outcome);
    Typed note = typed.get();
    Platform.runLater(() ->
        prompt.askAgain(
            note.question(),
            change.entry(),
            note.text(),
            outcome,
            again ->
                host.post(() -> {
                  if (again.isEmpty()) {
                    finish(asked, change, new GivenUp(false));
                    return;
                  }
                  if (asked.history == history) {
                    // The preferences may have been read again since.
                    target.ifPresent(now -> asked.target = now);
                  }
                  sendNote(
                      asked,
                      onFreshContent(change),
                      note.answers().with(again.get().note()),
                      note.question(),
                      again.get().overriding());
                })));
  }

  private Change onFreshContent(Change change) {
    return host.current(change.entry().path())
        .filter(file -> file.content() instanceof OrgText)
        .map(file -> change.of(change.entry().among(entries(file))))
        .orElse(change);
  }

  /** Why a change cannot go on: the user may have taken long to answer a question. */
  private Optional<Obstacle> blocking(Asked asked, Change change) {
    return target.filter(now -> now == asked.target && !change.isOutdated(now)).isEmpty()
        ? Optional.of(Obstacle.CLOSED)
        : obstacle;
  }

  /** Ends a change that cannot go on. */
  private boolean isBlocked(Asked asked, Change change) {
    Optional<Obstacle> blocked = blocking(asked, change);
    blocked.ifPresent(reason -> finish(asked, change, new Blocked(change.entry().path(), reason)));
    return blocked.isPresent();
  }

  private void send(
      Asked asked, Change change, Operation operation, Optional<Typed> typed, boolean overriding) {
    Path file = change.entry().path();
    Optional<Obstacle> blocked = blocking(asked, change);
    if (blocked.isPresent()) {
      end(asked, change, typed, new Blocked(file, blocked.get()));
      return;
    }
    WriteRequest request;
    try {
      WriteRequest plain =
          asked
              .target
              .requests()
              .onEntry(
                  operation, file, change.entry().reference(Change.changesIdentifier(operation)));
      request = overriding ? plain.overridingPolicy() : plain;
    } catch (RuntimeException e) {
      end(asked, change, typed, defect(change.entry().path(), e));
      return;
    }
    Consumer<Obstacle> refused = why -> end(asked, change, typed, new Blocked(file, why));
    if (asked.target.preferences().safety().dryRun()) {
      whenOpen(
          open ->
              open.dryRun(request)
                  .thenAccept(preview ->
                      host.post(() ->
                          end(
                              asked,
                              change,
                              typed,
                              new Rehearsed(operation.name(), file, preview)))),
          () -> refused.accept(Obstacle.CLOSED));
      return;
    }
    toWrite(
        open ->
            submit(
                open,
                asked.target,
                request,
                (result, completions) -> {
                  record(operation.name(), result, asked.history, false, completions);
                  end(asked, change, typed, Finished.of(operation.name(), file, result, request));
                }),
        refused);
  }

  /**
   * Writes, then gives the identifiers that the file wants.
   *
   * @param then receives what became of it and the writes after it
   * @return completes when all of it is over: a synchronisation waits for the last write
   */
  private CompletionStage<?> submit(
      WriteCoordinator open,
      Target asked,
      WriteRequest request,
      BiConsumer<WriteResult, List<Completion>> then) {
    CompletableFuture<Void> over = new CompletableFuture<>();
    open.submit(request)
        .thenAccept(result ->
            host.post(() ->
                complete(
                    open,
                    asked,
                    written(result),
                    request.overridesPolicy(),
                    completions -> {
                      then.accept(result, completions);
                      over.complete(null);
                    })));
    return over;
  }

  /** The message of an exception may hold a text of a file. */
  private static Outcome defect(Path file, RuntimeException e) {
    LOG.error("A change could not be prepared: {0}", LogValue.type(e));
    return new Finished(
        "",
        file,
        new WriteResult.Refused(List.of(new Refusal.Defect(e.getClass().getName()))),
        Optional.empty());
  }

  private void finish(Asked asked, Change change, Outcome outcome) {
    if (outcome instanceof GivenUp) {
      tell(outcome);
    } else {
      tell(outcome, concern(change));
    }
    Platform.runLater(() -> asked.done.accept(outcome));
    ended();
  }

  private void tell(Outcome outcome) {
    settle(outcome);
    tellAlone(outcome);
  }

  private void tellAlone(Outcome outcome) {
    String operation = outcome instanceof Finished finished ? finished.operation() : "";
    Platform.runLater(() -> listener.accept(outcome, Concern.ofFile(operation)));
  }

  private void tell(Outcome outcome, Concern concern) {
    settle(outcome);
    Platform.runLater(() -> listener.accept(outcome, concern));
  }

  /** An operation that cannot even be made has no name. */
  private static Concern concern(Change change) {
    String operation;
    try {
      operation = change.operation().apply(Answers.NONE).name();
    } catch (RuntimeException e) {
      operation = "";
    }
    return Concern.of(operation, List.of(change.entry()));
  }

  /**
   * Has the state of the session follow the files before an outcome is told, and keeps what went
   * wrong.
   */
  private void settle(Outcome outcome) {
    note(outcome);
    if (outcome instanceof Finished finished) {
      host.catchUp();
      if (!finished.goesOn()) {
        host.rescan();
      }
    }
  }

  private List<EntryInfo> entries(FileSnapshot file) {
    return target.map(now -> entries(file, now)).orElse(List.of());
  }

  private static List<EntryInfo> entries(FileSnapshot file, Target target) {
    Document document = ((OrgText) file.content()).document();
    return FileOutline.of(
            new OrgFile(
                file.path(), document, new SettingsReader(target.preferences()).settings(document)))
        .entries();
  }

  // --- Undo ------------------------------------------------------------------

  /** Remembers a write, which is not one of an undo. */
  private void record(String operation, WriteResult result, int asked) {
    record(operation, result, asked, false, List.of());
  }

  /**
   * Remembers a write and those that gave identifiers after it: one step.
   *
   * @param creates whether it created its file
   */
  private void record(
      String operation, WriteResult result, int asked, boolean creates, List<Completion> after) {
    token(result)
        .filter(_ -> asked == history)
        .ifPresent(token -> {
          List<Unit> units = new ArrayList<>();
          units.add(new Unit(token, Optional.empty(), creates));
          units.addAll(units(after));
          last = tokens(units);
          push(undo, new Step(operation, List.copyOf(units)));
          redo.clear();
          showSteps();
        });
  }

  // --- The identifiers that a file wants after a write -----------------------

  /**
   * A write that gave identifiers to the entries of a file (plan/SAFETY.md §10).
   *
   * @param snapshot the file after it
   */
  private record Completion(UndoToken token, FileSnapshot snapshot) {}

  /**
   * A file that wants identifiers.
   *
   * @param overriding whether the user has decided against the advice of the policy
   */
  private record Owed(FileSnapshot file, boolean overriding) {}

  private static List<Unit> units(List<Completion> completions) {
    return completions.stream().map(one -> new Unit(one.token(), Optional.empty(), false)).toList();
  }

  private static List<Written> written(WriteResult... results) {
    return Stream.of(results).filter(Written.class::isInstance).map(Written.class::cast).toList();
  }

  /**
   * Gives an identifier to every entry that has none of the files that a command has just written,
   * if the preferences want so. Each file is a write of its own. One that is refused is told, and
   * takes nothing back; it is told again only once the file could be completed meanwhile.
   *
   * @param asked what the command was made with; if that is over, nothing more is written
   * @param overriding whether the user has decided against the advice of the policy
   * @param then receives the writes that were made
   */
  private void complete(
      WriteCoordinator open,
      Target asked,
      Collection<Written> writes,
      boolean overriding,
      Consumer<List<Completion>> then) {
    writes.forEach(write -> {
      owed.remove(write.snapshot().path());
      owed.put(write.snapshot().path(), new Owed(write.snapshot(), overriding));
    });
    if (running > 1 || writes.isEmpty()) {
      then.accept(List.of());
    } else {
      completeNext(open, asked, takeOwed(), new ArrayList<>(), then);
    }
  }

  /** The file that was written last comes first. */
  private Deque<Owed> takeOwed() {
    Deque<Owed> files = new ArrayDeque<>();
    owed.values().forEach(files::addFirst);
    owed.clear();
    return files;
  }

  /** Does it after the last of several changes if that one has written nothing. */
  private void completeOwed() {
    Deque<Owed> files = takeOwed();
    Optional<Step> step = Optional.ofNullable(undo.peek());
    if (target.isEmpty() || step.isEmpty()) {
      ended();
      return;
    }
    toWrite(
        open -> {
          CompletableFuture<Void> over = new CompletableFuture<>();
          completeNext(
              open,
              target.get(),
              files,
              new ArrayList<>(),
              completions -> {
                addTo(step.get(), units(completions));
                ended();
                over.complete(null);
              });
          return over;
        },
        _ -> ended());
  }

  /** Has the undo of a step take these writes back too. */
  private void addTo(Step step, List<Unit> more) {
    if (more.isEmpty() || !undo.contains(step)) {
      return;
    }
    List<Unit> units = new ArrayList<>(step.units());
    units.addAll(more);
    Step whole =
        step.files()
            .map(files -> new Step(files.with(tokens(more))))
            .orElseGet(() -> new Step(step.operation(), List.copyOf(units)));
    if (step.equals(undo.peek())) {
      last = whole.files().map(Writer::tokens).orElseGet(() -> tokens(units));
    }
    List<Step> steps = new ArrayList<>(undo);
    steps.replaceAll(one -> one.equals(step) ? whole : one);
    undo.clear();
    undo.addAll(steps);
    showSteps();
  }

  private void completeNext(
      WriteCoordinator open,
      Target asked,
      Deque<Owed> left,
      List<Completion> made,
      Consumer<List<Completion>> then) {
    Optional<WriteRequest> next = Optional.empty();
    while (next.isEmpty() && !left.isEmpty()) {
      Owed wanted = left.remove();
      FileSnapshot file = wanted.file();
      boolean goesOn = target.filter(now -> now == asked).isPresent() && obstacle.isEmpty();
      // An archive is written by what archives only (DEC-029).
      next =
          file.writable()
              .filter(_ -> goesOn)
              .flatMap(text -> asked.requests().completing(file.path(), text.document()))
              .map(write -> wanted.overriding() ? write.overridingPolicy() : write);
    }
    if (next.isEmpty()) {
      then.accept(List.copyOf(made));
      return;
    }
    WriteRequest request = next.get();
    open.submit(request)
        .thenAccept(result ->
            host.post(() -> {
              if (result instanceof Written written) {
                made.add(new Completion(written.undo(), written.snapshot()));
                incomplete.remove(request.file());
              } else {
                token(result)
                    .ifPresent(token ->
                        ((ReplacedNotConfirmed) result)
                            .snapshot()
                            .ifPresent(file -> made.add(new Completion(token, file))));
                Finished refused = finished(request, result);
                if (!refused.goesOn()) {
                  if (incomplete.add(request.file())) {
                    tell(refused);
                  } else {
                    note(refused);
                  }
                }
              }
              completeNext(open, asked, left, made, then);
            }));
  }

  private static Optional<UndoToken> token(WriteResult result) {
    return switch (result) {
      case Written written -> Optional.of(written.undo());
      case ReplacedNotConfirmed open when open.holds() == WriteResult.Holds.NEW_CONTENT ->
          Optional.of(open.undo());
      default -> Optional.empty();
    };
  }

  private void push(Deque<Step> steps, Step step) {
    steps.push(step);
    trim(steps);
  }

  private void trim(Deque<Step> steps) {
    while (steps.size() > undoLevels) {
      steps.removeLast();
    }
  }

  /** The file that is named when a step is undone; there may be others. */
  private static Path file(Step step) {
    return step.files()
        .map(files -> files.steps().getLast().file())
        .orElseGet(() -> step.units().getFirst().token().file());
  }

  private void back(Deque<Step> from, Deque<Step> to) {
    Step step = from.peek();
    if (step == null || target.isEmpty()) {
      return;
    }
    Path file = file(step);
    Optional<Obstacle> blocked =
        target.get().preferences().safety().dryRun() ? Optional.of(Obstacle.DRY_RUN) : obstacle;
    if (blocked.isPresent()) {
      tell(new Blocked(file, blocked.get()), UNDO);
      return;
    }
    if (step.files().isPresent()) {
      backFiles(step, step.files().get(), from, to);
      return;
    }
    if (step.units().size() > 1) {
      backAll(step, from, to);
      return;
    }
    Unit unit = step.units().getFirst();
    if (unit.second().isPresent()) {
      backPair(step, unit.second().get(), from, to);
      return;
    }
    int asked = history;
    running++;
    from.pop();
    showSteps();
    toWrite(
        open ->
            open.undo(unit.token())
                .thenAccept(ended ->
                    host.post(() -> {
                      if (asked == history) {
                        token(ended)
                            .ifPresent(token -> {
                              last = List.of(token);
                              push(to, new Step(step.operation(), token));
                            });
                        if (mayPass(ended)) {
                          push(from, step);
                        }
                        showSteps();
                      }
                      tell(new Finished("undo", file, ended, Optional.empty()));
                      ended();
                    })),
        why -> {
          push(from, step);
          showSteps();
          tell(new Blocked(file, why), UNDO);
          ended();
        });
  }

  /** Undoes two writes that go together, the second one first. */
  private void backPair(Step step, Second last, Deque<Step> from, Deque<Step> to) {
    UndoToken first = step.units().getFirst().token();
    UndoToken second = last.token();
    int asked = history;
    running++;
    from.pop();
    showSteps();
    toWrite(
        open -> {
          Command command =
              begin(open, step.operation(), course(to), List.of(second.file(), first.file()));
          return command
              .undoPair(first, second)
              .thenAccept(ended ->
                  host.post(() -> {
                    switch (ended) {
                      case PairResult.Done(Written undone, Written other) -> {
                        if (asked == history) {
                          this.last = List.of(undone.undo(), other.undo());
                          push(
                              to,
                              new Step(
                                  step.operation(),
                                  undone.undo(),
                                  Optional.of(
                                      new Second(last.operation(), last.before(), other.undo()))));
                        }
                        tell(undone(second, undone));
                        tell(undone(first, other));
                      }
                      case PairResult.NothingDone(PairResult.Member cause, WriteResult result) -> {
                        if (asked == history && mayPass(result)) {
                          push(from, step);
                        }
                        tell(undone(cause == PairResult.Member.FIRST ? second : first, result));
                      }
                      case PairResult.HalfDone(_, Written undone, Optional<WriteResult> other)
                          when other.flatMap(Writer::perhaps).isPresent() -> {
                        if (asked == history) {
                          UndoToken token = perhaps(other.get()).get();
                          this.last = List.of(undone.undo(), token);
                          push(
                              to,
                              new Step(
                                  step.operation(),
                                  undone.undo(),
                                  Optional.of(new Second(last.operation(), last.before(), token))));
                        }
                        tell(undone(second, undone));
                        tell(undone(first, other.get()));
                      }
                      case PairResult.HalfDone half -> {
                        if (asked == history) {
                          token(half.first())
                              .ifPresent(token -> {
                                this.last = List.of(token);
                                push(to, new Step(last.operation(), token));
                              });
                          rest(half)
                              .ifPresent(whole ->
                                  push(from, whole ? step : new Step(last.before(), first)));
                        }
                        host.catchUp();
                        host.rescan();
                        PairOutcome.HalfMade outcome =
                            new PairOutcome.HalfMade(
                                half.pair(),
                                undone(second, half.first()),
                                half.second().map(result -> undone(first, result)));
                        note(outcome);
                        Platform.runLater(() -> onHalfUndone.accept(step.operation(), outcome));
                      }
                    }
                    command.end();
                    showSteps();
                    ended();
                  }));
        },
        why -> {
          push(from, step);
          showSteps();
          tell(new Blocked(first.file(), why), UNDO);
          ended();
        });
  }

  /** Says what is being done when a step goes on this pile. */
  private Course course(Deque<Step> to) {
    return to == redo ? Course.UNDO : Course.REDO;
  }

  private static Finished undone(UndoToken token, WriteResult result) {
    return new Finished("undo", token.file(), result, Optional.empty());
  }

  /**
   * Says what of two writes can still be undone, when the undo of one is not followed by that of
   * the other: both, the first one only, or nothing. As long as it is not certain that the second
   * was undone, the first is not undone alone: a text could be in no file.
   */
  private static Optional<Boolean> rest(PairResult.HalfDone half) {
    if (half.second().isEmpty()) {
      return mayPass(half.first()) ? Optional.of(true) : Optional.empty();
    }
    return mayPass(half.second().get()) ? Optional.of(false) : Optional.empty();
  }

  /** Whether the same undo may succeed later. */
  private static boolean mayPass(WriteResult result) {
    return switch (result) {
      case WriteResult.RecoveryPending _ -> true;
      // It may not have been made; if it was, the next one says so.
      case ReplacedNotConfirmed open ->
          switch (open.holds()) {
            case OLD_CONTENT, UNKNOWN -> true;
            case NEW_CONTENT, OTHER_CONTENT -> false;
          };
      case WriteResult.Refused(List<Refusal> reasons) ->
          reasons.stream()
              .allMatch(reason ->
                  reason instanceof Refusal.ByPolicy
                      || reason instanceof Refusal.ReadOnlyFile
                      || reason instanceof Refusal.WorkspaceReadOnly
                      || reason instanceof Refusal.WriteFailed
                      || reason == Refusal.Plain.FILE_KEEPS_CHANGING
                      // The former place of a file, which may be freed.
                      || reason == Refusal.Plain.FILE_EXISTS);
      default -> false;
    };
  }

  private void showSteps() {
    Optional<String> toUndo = Optional.ofNullable(undo.peek()).map(Step::operation);
    Optional<String> toRedo = Optional.ofNullable(redo.peek()).map(Step::operation);
    Optional<Path> undoFile = Optional.ofNullable(undo.peek()).map(Writer::file);
    Optional<Path> redoFile = Optional.ofNullable(redo.peek()).map(Writer::file);
    boolean any = !last.isEmpty();
    Platform.runLater(() -> {
      written.set(any);
      fileToUndo = undoFile;
      fileToRedo = redoFile;
      undoable.set(toUndo);
      redoable.set(toRedo);
    });
  }
}
