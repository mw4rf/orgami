package orgami.store;

import java.nio.file.Path;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import orgami.store.FileLoader.LoadResult;
import orgami.store.FilePlanner.Plan;
import orgami.store.FilePlanner.Planned;
import orgami.store.FilePlanner.Wanted;
import orgami.store.FileResult.Done;
import orgami.store.FileResult.HalfDone;
import orgami.store.FileResult.NotConfirmed;
import orgami.store.FileResult.NothingDone;
import orgami.store.FileUndo.Step;
import orgami.store.JournalRecord.Begin;
import orgami.store.JournalRecord.Relocation;
import orgami.store.JournalRecord.What;
import orgami.store.Relocations.Made;
import orgami.store.WriteCoordinator.Course;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WriteResult.NoChange;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

/**
 * Executes the commands that give a file or a folder another place, with the writes that go with
 * them, and undoes them. Part of the {@link WriteCoordinator}, on its thread.
 */
final class FileCommands {
  private static final Log LOG = Log.of(WriteCoordinator.class);
  private static final String UNDO = "undo";

  private final Workspace workspace;
  private final Transactions transactions;
  private final FilePlanner planner;
  private final Relocations relocations;
  private final Journal journal;
  private final Trash trash;
  private final CommandRecords commands;
  private final InstantSource clock;
  private final Function<UndoToken, WriteRequest> undoing;

  /**
   * @param undoing makes the request that undoes a write
   */
  FileCommands(
      Workspace workspace,
      Transactions transactions,
      FilePlanner planner,
      Relocations relocations,
      Journal journal,
      Trash trash,
      CommandRecords commands,
      InstantSource clock,
      Function<UndoToken, WriteRequest> undoing) {
    this.workspace = workspace;
    this.transactions = transactions;
    this.planner = planner;
    this.relocations = relocations;
    this.journal = journal;
    this.trash = trash;
    this.commands = commands;
    this.clock = clock;
    this.undoing = undoing;
  }

  /** What a command under way has done so far. */
  private final class Progress {
    final String operation;
    final Course course;
    final Supplier<UUID> identifiers;
    final List<Step> steps = new ArrayList<>();
    final Map<Path, FileSnapshot> files = new LinkedHashMap<>();
    final List<WritePolicy.Reason> warnings = new ArrayList<>();

    Progress(String operation, Course course, Supplier<UUID> identifiers) {
      this.operation = operation;
      this.course = course;
      this.identifiers = identifiers;
    }

    FileUndo made() {
      return new FileUndo(operation, course, steps);
    }

    /** Makes a write. Returns how it ended if the command cannot go on. */
    Optional<FileResult> write(WriteRequest request) {
      WriteResult result = transactions.run(request, Optional.empty(), identifiers);
      switch (result) {
        case Written written -> {
          steps.add(Step.of(written.undo()));
          files.put(written.snapshot().path(), written.snapshot());
          warnings.addAll(written.warnings());
          return Optional.empty();
        }
        case NoChange _ -> {
          return Optional.empty();
        }
        case ReplacedNotConfirmed open -> steps.add(Step.of(open.undo()));
        case Refused _, WriteResult.ChangedOnDisk _, WriteResult.RecoveryPending _ -> {}
      }
      return Optional.of(stopped(request.file(), result));
    }

    FileResult stopped(Path file, WriteResult why) {
      return steps.isEmpty()
          ? new NothingDone(file, why)
          : new HalfDone(made(), file, why, Optional.empty());
    }

