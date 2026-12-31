package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.PairMember;
import orgami.store.Operation.Outcome;
import orgami.store.PairResult.Member;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

/**
 * The only writer of a {@link Workspace} (SAFETY S11). Every change of an Org file is a transaction
 * of plan/SAFETY.md §3, executed here.
 *
 * <p>What is submitted runs in the order of submission, one at a time, on the executor. Each
 * transaction reads its file from the disk, so it starts from the result of the one before. The
 * caller's thread never touches the file system. The executor belongs to the caller; any will do,
 * and one thread is enough.
 *
 * <p>The futures complete with a typed result and never with an exception, unless the machine fails
 * (an {@link Error}). A stage that depends on one may run on the thread of the coordinator: it must
 * not wait for another write.
 *
 * <p>No refused write is ever tried again by itself (plan/SAFETY.md §10): the caller submits it
 * again if the user wants it, and it then starts from the file as it is.
 */
public final class WriteCoordinator {
  /** Keys of {@link Operation.Outcome.Refused} for an undo. */
  public static final class UndoRefusals {
    /** The journal does not have this write, or no longer. */
    public static final String UNKNOWN = "undo.unknown";

    /** The write did not take place. */
    public static final String NOT_WRITTEN = "undo.not-written";

    /** The file does not hold what the write left: something has changed since. */
    public static final String CHANGED_SINCE = "undo.changed-since";

    /** The write created the file, and the application deletes no Org file. */
    public static final String CREATED_FILE = "undo.created-file";

    private UndoRefusals() {}
  }

  /**
   * Keys of {@link Operation.Outcome.Refused} for the restoration of a backup, or of a version
   * ({@link VersionRequests}).
   */
  public static final class RestoreRefusals {
    /** The file is not the one that the backup or the version was compared with. */
    public static final String CHANGED_SINCE = "restore.changed-since";

    /** The backup is not there, or no longer. */
    public static final String BACKUP_GONE = "restore.backup-gone";

    /** The backup cannot be read, or does not hold what was stored. */
    public static final String BACKUP_UNREADABLE = "restore.backup-unreadable";

    /** The version is not valid UTF-8. */
    public static final String VERSION_UNREADABLE = "restore.version-unreadable";

    /** The version of a file that is to be made again has no text. */
    public static final String VERSION_EMPTY = "restore.version-empty";

    private RestoreRefusals() {}
  }

  /** The key of the refusal to create a file whose text does not end with a newline. */
  public static final String NO_FINAL_NEWLINE = "create.no-final-newline";

  private static final Log LOG = Log.of(WriteCoordinator.class);
  private static final String UNDO = "undo";
  private static final String RESTORE = "restore-backup";
  private static final Duration MAINTENANCE = Duration.ofDays(1);

  private final Workspace workspace;
  private final FileOps ops;
  private final Path application;
  private final Retention retention;
  private final Executor executor;
  private final InstantSource clock;
  private final InstanceLock.Processes processes;
  private final Evaluator evaluator;
  private final FilePlanner planner;
  private final DryRun dryRun;
  private final CompletableFuture<StartUp> started;

  private final Object lock = new Object();
  // Guarded by lock.
  private final Deque<Job> jobs = new ArrayDeque<>();

  /** What waits until there is nothing else to do; each is short. */
  private final Deque<Runnable> chores = new ArrayDeque<>();

  private boolean running;
  private boolean closed;

  // Set by the first job and used by the others, one at a time.
  private Optional<InstanceLock> instance = Optional.empty();
  private Optional<Refusal> obstacle = Optional.empty();
  private BackupVault vault;
  private Journal journal;
  private Transactions transactions;
  private CommandRecords commands;
  private Backups backups;
  private Trash trash;
  private FileCommands fileCommands;
  private Instant maintained = Instant.MIN;

  /** The pairs that are half done, as they were read last; empty if they may have changed. */
  private Optional<List<StartUp.HalfPair>> halves = Optional.empty();

  /** The pairs that end once a write is undone, by that write. */
  private final Map<UUID, UUID> endedByUndo = new HashMap<>();

  private OpenCases told = OpenCases.NONE;

  private volatile Consumer<OpenCases> onOpenCases;

  WriteCoordinator(
      Workspace workspace,
      Path application,
      Retention retention,
      WritePolicy policy,
      Executor executor,
      InstantSource clock,
      InstanceLock.Processes processes) {
    this.workspace = workspace;
    this.ops = workspace.ops();
    this.application = application;
    this.retention = retention;
    this.executor = executor;
    this.clock = clock;
    this.processes = processes;
    this.evaluator = new Evaluator(workspace, policy);
    this.planner =
        new FilePlanner(
            workspace,
            policy,
            Optional.of(new Trash(new SafetyDirectory(ops, application), clock)),
            folder -> journal == null ? Optional.empty() : journal.leftOpenBelow(folder));
    this.dryRun = new DryRun(evaluator, planner);
    this.started = submit(this::startUp, StartUp::blocked);
  }