    /** Gives the file or the folder its place. Returns how it ended if it is not certain. */
    Optional<FileResult> relocate(Wanted wanted) {
      Plan plan;
      switch (planner.plan(wanted)) {
        case Planned.Ready(Plan ready) -> plan = ready;
        case Planned.Nothing() -> {
          return Optional.empty();
        }
        case Planned.Refused(Path file, List<Refusal> reasons) -> {
          return Optional.of(stopped(file, new Refused(reasons)));
        }
      }
      Path to;
      Path realTo;
      try {
        to = wanted.trashes() ? trash.reserve(wanted.from()) : wanted.to().orElse(wanted.from());
        realTo =
            wanted.trashes() ? transactions.realPath(to) : plan.realTo().orElse(plan.realFrom());
      } catch (FileOpsException e) {
        return Optional.of(
            stopped(
                wanted.from(),
                Refused.because(
                    new Refusal.WriteFailed(
                        Refusal.Step.CREATE, e.getMessage(), Optional.empty()))));
      }
      Optional<Path> place =
          wanted.what() == What.FILE || wanted.what() == What.FOLDER
              ? Optional.of(to)
              : Optional.empty();
      Path inWorkspace = trash.holds(wanted.from()) ? realTo : plan.realFrom();
      return switch (relocations.run(plan, realTo, inWorkspace, identifiers)) {
        case Made.Done(UUID transaction) -> {
          steps.add(new Step(transaction, wanted.from(), place));
          warnings.addAll(plan.warnings());
          warnings.addAll(transactions.takeUntold(plan.realFrom()));
          transactions.lookAgain(plan.realFrom());
          follow(plan, to);
          yield Optional.empty();
        }
        case Made.NotMade(WriteResult why) -> {
          if (wanted.trashes()) {
            trash.release(to);
          }
          workspace.refresh();
          yield Optional.of(stopped(wanted.from(), why));
        }
        case Made.Open(UUID transaction, String detail) -> {
          steps.add(new Step(transaction, wanted.from(), place));
          workspace.refresh();
          yield Optional.of(new NotConfirmed(made(), wanted.from(), detail, Optional.empty()));
        }
      };
    }

    /** Has the workspace show the files where they are now. */
    private void follow(Plan plan, Path to) {
      Path from = plan.wanted().from();
      List<Path> targets = new ArrayList<>();
      if (plan.source().isPresent() && !trash.holds(to)) {
        targets.add(to);
      } else if (plan.source().isEmpty()) {
        plan.files().forEach(file -> targets.add(to.resolve(from.relativize(file))));
      }
      List<FileSnapshot> come = new ArrayList<>();
      for (Path target : targets) {
        // Parsed anew: the settings of a file may depend on where it is.
        if (workspace.loader().load(target, Optional.empty())
            instanceof LoadResult.Loaded(FileSnapshot snapshot)) {
          come.add(snapshot);
        }
      }
      plan.files().forEach(files::remove);
      come.forEach(file -> files.put(file.path(), file));
      workspace.replace(plan.files(), come);
    }

    FileResult done() {
      return new Done(made(), List.copyOf(files.values()), warnings.stream().distinct().toList());
    }
  }

  /**
   * @param command identifies the command; the transactions are numbered from it
   */
  FileResult run(FileCommand command, UUID id, Supplier<UUID> identifiers) {
    FileOperation operation = command.operation();
    FileResult result = attempt(command, id, identifiers);
    log(operation.name(), result);
    return result;
  }

  private FileResult attempt(FileCommand command, UUID id, Supplier<UUID> identifiers) {
    Path subject = command.operation().subject();
    if (transactions.obstacle().isPresent()) {
      return new NothingDone(subject, Refused.because(transactions.obstacle().get()));
    }
    // Everything is tried before anything is done.
    for (WriteRequest write : command.writes()) {
      Optional<WriteResult> impediment = transactions.impediment(write);
      if (impediment.isPresent() && !(impediment.get() instanceof NoChange)) {
        return new NothingDone(write.file(), impediment.get());
      }
    }
    Wanted wanted = Wanted.of(command.operation());
    for (Path path : places(wanted)) {
      Optional<WriteResult> unsettled = transactions.settle(path);
      if (unsettled.isPresent()) {
        return new NothingDone(subject, unsettled.get());
      }
    }
    Path realFrom;
    switch (planner.plan(wanted)) {
      case Planned.Ready(Plan plan) -> realFrom = plan.realFrom();
      case Planned.Nothing() -> {
        return new FileResult.NoChange();
      }
      case Planned.Refused(Path file, List<Refusal> reasons) -> {
        return new NothingDone(file, new Refused(reasons));
      }
    }

    List<Path> files = new ArrayList<>();
    command.writes().forEach(write -> files.add(real(write.file())));
    files.add(realFrom);
    begin(id, command.operation().name(), Course.CHANGE, files);
    Progress progress = new Progress(command.operation().name(), Course.CHANGE, identifiers);
    FileResult result = make(command.writes(), wanted, progress);
    commands.end(id);
    return result;
  }