  /**
   * Opens the application directory and starts with the recovery, before anything that is
   * submitted. Open one coordinator for a workspace, and one workspace for an application
   * directory.
   *
   * @param application absolute path of the application directory; created if only it is missing
   * @param retention how long backups are kept; the journal is kept for the same number of days
   */
  public static WriteCoordinator open(
      Workspace workspace,
      Path application,
      Retention retention,
      WritePolicy policy,
      Executor executor) {
    return new WriteCoordinator(
        workspace,
        application,
        retention,
        policy,
        executor,
        InstantSource.system(),
        InstanceLock.Processes.SYSTEM);
  }

  /** What was found at the start. */
  public CompletableFuture<StartUp> started() {
    return started.copy();
  }

  /**
   * Sets what is told, from now on, when there are other cases that wait for the word of the user
   * than before: those that the start has found and that are still open, and those that a write or
   * its undo has left since. It is told on the thread of the writes, before the result of what has
   * changed them. Without a listener, such a case is told by the next write of its file, and by the
   * next start.
   */
  public void setOnOpenCases(Consumer<OpenCases> listener) {
    onOpenCases = Objects.requireNonNull(listener);
  }

  /** Makes a change. */
  public CompletableFuture<WriteResult> submit(WriteRequest request) {
    return submitWrite(() -> run(request, Optional.empty(), UUID::randomUUID), Refused::because);
  }

  /** Says what a change would do. Reads the file, in its turn, and writes nothing anywhere. */
  public CompletableFuture<Preview> dryRun(WriteRequest request) {
    return submit(() -> dryRun.of(request), reason -> new Preview.Refused(List.of(reason)));
  }

  /**
   * Creates a file with this text, which must end with a newline.
   *
   * @param name as in {@link WriteRequest}
   */
  public CompletableFuture<WriteResult> create(String name, Path file, String text) {
    return submit(WriteRequest.newFile(name, file, base -> creation(base, text)));
  }

  /**
   * Makes two changes that go together, on two files: the first adds a text, the second removes it
   * from where it was. The second is made only once the first is certain to last, so that a failure
   * between them leaves the text twice and never loses it (DEC-029). If the second is refused
   * already, neither is made.
   */
  public CompletableFuture<PairResult> submitPair(WriteRequest first, WriteRequest second) {
    return submitPair(first, second, UUID::randomUUID);
  }

  private CompletableFuture<PairResult> submitPair(
      WriteRequest first, WriteRequest second, Supplier<UUID> identifiers) {
    return submitWrite(
        () -> noted(runPair(first, second, identifiers)),
        reason -> new PairResult.NothingDone(Member.FIRST, Refused.because(reason)));
  }

  /**
   * Undoes a write: a transaction like any other, that gives the file back the bytes it had. The
   * file must hold exactly what the write left, otherwise it is refused with one of {@link
   * UndoRefusals}. To redo, undo the undo.
   */
  public CompletableFuture<WriteResult> undo(UndoToken write) {
    return undo(write, UUID::randomUUID);
  }

  private CompletableFuture<WriteResult> undo(UndoToken write, Supplier<UUID> identifiers) {
    return submitWrite(
        () -> {
          WriteResult result = run(undoing(write), Optional.empty(), identifiers);
          if (result instanceof Written) {
            endHalfPair(write);
          }
          return result;
        },
        Refused::because);
  }

  /**
   * Undoes a pair, in the reverse order: the text is put back where it was, and then removed from
   * where it had been added.
   */
  public CompletableFuture<PairResult> undoPair(UndoToken first, UndoToken second) {
    return undoPair(first, second, UUID::randomUUID);
  }

  private CompletableFuture<PairResult> undoPair(
      UndoToken first, UndoToken second, Supplier<UUID> identifiers) {
    return submitWrite(
        () -> {
          PairResult result = noted(runPair(undoing(second), undoing(first), identifiers));
          switch (result) {
            case PairResult.Done _ -> {
              endHalfPair(second);
              endHalfPair(first);
            }
            // What was not undone may be undone alone later.
            case PairResult.HalfDone half -> endedByUndo.put(first.transaction(), half.pair());
            case PairResult.NothingDone _ -> {}
          }
          return result;
        },
        reason -> new PairResult.NothingDone(Member.FIRST, Refused.because(reason)));
  }

  /**
   * Does something with a file or a folder as a whole, with the writes that go with it (DEC-043).
   * If one of them is refused, nothing is done. If something stands in the way only once some
   * writes are made, these stay, are told, and can be undone.
   */
  public CompletableFuture<FileResult> submit(FileCommand command) {
    return submitWrite(
        () -> {
          if (obstacle.isPresent()) {
            return new FileResult.NothingDone(
                command.operation().subject(), Refused.because(obstacle.get()));
          }
          Command parts = new Command();
          return maintained(fileCommands.run(command, parts.id, parts::next));
        },
        reason ->
            new FileResult.NothingDone(command.operation().subject(), Refused.because(reason)));
  }

  /**
   * Says what a command would do. Reads the files, in its turn, and writes nothing anywhere: for
   * the question that is asked before it, and for a dry run.
   */
  public CompletableFuture<FilePreview> dryRun(FileCommand command) {
    return submit(
        () -> dryRun.of(command),
        reason -> new FilePreview.Refused(command.operation().subject(), List.of(reason)));
  }

  /**
   * Undoes such a command, or redoes one that was undone, with all of its writes, from the last to
   * the first. Every file must hold exactly what the command left, and its former place must be
   * free: otherwise nothing is done. A folder takes back what has changed in it since.
   */
  public CompletableFuture<FileResult> undo(FileUndo made) {
    Path subject = made.steps().getLast().file();
    return submitWrite(
        () -> {
          if (obstacle.isPresent()) {
            return new FileResult.NothingDone(subject, Refused.because(obstacle.get()));
          }
          Command parts = new Command();
          return maintained(fileCommands.undo(made, parts.id, parts::next));
        },
        reason -> new FileResult.NothingDone(subject, Refused.because(reason)));
  }

  private FileResult maintained(FileResult result) {
    if (result instanceof FileResult.Done) {
      maintainLater();
    }
    return result;
  }

  /** Lists the files in the trash. {@link FileOperation.RestoreFile} puts one back. */
  public CompletableFuture<TrashList> trash() {
    return submit(this::listTrash, TrashList.Unavailable::new);
  }

  private TrashList listTrash() {
    if (trash == null) {
      return new TrashList.Unavailable(obstacle.orElseThrow());
    }
    try {
      return trash.list(workspace.scanner()::takes);
    } catch (FileOpsException e) {
      return new TrashList.Unavailable(
          new Refusal.WriteFailed(Refusal.Step.LOCATE, e.getMessage(), Optional.empty()));
    }
  }

  /** Lists what the application keeps of a file: what it held before each of the writes. */
  public CompletableFuture<BackupList> backups(Path file) {
    return submit(() -> listBackups(file), BackupList.Unavailable::new);
  }

  /** Says what a backup would change in its file, without writing anything. */
  public CompletableFuture<BackupComparison> compare(Path file, StoredBackup backup) {
    return submit(
        () -> comparison(file, backup),
        reason -> new BackupComparison(new Preview.Refused(List.of(reason)), Optional.empty()));
  }

  /**
   * Says what a write changed. Empty if the journal does not have it, or no longer, or cannot be
   * read.
   */
  public CompletableFuture<Optional<WriteDetails>> details(UndoToken write) {
    return submit(() -> detailsOf(write), reason -> Optional.empty());
  }

  /**
   * Lists the writes that began at an instant or after it, in their order, by the names of their
   * operations and their files, without anything of what they wrote. Writes nothing. Empty if the
   * journal cannot be read, which is not the same as no write.
   */
  public CompletableFuture<Optional<List<JournaledWrite>>> writesSince(Instant since) {
    return submit(() -> listWritesSince(since), reason -> Optional.empty());
  }

  /**
   * Records that the user has dealt with a case that is otherwise reported at each start. No Org
   * file is read or written.
   *
   * @param identifier that of an interrupted write that was changed elsewhere, or of a half-done
   *     pair
   */
  public CompletableFuture<Settled> settle(UUID identifier) {
    return submitWrite(() -> settleCase(identifier), reason -> Settled.NOT_RECORDED);
  }

  /**
   * Refuses what is submitted from now on, and lets another instance write once everything before
   * is done. The executor must still run until then.
   */
  public CompletableFuture<Void> shutDown() {
    CompletableFuture<Void> done =
        submit(
            () -> {
              if (commands != null) {
                commands.close();
              }
              instance.ifPresent(InstanceLock::release);
              instance = Optional.empty();
              obstacle = Optional.of(Refusal.Plain.CLOSED);
              // Another instance may write from now on.
              synchronized (lock) {
                chores.clear();
              }
              return null;
            },
            reason -> null);
    synchronized (lock) {
      closed = true;
    }
    return done;
  }