  private FileResult make(List<WriteRequest> writes, Wanted wanted, Progress progress) {
    for (WriteRequest write : writes) {
      Optional<FileResult> end = progress.write(write);
      if (end.isPresent()) {
        return end.get();
      }
    }
    Map<Path, Fingerprint> seen = new HashMap<>(wanted.seen().orElse(Map.of()));
    // A file that this command has just written is shown as it was before.
    progress.files.forEach((path, file) ->
        seen.computeIfPresent(path, (_, _) -> file.content().fingerprint().orElse(null)));
    return progress
        .relocate(wanted.seen().isPresent() ? wanted.seeing(seen) : wanted)
        .orElseGet(progress::done);
  }

  private void begin(UUID id, String operation, Course course, List<Path> files) {
    if (files.size() > 1) {
      commands.begin(new CommandRecords.Entry(id, clock.instant(), operation, course, files));
    }
  }

  private static List<Path> places(Wanted wanted) {
    List<Path> places = new ArrayList<>(List.of(wanted.from()));
    wanted.to().ifPresent(places::add);
    return places;
  }

  private Path real(Path file) {
    try {
      return transactions.realPath(file);
    } catch (FileOpsException e) {
      return file;
    }
  }

  // --- Undo ------------------------------------------------------------------

  /** A step of a command that was made, and its record. */
  private record Past(Step step, Begin begin) {
    /** What takes back the other place of a file or a folder. */
    Optional<Wanted> back(Optional<Map<Path, Fingerprint>> seen) {
      return begin
          .relocation()
          .map(Relocation::what)
          .map(what ->
              new Wanted(
                  UNDO,
                  switch (what) {
                    case FILE, FOLDER -> what;
                    case NEW_FOLDER -> What.REMOVED_FOLDER;
                    case REMOVED_FOLDER -> What.NEW_FOLDER;
                  },
                  step.to().orElse(step.file()),
                  step.to().map(_ -> step.file()),
                  what == What.FILE ? seen : Optional.empty(),
                  false,
                  true));
    }
  }

  /** Undoes a command, from its last step to the first. Everything is tried before. */
  FileResult undo(FileUndo made, UUID id, Supplier<UUID> identifiers) {
    FileResult result = attempt(made, id, identifiers);
    log(UNDO, result);
    return result;
  }

  private FileResult attempt(FileUndo made, UUID id, Supplier<UUID> identifiers) {
    Path subject = made.steps().getLast().file();
    if (transactions.obstacle().isPresent()) {
      return new NothingDone(subject, Refused.because(transactions.obstacle().get()));
    }
    for (Step step : made.steps()) {
      for (Path path : List.of(step.file(), step.to().orElse(step.file()))) {
        Optional<WriteResult> unsettled = transactions.settle(path);
        if (unsettled.isPresent()) {
          return new NothingDone(path, unsettled.get());
        }
      }
    }
    List<Past> past = new ArrayList<>();
    try {
      Journal.History history = journal.read();
      for (Step step : made.steps()) {
        Optional<Journal.Transaction> found = history.find(step.transaction());
        if (found.isEmpty()) {
          return refused(step.file(), UndoRefusals.UNKNOWN);
        }
        if (found.get().completion().isEmpty()) {
          return refused(step.file(), UndoRefusals.CHANGED_SINCE);
        }
        if (found.get().committed()) {
          past.add(new Past(step, found.get().begin()));
        }
      }
    } catch (FileOpsException e) {
      return refused(subject, UndoRefusals.UNKNOWN);
    }
    if (past.isEmpty()) {
      return refused(subject, UndoRefusals.NOT_WRITTEN);
    }
    Optional<FileResult> obstacle = rehearse(past);
    if (obstacle.isPresent()) {
      return obstacle.get();
    }

    begin(
        id,
        made.operation(),
        made.undoing(),
        past.reversed().stream()
            .map(Past::begin)
            .map(begin -> begin.relocation().map(Relocation::to).orElse(begin.file()))
            .toList());
    Progress progress = new Progress(made.operation(), made.undoing(), identifiers);
    FileResult result = back(made, past, progress);
    commands.end(id);
    return result;
  }

  private static FileResult refused(Path file, String key) {
    return new NothingDone(file, Refused.because(new Refusal.ByOperation(key)));
  }