  /** What a command does to what the user has asked for. */
  public enum Course {
    CHANGE,
    UNDO,
    REDO
  }

  /**
   * Announces a command. If it is to make several writes, it is on record from before the first one
   * to its end, so that the next start can tell what a stop has left of it (plan/SAFETY.md §8). If
   * the record cannot be written, the command is made all the same: no safety depends on it.
   *
   * @param operation what the user asked for, by the name of an operation
   * @param files one for each write that is meant to be made, in their order
   */
  public Command command(String operation, Course course, List<Path> files) {
    Command command = new Command();
    if (files.size() > 1) {
      submit(
          () -> {
            if (obstacle.isEmpty() && transactions.obstacle().isEmpty()) {
              commands.begin(
                  new CommandRecords.Entry(
                      command.id,
                      clock.instant(),
                      operation,
                      course,
                      files.stream().map(this::resolved).toList()));
            }
            return null;
          },
          reason -> null);
    }
    return command;
  }

  /** Returns a path as the journal has it. */
  private Path resolved(Path file) {
    try {
      return transactions.realPath(file);
    } catch (FileOpsException e) {
      return file;
    }
  }

  /** The writes that belong to a command. Each is made as if it were alone. */
  public final class Command {
    private final UUID id = UUID.randomUUID();
    // For the jobs, one at a time.
    private int count;

    private Command() {}

    public UUID id() {
      return id;
    }

    /** See {@link WriteCoordinator#submit(WriteRequest)}. */
    public CompletableFuture<WriteResult> submit(WriteRequest request) {
      return submitWrite(() -> run(request, Optional.empty(), this::next), Refused::because);
    }

    /** See {@link WriteCoordinator#submitPair}. */
    public CompletableFuture<PairResult> submitPair(WriteRequest first, WriteRequest second) {
      return WriteCoordinator.this.submitPair(first, second, this::next);
    }

    /** See {@link WriteCoordinator#undo(UndoToken)}. */
    public CompletableFuture<WriteResult> undo(UndoToken write) {
      return WriteCoordinator.this.undo(write, this::next);
    }

    /** See {@link WriteCoordinator#undoPair}. */
    public CompletableFuture<PairResult> undoPair(UndoToken first, UndoToken second) {
      return WriteCoordinator.this.undoPair(first, second, this::next);
    }

    /** Says that nothing more comes, and that the caller tells what became of it. */
    public CompletableFuture<Void> end() {
      return WriteCoordinator.this.submit(
          () -> {
            if (commands != null) {
              commands.end(id);
            }
            return null;
          },
          reason -> null);
    }

    private UUID next() {
      return CommandRecords.transaction(id, ++count);
    }
  }

  // The queue.

  /** Something to do; or its refusal, when the executor does not run it. */
  private record Job(Runnable run, Runnable refuse) {}

  /** Does the same for what may leave a case open, or end one. */
  private <T> CompletableFuture<T> submitWrite(Supplier<T> task, Function<Refusal, T> refusal) {
    return submit(
        () -> {
          try {
            return task.get();
          } finally {
            tellOpenCases();
          }
        },
        refusal);
  }

  private <T> CompletableFuture<T> submit(Supplier<T> task, Function<Refusal, T> refusal) {
    CompletableFuture<T> result = new CompletableFuture<>();
    Job job =
        new Job(
            () -> {
              T value;
              try {
                value = task.get();
              } catch (RuntimeException e) {
                // Every result of a transaction is typed further down: this is about the rest.
                String name = e.getClass().getName();
                LOG.error("a defect of the coordinator: {0}", LogValue.type(e));
                value = refusal.apply(new Refusal.Defect(name));
              } catch (Error e) {
                result.completeExceptionally(e);
                throw e;
              }
              result.complete(value);
            },
            () -> result.complete(refusal.apply(Refusal.Plain.CLOSED)));
    boolean start;
    synchronized (lock) {
      if (closed) {
        start = false;
      } else {
        start = !running;
        running = true;
        jobs.add(job);
        job = null;
      }
    }
    if (job != null) {
      job.refuse().run();
    } else if (start) {
      dispatch();
    }
    return result;
  }

  private void dispatch() {
    try {
      executor.execute(this::runNext);
    } catch (RejectedExecutionException e) {
      List<Job> refused;
      synchronized (lock) {
        refused = List.copyOf(jobs);
        jobs.clear();
        chores.clear();
        running = false;
      }
      refused.forEach(job -> job.refuse().run());
    }
  }

  private void runNext() {
    Runnable next;
    synchronized (lock) {
      next = jobs.isEmpty() ? chores.remove() : jobs.remove().run();
    }
    try {
      next.run();
    } finally {
      boolean more;
      synchronized (lock) {
        more = !jobs.isEmpty() || !chores.isEmpty();
        running = more;
      }
      if (more) {
        dispatch();
      }
    }
  }

  // What the jobs do.

  private StartUp startUp() {
    try {
      return prepare();
    } catch (RuntimeException e) {
      // What is submitted next must find the same obstacle as is reported here.
      String name = e.getClass().getName();
      LOG.error("the start failed: {0}", LogValue.type(e));
      obstacle = Optional.of(new Refusal.Defect(name));
      return StartUp.blocked(obstacle.get());
    }
  }

  private StartUp prepare() {
    SafetyDirectory directory = new SafetyDirectory(ops, application);
    try {
      directory.ensure(application);
      switch (InstanceLock.acquire(ops, application, clock, processes)) {
        case InstanceLock.Acquired.Held(var process) -> {
          obstacle = Optional.of(new Refusal.OtherInstance(process));
          LOG.warning("another instance is running: nothing will be written");
          return StartUp.blocked(obstacle.get());
        }
        case InstanceLock.Acquired.Taken(InstanceLock taken) -> instance = Optional.of(taken);
      }
    } catch (FileOpsException e) {
      obstacle =
          Optional.of(new Refusal.WorkspaceReadOnly(Refusal.Part.INSTANCE_LOCK, e.getMessage()));
      return StartUp.blocked(obstacle.get());
    }

    vault = BackupVault.open(directory, clock);
    journal = Journal.open(directory, clock);
    transactions = new Transactions(workspace, evaluator, directory, vault, journal);
    backups = new Backups(ops, vault, journal);
    trash = new Trash(directory, clock);
    Recovery.Report report = Recovery.run(ops, vault, journal, directoriesOfFiles());
    transactions.keep(report.findings());
    List<String> problems = new ArrayList<>(report.failures());
    Optional<Journal.History> history = Optional.empty();
    try {
      history = Optional.of(journal.read());
    } catch (FileOpsException e) {
      problems.add(e.getMessage());
    }
    commands = new CommandRecords(ops, application);
    fileCommands =
        new FileCommands(
            workspace,
            transactions,
            planner,
            new Relocations(ops, vault, journal),
            journal,
            trash,
            commands,
            clock,
            this::undoing);
    CommandRecords.Found left = new CommandRecords.Found(List.of(), Optional.empty());
    if (transactions.obstacle().isEmpty()) {
      // Otherwise it stays, for a start that can remove it.
      left = commands.take();
      problems.addAll(maintain());
    }
    halves = history.map(WriteCoordinator::halfPairs);
    told = openCases();
    return new StartUp(
        transactions.obstacle(),
        report.findings().stream().map(WriteCoordinator::interrupted).toList(),
        halves.orElse(List.of()),
        stopped(left.entries(), history),
        left.unreadable(),
        report.damage().size(),
        report.removedTempFiles().size(),
        problems);
  }

  /** Where temp files may have been left. */
  private Collection<Path> directoriesOfFiles() {
    Set<Path> directories = new TreeSet<>();
    workspace.scanner().scan().files().keySet().forEach(file -> directories.add(file.getParent()));
    try {
      directories.addAll(trash.places());
    } catch (FileOpsException e) {
      // What is there stays, and is not in the way.
    }
    return directories;
  }

  private static List<StartUp.HalfPair> halfPairs(Journal.History history) {
    return history.halfPairs().stream().map(WriteCoordinator::halfPair).toList();
  }

  private OpenCases openCases() {
    return new OpenCases(
        transactions.leftOpen().stream().map(WriteCoordinator::interrupted).toList(),
        halves.orElse(told.halfPairs()));
  }

  /** Sees what the last job has left for the user, and tells it if it is not what was told. */
  private void tellOpenCases() {
    Consumer<OpenCases> listener = onOpenCases;
    if (listener == null || transactions == null) {
      return;
    }
    try {
      transactions.settleAll();
      if (transactions.takeConcluded()) {
        // The second change of a pair may be among them.
        halves = Optional.empty();
      }
      if (halves.isEmpty()) {
        try {
          halves = Optional.of(halfPairs(journal.read()));
        } catch (FileOpsException e) {
          LOG.warning("the journal cannot be read: half-done pairs are told later");
        }
      }
      OpenCases now = openCases();
      if (!now.equals(told)) {
        told = now;
        listener.accept(now);
      }
    } catch (RuntimeException e) {
      LOG.error("what is left open cannot be told: {0}", LogValue.type(e));
    }
  }