  /** Returns what stands in the way of an undo. */
  private Optional<FileResult> rehearse(List<Past> past) {
    // Where each file is after the last step, and what it was left with.
    Map<Path, Fingerprint> left = new LinkedHashMap<>();
    for (Past one : past) {
      Map<Path, Fingerprint> moved = new LinkedHashMap<>();
      left.forEach((path, content) -> moved.put(one.step().follow(path), content));
      left.clear();
      left.putAll(moved);
      if (one.begin().relocation().stream().allMatch(where -> where.what() == What.FILE)) {
        left.put(one.step().to().orElse(one.step().file()), one.begin().after());
      }
    }
    for (Map.Entry<Path, Fingerprint> file : left.entrySet()) {
      try {
        if (!Fingerprint.of(workspace.ops().read(file.getKey())).equals(file.getValue())) {
          return Optional.of(refused(file.getKey(), UndoRefusals.CHANGED_SINCE));
        }
      } catch (FileOpsException e) {
        return Optional.of(refused(file.getKey(), UndoRefusals.CHANGED_SINCE));
      }
    }
    for (int i = 0; i < past.size(); i++) {
      Step step = past.get(i).step();
      Optional<Wanted> wanted = past.get(i).back(Optional.empty());
      if (wanted.isPresent()) {
        if (planner.plan(wanted.get()) instanceof Planned.Refused(Path file, var reasons)) {
          return Optional.of(new NothingDone(file, new Refused(reasons)));
        }
        continue;
      }
      Path now = step.file();
      for (Past later : past.subList(i + 1, past.size())) {
        now = later.step().follow(now);
      }
      // One that has another place now can be tried only once it is back. It holds what it was left
      // with, so that its text can be given back.
      if (now.equals(step.file())) {
        Optional<WriteResult> impediment = transactions.impediment(undoing.apply(step.token()));
        if (impediment.isPresent() && !(impediment.get() instanceof NoChange)) {
          return Optional.of(new NothingDone(step.file(), impediment.get()));
        }
      }
    }
    return Optional.empty();
  }

  private FileResult back(FileUndo made, List<Past> past, Progress progress) {
    for (int i = past.size() - 1; i >= 0; i--) {
      Past one = past.get(i);
      Optional<Wanted> wanted =
          one.back(
              Optional.of(Map.of(one.step().to().orElse(one.step().file()), one.begin().after())));
      Optional<FileResult> end =
          wanted.isPresent()
              ? progress.relocate(wanted.get())
              : progress.write(undoing.apply(one.step().token()));
      if (end.isPresent()) {
        boolean open =
            end.get() instanceof NotConfirmed
                || end.get() instanceof HalfDone half && half.why() instanceof ReplacedNotConfirmed;
        List<Step> rest = past.subList(0, open ? i : i + 1).stream().map(Past::step).toList();
        Optional<FileUndo> left =
            rest.isEmpty()
                ? Optional.empty()
                : Optional.of(new FileUndo(made.operation(), made.course(), rest));
        return switch (end.get()) {
          case HalfDone(FileUndo undone, Path file, WriteResult why, _) ->
              new HalfDone(undone, file, why, left);
          case NotConfirmed(FileUndo undone, Path file, String detail, _) ->
              new NotConfirmed(undone, file, detail, left);
          case FileResult other -> other;
        };
      }
    }
    return progress.done();
  }

  /** Names, kinds and numbers only. */
  private static void log(String operation, FileResult result) {
    LogValue name = LogValue.key(operation);
    switch (result) {
      case Done done ->
          LOG.debug("{0}: done, {1} steps", name, LogValue.number(done.undo().steps().size()));
      case FileResult.NoChange _ -> LOG.debug("{0}: no change", name);
      case NothingDone(_, Refused(List<Refusal> reasons)) ->
          LOG.warning(
              "{0}: refused, nothing done: {1}",
              name, LogValue.list(reasons.stream().map(RefusalCodes::of).toList()));
      case NothingDone _ -> LOG.warning("{0}: given up, nothing done", name);
      case HalfDone half ->
          LOG.warning(
              "{0}: stopped after {1} steps", name, LogValue.number(half.undo().steps().size()));
      case NotConfirmed _ -> LOG.warning("{0}: made, not confirmed", name);
    }
  }
}