  /** Ends the pair of which only this write was made, or remained to be undone. */
  private void endHalfPair(UndoToken undone) {
    if (obstacle.isPresent()) {
      return;
    }
    Optional<UUID> pair = Optional.ofNullable(endedByUndo.remove(undone.transaction()));
    if (pair.isEmpty() && !halves.equals(Optional.of(List.of()))) {
      try {
        pair =
            journal.read().halfPairs().stream()
                .filter(begin -> begin.transaction().equals(undone.transaction()))
                .map(begin -> begin.pair().orElseThrow().pair())
                .findFirst();
      } catch (FileOpsException e) {
        // It is told until the user says otherwise.
      }
    }
    // Without the record, it is told again: nothing depends on it.
    pair.ifPresent(this::settleCase);
  }

  /** Those of which something was not written, or may not have been. */
  private List<StartUp.Stopped> stopped(
      List<CommandRecords.Entry> entries, Optional<Journal.History> history) {
    return entries.stream()
        .map(entry -> stopped(entry, history))
        .filter(one -> one.files().stream().anyMatch(file -> file.state() != StartUp.State.WRITTEN))
        .toList();
  }

  /** The recovery has concluded on every transaction that it could, from the files themselves. */
  private StartUp.Stopped stopped(CommandRecords.Entry entry, Optional<Journal.History> history) {
    List<Journal.Transaction> made =
        history.stream()
            .flatMap(read -> read.transactions().stream())
            .filter(one -> entry.has(one.begin().transaction()))
            .toList();
    List<StartUp.FileState> files = new ArrayList<>();
    for (Path file : new LinkedHashSet<>(entry.files())) {
      List<Journal.Transaction> here =
          made.stream().filter(one -> one.begin().file().equals(file)).toList();
      long written = here.stream().filter(Journal.Transaction::committed).count();
      StartUp.State state;
      if (here.stream().anyMatch(one -> one.completion().isEmpty())) {
        state = StartUp.State.UNKNOWN;
      } else if (written >= Collections.frequency(entry.files(), file)) {
        state = StartUp.State.WRITTEN;
      } else if (history.isEmpty() || journal.isCutShort()) {
        state = StartUp.State.UNKNOWN;
      } else {
        state = written == 0 ? StartUp.State.NOT_WRITTEN : StartUp.State.PARTLY_WRITTEN;
      }
      files.add(new StartUp.FileState(file, state));
    }
    List<StartUp.HalfPair> halves =
        history.stream()
            .flatMap(read -> read.halfPairs().stream())
            .filter(first -> entry.has(first.transaction()))
            .map(WriteCoordinator::halfPair)
            .toList();
    return new StartUp.Stopped(
        entry.command(), entry.operation(), entry.course(), entry.time(), files, halves);
  }

  private static StartUp.HalfPair halfPair(Begin first) {
    PairMember member = first.pair().orElseThrow();
    return new StartUp.HalfPair(
        member.pair(), first.operation(), first.file(), member.other(), first.time());
  }

  private static StartUp.Interrupted interrupted(Recovery.Finding finding) {
    Begin begin = finding.transaction();
    Optional<Path> backup = Optional.empty();
    StartUp.Conclusion conclusion;
    switch (finding) {
      case Recovery.Finding.NotWritten same -> conclusion = StartUp.Conclusion.NOT_WRITTEN;
      case Recovery.Finding.Written same -> conclusion = StartUp.Conclusion.WRITTEN;
      case Recovery.Finding.ChangedElsewhere changed -> {
        conclusion = StartUp.Conclusion.CHANGED_ELSEWHERE;
        backup = changed.backup().map(Backup::location);
      }
      case Recovery.Finding.InBothPlaces both -> conclusion = StartUp.Conclusion.IN_BOTH_PLACES;
      case Recovery.Finding.Undetermined open -> conclusion = StartUp.Conclusion.UNDETERMINED;
    }
    return new StartUp.Interrupted(
        begin.transaction(),
        begin.operation(),
        begin.file(),
        begin.time(),
        conclusion,
        begin
            .relocation()
            .filter(where -> !FileNames.same(where.to(), begin.file()))
            .map(where -> where.to()),
        backup);
  }

  /** Removes old backups and old records. Returns what could not be removed. */
  private List<String> maintain() {
    maintained = clock.instant();
    BackupVault.Pruned backups = vault.prune(retention);
    Journal.Pruned segments = pruneJournal();
    LOG.debug(
        "removed {0} backups, {1} segments",
        LogValue.number(backups.removed()), LogValue.number(segments.removed()));
    List<String> failures = new ArrayList<>(backups.failures());
    failures.addAll(segments.failures());
    return failures;
  }

  private Journal.Pruned pruneJournal() {
    return journal.prune(
        clock.instant().minus(Duration.ofDays(retention.keepDays())), Journal.MAX_BYTES);
  }

  /**
   * Does the same once a day at most, when nothing else is to be done. A write that comes meanwhile
   * waits for one part at most: the backups of one file, or the journal, whose size is limited.
   * What cannot be removed is reported by the next start.
   */
  private void maintainLater() {
    if (Duration.between(maintained, clock.instant()).compareTo(MAINTENANCE) < 0) {
      return;
    }
    maintained = clock.instant();
    chore(() -> {
      try {
        for (Path directory : vault.directories()) {
          chore(() -> vault.prune(List.of(directory), retention));
        }
      } catch (FileOpsException e) {
        LOG.warning("the backups cannot be listed");
      }
      chore(this::pruneJournal);
    });
  }

  /** To be called by a job or another chore: the queue then runs, and goes on to this. */
  private void chore(Runnable part) {
    synchronized (lock) {
      chores.add(() -> {
        try {
          part.run();
        } catch (RuntimeException e) {
          LOG.error("a defect of the maintenance: {0}", LogValue.type(e));
        }
      });
    }
  }

  private WriteResult run(
      WriteRequest request, Optional<PairMember> pair, Supplier<UUID> identifiers) {
    if (obstacle.isPresent()) {
      return Refused.because(obstacle.get());
    }
    WriteResult result = transactions.run(request, pair, identifiers);
    if (result instanceof Written) {
      maintainLater();
    }
    return result;
  }

  private PairResult noted(PairResult result) {
    if (result instanceof PairResult.HalfDone) {
      halves = Optional.empty();
    }
    return result;
  }

  private PairResult runPair(WriteRequest first, WriteRequest second, Supplier<UUID> identifiers) {
    if (obstacle.isPresent()) {
      return new PairResult.NothingDone(Member.FIRST, Refused.because(obstacle.get()));
    }
    Path firstFile;
    Path secondFile;
    try {
      firstFile = transactions.realPath(first.file());
      secondFile = transactions.realPath(second.file());
    } catch (FileOpsException e) {
      Refusal reason =
          new Refusal.WriteFailed(Refusal.Step.LOCATE, e.getMessage(), Optional.empty());
      return new PairResult.NothingDone(Member.FIRST, Refused.because(reason));
    }
    if (firstFile.equals(secondFile)) {
      return new PairResult.NothingDone(
          Member.FIRST, Refused.because(Refusal.Plain.PAIR_ON_ONE_FILE));
    }
    Optional<WriteResult> impediment = transactions.impediment(second);
    if (impediment.isPresent()) {
      return new PairResult.NothingDone(Member.SECOND, impediment.get());
    }

    UUID pair = UUID.randomUUID();
    WriteResult added =
        run(first, Optional.of(new PairMember(pair, true, secondFile)), identifiers);
    if (added instanceof ReplacedNotConfirmed) {
      return new PairResult.HalfDone(pair, added, Optional.empty());
    }
    if (!(added instanceof Written firstWritten)) {
      // Also when there was nothing to add: the text would then be removed and be nowhere.
      return new PairResult.NothingDone(Member.FIRST, added);
    }
    WriteResult removed =
        run(second, Optional.of(new PairMember(pair, false, firstFile)), identifiers);
    return removed instanceof Written secondWritten
        ? new PairResult.Done(firstWritten, secondWritten)
        : new PairResult.HalfDone(pair, added, Optional.of(removed));
  }

  private Settled settleCase(UUID identifier) {
    if (obstacle.isPresent()) {
      return Settled.NOT_RECORDED;
    }
    Optional<ReadOnly> refused;
    if (journal.isLeftOpen(identifier)
        && journal.unfinished().stream().anyMatch(b -> b.transaction().equals(identifier))) {
      refused = journal.abort(identifier);
    } else {
      try {
        if (journal.read().halfPairs().stream()
            .noneMatch(begin -> begin.pair().orElseThrow().pair().equals(identifier))) {
          return Settled.NOT_OPEN;
        }
      } catch (FileOpsException e) {
        return Settled.NOT_RECORDED;
      }
      refused = journal.settlePair(identifier);
      halves = Optional.empty();
    }
    return refused.isEmpty() ? Settled.RECORDED : Settled.NOT_RECORDED;
  }

  private BackupList listBackups(Path file) {
    if (backups == null) {
      return new BackupList.Unavailable(obstacle.orElseThrow());
    }
    try {
      return new BackupList.Found(backups.list(transactions.realPath(file)));
    } catch (FileOpsException e) {
      return new BackupList.Unavailable(
          new Refusal.WorkspaceReadOnly(Refusal.Part.BACKUPS, e.getMessage()));
    }
  }

  private BackupComparison comparison(Path file, StoredBackup backup) {
    if (backups == null) {
      return new BackupComparison(
          new Preview.Refused(List.of(obstacle.orElseThrow())), Optional.empty());
    }
    List<Fingerprint> seen = new ArrayList<>();
    Preview preview =
        dryRun.of(
            restoring(
                file,
                base -> {
                  base.text().fingerprint().ifPresent(seen::add);
                  return restore(base, backup, Optional.empty());
                }));
    boolean possible =
        preview instanceof Preview.Change(_, GateVerdict verdict, _)
            && verdict instanceof GateVerdict.Passed;
    return new BackupComparison(
        preview,
        possible
            ? Optional.of(
                restoring(file, base -> restore(base, backup, Optional.of(seen.getFirst()))))
            : Optional.empty());
  }

  private Optional<WriteDetails> detailsOf(UndoToken write) {
    if (backups == null) {
      return Optional.empty();
    }
    try {
      return backups.details(write.transaction());
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  private Optional<List<JournaledWrite>> listWritesSince(Instant since) {
    if (backups == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(backups.writesSince(since));
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  // Operations of the store itself.

  private static WriteRequest restoring(Path file, Operation operation) {
    // There are backups of an archive only where the archive operation wrote it.
    return new WriteRequest(RESTORE, file, new WriteTarget.WholeFile(true), operation, false);
  }

  private Outcome restore(Operation.Base base, StoredBackup backup, Optional<Fingerprint> seen) {
    try {
      return backups.restore(base, transactions.realPath(base.file()), backup, seen);
    } catch (FileOpsException e) {
      return new Outcome.Refused(RestoreRefusals.BACKUP_GONE);
    }
  }

  static Outcome creation(Operation.Base base, String text) {
    if (!text.isEmpty() && !text.endsWith("\n")) {
      return new Outcome.Refused(NO_FINAL_NEWLINE);
    }
    if (text.isEmpty()) {
      return new Outcome.NoChange();
    }
    SourceText source = SourceText.of(text);
    Document after = OrgParser.parse(source, base.text().settings());
    EditPlan plan =
        Restoration.plan(base.text().document(), after, List.of(TextEdit.insert(0, text)));
    return new Outcome.Change(plan);
  }

  private WriteRequest undoing(UndoToken write) {
    // An archive may be written: only what the archive operation wrote there can be undone.
    return new WriteRequest(
        UNDO, write.file(), new WriteTarget.WholeFile(true), base -> undo(base, write), false);
  }

  private Outcome undo(Operation.Base base, UndoToken write) {
    Journal.Transaction transaction;
    try {
      Optional<Journal.Transaction> found = journal.read().find(write.transaction());
      if (found.isEmpty()
          || !found.get().begin().file().equals(transactions.realPath(base.file()))) {
        return new Outcome.Refused(UndoRefusals.UNKNOWN);
      }
      transaction = found.get();
    } catch (FileOpsException e) {
      return new Outcome.Refused(UndoRefusals.UNKNOWN);
    }
    Begin begin = transaction.begin();
    if (!transaction.committed()) {
      return new Outcome.Refused(UndoRefusals.NOT_WRITTEN);
    }
    if (begin.relocation().isPresent()) {
      // Nothing was written: undo(FileUndo) is for it.
      return new Outcome.Refused(UndoRefusals.UNKNOWN);
    }
    if (begin.creation()) {
      return new Outcome.Refused(UndoRefusals.CREATED_FILE);
    }
    byte[] content = base.text().source().text().getBytes(StandardCharsets.UTF_8);
    Optional<byte[]> before = begin.contentBefore(content);
    if (before.isEmpty() || !(Utf8.decode(before.get()) instanceof Utf8.Decoded.Valid valid)) {
      return new Outcome.Refused(UndoRefusals.CHANGED_SINCE);
    }
    Document then = OrgParser.parse(valid.source(), base.text().settings());
    List<TextEdit> edits = Restoration.edits(begin.inverse(), content);
    return new Outcome.Change(Restoration.plan(base.text().document(), then, edits));
  }
}
