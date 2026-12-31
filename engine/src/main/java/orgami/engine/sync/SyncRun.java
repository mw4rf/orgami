package orgami.engine.sync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.git.Commit;
import orgami.engine.git.GitProcess;
import orgami.store.GitIndexLock;
import orgami.store.Log;
import orgami.store.LogValue;

/** One synchronisation, or a part of one; see {@link GitSync} for what it promises. */
final class SyncRun {
  private static final Log LOG = Log.of(GitSync.class);

  /** What git leaves in its directory while an operation is not concluded. */
  private static final List<String> UNFINISHED =
      List.of("MERGE_HEAD", "CHERRY_PICK_HEAD", "REVERT_HEAD", "rebase-merge", "rebase-apply");

  /** How often to send, and how often to rehearse, while somebody else moves the branches. */
  private static final int ATTEMPTS = 3;

  /** What git says when the branch no longer leads to the commit that it is to move to. */
  private static final String NOT_AHEAD = "Not possible to fast-forward";

  private final GitProcess process;
  private final GitCalls git;
  private final SyncRequest request;
  private final Path repository;
  private final SyncListener listener;
  private final boolean endsByForce;
  private final WorkspaceFiles files;

  private final Map<SyncStep, StepResult> steps = new LinkedHashMap<>();
  private SyncStep step = SyncStep.STATUS;
  private Path gitDirectory;
  private Merging merging;
  private boolean holding;
  private final Set<String> changed = new TreeSet<>();
  private List<Path> conflictedFiles = List.of();
  private List<Path> blockingFiles = List.of();
  private Optional<NeedsChoice> needsChoice = Optional.empty();
  private Optional<SyncResult.Arrival> arrival = Optional.empty();
  private int leftAlone;

  SyncRun(
      GitProcess process,
      GitSync.Limits limits,
      SyncRequest request,
      Path repository,
      SyncListener listener,
      boolean endsByForce) {
    this.process = process;
    this.git = new GitCalls(process, limits);
    this.request = request;
    this.repository = repository;
    this.listener = listener;
    this.endsByForce = endsByForce;
    this.files = new WorkspaceFiles(request.repository(), repository, request.workspace());
  }

  private interface Work<T> {
    T run() throws GitFailure;
  }

  // The runs

  /** Everything that the request wants, with the writes held from the beginning to the end. */
  SyncResult all() {
    try {
      return held(() ->
          result(
              !request.pull() || !request.push(),
              () -> {
                TreeStatus status = inspect(true);
                addAndCommit(status, Optional.empty());
                exchange();
              }));
    } catch (GitFailure e) {
      throw new IllegalStateException("not told as a result", e);
    }
  }

  /**
   * @param subject of a version that is marked, for which a commit without a file will do
   */
  SyncResult commit(Optional<String> subject) {
    return result(true, () -> addAndCommit(inspect(false), subject));
  }

  SyncResult receive() {
    return result(
        true,
        () -> {
          inspect(true);
          receiveAndMerge();
        });
  }

  SyncResult send() {
    return result(
        true,
        () -> {
          inspect(true);
          Optional<GitFailure> rejection = push();
          if (rejection.isPresent()) {
            throw rejection.get();
          }
        });
  }

  SyncResult resolve(NeedsChoice.Sides sides, Map<String, FileResolution> resolutions) {
    return result(
        true,
        () -> {
          inspect(true);
          mergeResolved(sides, resolutions);
        });
  }

  /** Finds where the repository is; the only part that is no step of a synchronisation. */
  SyncLook look() {
    try {
      TreeStatus status = inspect(false);
      Optional<SyncFailure> noExchange = Optional.empty();
      Optional<String> upstream = Optional.empty();
      try {
        refuseExchange(status, status.branch().orElseThrow());
        upstream = Optional.of(merging.position().upstream());
      } catch (GitFailure e) {
        noExchange = Optional.of(e.reason());
      }
      return new SyncLook(
          Optional.empty(),
          noExchange,
          workspacePaths(status.entries()).size(),
          noExchange.isPresent() ? 0 : status.ahead().orElse(0),
          noExchange.isPresent() ? 0 : status.behind().orElse(0),
          status.commit(),
          status.commit().isEmpty() ? Optional.empty() : timeOfHead(),
          upstream);
    } catch (GitFailure e) {
      if (e.reason() == SyncFailure.INTERRUPTED) {
        Thread.currentThread().interrupt();
      }
      return SyncLook.failed(e.reason());
    }
  }

  /** Without a setting of the user in it, as {@code log} would have. */
  private Optional<Instant> timeOfHead() throws GitFailure {
    String line = git.line("rev-list", "--max-count=1", "--timestamp", "HEAD");
    try {
      return Optional.of(Instant.ofEpochSecond(Long.parseLong(line.split(" ", 2)[0])));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  private interface Steps {
    void run() throws GitFailure;
  }

  private SyncResult result(boolean inPart, Steps wanted) {
    try {
      wanted.run();
    } catch (GitFailure failure) {
      // At the end, even if the step has a result from an earlier attempt.
      steps.remove(step);
      steps.put(
          step,
          new StepResult.Failed(step, failure.reason(), failure.exitCode(), failure.messages()));
      LOG.info(
          "synchronisation stopped at {0}: {1}",
          LogValue.code(step), LogValue.code(failure.reason()));
      if (failure.reason() == SyncFailure.INTERRUPTED) {
        Thread.currentThread().interrupt();
      }
    }
    List<Path> ofWorkspace =
        changed.stream().map(files::inWorkspace).flatMap(Optional::stream).sorted().toList();
    return new SyncResult(
        List.copyOf(steps.values()),
        ofWorkspace,
        changed.size() - ofWorkspace.size(),
        conflictedFiles,
        blockingFiles,
        leftAlone,
        process.removal(),
        inPart,
        needsChoice,
        arrival);
  }

  private void begin(SyncStep next) {
    step = next;
    listener.stepBegan(next);
  }

  /** Adds to what an earlier attempt of this run has done in the same step. */
  private void end(int count) {
    int all = count + (steps.get(step) instanceof StepResult.Done done ? done.count() : 0);
    steps.put(step, all > 0 ? new StepResult.Done(step, all) : new StepResult.NothingToDo(step));
  }

  /** Has the writes held while something runs, unless they are held already. */
  private <T> T held(Work<T> work) throws GitFailure {
    if (holding) {
      return work.run();
    }
    listener.began(request.repository());
    holding = true;
    try {
      return work.run();
    } finally {
      holding = false;
      listener.ended(request.repository());
    }
  }

  // Status

  /**
   * Refuses what the next steps could make worse, or fail at half way.
   *
   * @param exchanges whether the remote is needed
   */
  private TreeStatus inspect(boolean exchanges) throws GitFailure {
    begin(SyncStep.STATUS);
    List<String> places =
        git.local("rev-parse", "--show-toplevel", "--absolute-git-dir").output().lines().toList();
    if (places.size() != 2) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    gitDirectory = Path.of(places.get(1));
    merging = new Merging(git, files, gitDirectory);
    if (endsByForce) {
      process.removes(new GitIndexLock(gitDirectory, request.dryRun()));
    }
    if (!isRepository(Path.of(places.get(0)))) {
      throw new GitFailure(SyncFailure.INSIDE_ANOTHER_REPOSITORY);
    }
    if (files.isEmpty()) {
      throw new GitFailure(SyncFailure.OUTSIDE_WORKSPACE);
    }
    TreeStatus status = status();
    refuseConflict(status);
    if (isUnfinished()) {
      throw new GitFailure(SyncFailure.UNFINISHED_OPERATION);
    }
    String branch = status.branch().orElseThrow(() -> new GitFailure(SyncFailure.NO_BRANCH));
    if (exchanges) {
      refuseExchange(status, branch);
    }
    refuseCutShort(status);
    end(workspacePaths(status.entries()).size());
    return status;
  }

  private void refuseExchange(TreeStatus status, String branch) throws GitFailure {
    if (!status.hasUpstream()) {
      boolean remote = !git.local("remote").output().isBlank();
      throw new GitFailure(remote ? SyncFailure.NO_UPSTREAM : SyncFailure.NO_REMOTE);
    }
    if (isPushForced(branch)) {
      throw new GitFailure(SyncFailure.FORCED_PUSH_CONFIGURED);
    }
  }

  /** A file that a merge has left half written would be committed as if the user had cut it. */
  private void refuseCutShort(TreeStatus status) throws GitFailure {
    Set<String> cut = merging.cutShort(status.commit(), workspacePaths(status.entries()));
    if (!cut.isEmpty()) {
      blockingFiles = names(cut);
      throw new GitFailure(SyncFailure.MERGE_CUT_SHORT);
    }
    if (!request.dryRun()) {
      merging.forget();
    }
  }

  private boolean isRepository(Path top) throws GitFailure {
    try {
      return Files.isSameFile(top, repository);
    } catch (IOException e) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
  }

  private boolean isUnfinished() {
    return UNFINISHED.stream().anyMatch(name -> Files.exists(gitDirectory.resolve(name)));
  }

  private boolean isPushForced(String branch) throws GitFailure {
    GitProcess.Answer answer = git.ask("config", "-z", "--get-regexp", PushSettings.NAMES);
    // 1: there is no such setting.
    if (answer.exitCode() > 1) {
      throw GitMessages.failure(answer);
    }
    return new PushSettings(answer.fields()).isForced(branch);
  }

  // Receive and send

  /** Receives, merges and sends, again while somebody else sends in between. */
  private void exchange() throws GitFailure {
    Optional<GitFailure> rejection = Optional.empty();
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      boolean came = request.pull() && receiveAndMerge();
      if (!request.push()) {
        return;
      }
      if (rejection.isPresent() && !came) {
        // To send the same again would end the same.
        break;
      }
      rejection = push();
      if (rejection.isEmpty()) {
        return;
      }
      if (!request.pull()) {
        break;
      }
    }
    begin(SyncStep.PUSH);
    throw rejection.orElseThrow();
  }

  /** Tells whether the remote had something that was not here. */
  private boolean receiveAndMerge() throws GitFailure {
    begin(SyncStep.FETCH);
    GitCalls.succeeded(git.askRemote("fetch"));
    Merging.Position at = merging.position();
    Merging.Distance distance = merging.distance(at);
    end(distance.theirs());
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      if (attempt > 0) {
        at = merging.position();
        distance = merging.distance(at);
      }
      begin(SyncStep.REHEARSE);
      if (distance.theirs() == 0) {
        end(0);
        begin(SyncStep.MERGE);
        end(0);
        return attempt > 0;
      }
      if (merge(at, distance.mine() == 0)) {
        return true;
      }
    }
    throw new GitFailure(SyncFailure.STALE);
  }

  /** Tells whether the branch has moved; if not, it is no longer where it was. */
  private boolean merge(Merging.Position at, boolean descends) throws GitFailure {
    if (descends) {
      return move(at, merging.treeOf(at.upstream()), at::upstream);
    }
    Merging.Rehearsal rehearsal = merging.rehearse(at);
    if (!rehearsal.conflicts().isEmpty()) {
      NeedsChoice choice = merging.choice(at, rehearsal.conflicts());
      needsChoice = Optional.of(choice);
      conflictedFiles = choice.files().stream().map(ConflictedFile::file).sorted().toList();
      throw new GitFailure(SyncFailure.NEEDS_CHOICE);
    }
    return move(at, rehearsal.tree(), () -> merging.commit(at, rehearsal.tree()));
  }

  private void mergeResolved(NeedsChoice.Sides sides, Map<String, FileResolution> resolutions)
      throws GitFailure {
    begin(SyncStep.REHEARSE);
    if (request.dryRun()) {
      throw new GitFailure(SyncFailure.DRY_RUN);
    }
    Merging.Position at = merging.position();
    if (!at.head().equals(Optional.of(sides.head())) || !at.upstream().equals(sides.upstream())) {
      throw new GitFailure(SyncFailure.STALE);
    }
    Merging.Rehearsal rehearsal = merging.rehearse(at);
    Set<String> inConflict =
        rehearsal.conflicts().stream()
            .map(Merging.Conflict::path)
            .collect(Collectors.toCollection(TreeSet::new));
    // The settings of git have changed since: it is another rehearsal.
    if (inConflict.isEmpty() || !inConflict.containsAll(resolutions.keySet())) {
      throw new GitFailure(SyncFailure.STALE);
    }
    Set<String> missing = new TreeSet<>(inConflict);
    missing.removeAll(resolutions.keySet());
    if (!missing.isEmpty()) {
      conflictedFiles = names(missing);
      throw new GitFailure(SyncFailure.MISSING_CHOICE);
    }
    refuseContents(merging.choice(at, rehearsal.conflicts()), resolutions);
    String tree = merging.resolve(at, rehearsal, resolutions);
    if (!move(at, tree, () -> merging.commit(at, tree))) {
      throw new GitFailure(SyncFailure.STALE);
    }
  }

  private void refuseContents(NeedsChoice choice, Map<String, FileResolution> resolutions)
      throws GitFailure {
    Set<String> refused = new TreeSet<>();
    for (ConflictedFile file : choice.files()) {
      if (resolutions.get(file.path()) instanceof FileResolution.Merged(byte[] bytes)
          && (file.inWorkspace() && bytes.length > request.workspace().maxFileSize()
              || hasMarks(bytes)
                  && Stream.of(file.mine(), file.theirs(), file.ancestor())
                      .flatMap(Optional::stream)
                      .noneMatch(version -> hasMarks(version.bytes())))) {
        refused.add(file.path());
      }
    }
    if (!refused.isEmpty()) {
      conflictedFiles = names(refused);
      throw new GitFailure(SyncFailure.CONTENT_REFUSED);
    }
  }

  private static boolean hasMarks(byte[] bytes) {
    return new String(bytes, StandardCharsets.ISO_8859_1)
        .lines()
        .anyMatch(line -> line.startsWith("<<<<<<< ") || line.startsWith(">>>>>>> "));
  }

  /**
   * Moves the branch and the files to a commit with this tree, while nobody else writes.
   *
   * @param commit makes it, or names it; asked for once the writes are held
   * @return false if a branch has moved since: nothing was changed then
   */
  private boolean move(Merging.Position at, String tree, Work<String> commit) throws GitFailure {
    Set<String> changes = merging.changes(at, tree);
    List<Path> names = names(changes);
    steps.put(
        step,
        changes.isEmpty()
            ? new StepResult.NothingToDo(step)
            : new StepResult.Done(step, changes.size()));
    begin(SyncStep.MERGE);
    if (request.dryRun()) {
      throw new GitFailure(SyncFailure.DRY_RUN);
    }
    // Before the writes are held for nothing, and again when no file of ours can change any more.
    refuseHeld(names);
    return held(() -> {
      refuseHeld(names);
      if (!merging.position().equals(at)) {
        return false;
      }
      String target = commit.run();
      if (!merging.position().equals(at)) {
        return false;
      }
      TreeStatus before = status();
      merging.announce(tree);
      return withoutInterruption(() -> fastForward(at, target, changes, before));
    });
  }

  private void refuseHeld(List<Path> names) throws GitFailure {
    Set<Path> held = request.holds().among(names);
    if (!held.isEmpty()) {
      blockingFiles = held.stream().sorted().toList();
      throw new GitFailure(SyncFailure.HELD_BY_ANOTHER_PROGRAM);
    }
  }

  /** Takes note that the branch has moved; a run that receives twice has brought both at once. */
  private void arrived(Merging.Position from, String commit) {
    Optional<String> before = arrival.map(SyncResult.Arrival::before).or(from::head);
    arrival = before.map(first -> new SyncResult.Arrival(first, commit));
  }

  private boolean fastForward(
      Merging.Position at, String commit, Set<String> changes, TreeStatus before)
      throws GitFailure {
    GitFailure failure;
    try {
      GitProcess.Answer answer = merging.fastForward(commit);
      if (answer.exitCode() == 0) {
        if (!git.line("rev-parse", "HEAD").equals(commit)) {
          throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
        }
        merging.forget();
        arrived(at, commit);
        changed.addAll(changes);
        end(changes.size());
        return true;
      }
      if (answer.errors().contains(NOT_AHEAD)) {
        merging.forget();
        return false;
      }
      failure = GitMessages.failure(answer);
    } catch (GitFailure e) {
      failure = e;
    }
    Set<String> touched = new TreeSet<>(changes);
    try {
      TreeStatus after = status();
      if (after.commit().equals(Optional.of(commit))) {
        // It is done, and what comes after it has failed: a hook, for example.
        merging.forget();
        arrived(at, commit);
      } else if (after.entries().equals(before.entries())) {
        // Git looks at every file before it changes one.
        touched.clear();
        merging.forget();
        if (failure.reason() == SyncFailure.LOCAL_CHANGES_IN_THE_WAY) {
          Set<String> inTheWay = paths(before.entries());
          inTheWay.retainAll(changes);
          blockingFiles = names(inTheWay);
        }
      } else {
        Set<TreeStatus.Entry> known = new HashSet<>(before.entries());
        touched.retainAll(
            paths(after.entries().stream().filter(entry -> !known.contains(entry)).toList()));
      }
    } catch (GitFailure e) {
      // The first failure is the one to tell; what the merge was to change may be changed.
    }
    changed.addAll(touched);
    throw failure;
  }

  /**
   * Runs something to its end, even when this thread is interrupted, which it is again then: a
   * merge that is stopped while git writes a file leaves half of it. The limit of git holds.
   */
  private static <T> T withoutInterruption(Callable<T> work) throws GitFailure {
    FutureTask<T> task = new FutureTask<>(work);
    Thread.ofPlatform().daemon().name("orgami-merge").start(task);
    boolean interrupted = false;
    try {
      while (true) {
        try {
          return task.get();
        } catch (InterruptedException e) {
          interrupted = true;
        } catch (ExecutionException e) {
          switch (e.getCause()) {
            case GitFailure failure -> throw failure;
            case RuntimeException defect -> throw defect;
            case Error defect -> throw defect;
            default -> throw new IllegalStateException(e.getCause());
          }
        }
      }
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  // Add and commit

  private void addAndCommit(TreeStatus status, Optional<String> subject) throws GitFailure {
    begin(SyncStep.ADD);
    Set<String> toCommit = workspacePaths(status.entries());
    leftAlone =
        (int)
            status.entries().stream()
                .map(TreeStatus.Entry::path)
                .distinct()
                .filter(path -> !toCommit.contains(path))
                .count();
    // Git knows no name for a file whose removal is already in the index.
    Set<String> toAdd =
        workspacePaths(
            status.entries().stream()
                .filter(entry -> entry.kind() == TreeStatus.Kind.UNSTAGED)
                .toList());
    if (!toAdd.isEmpty()) {
      GitCalls.succeeded(git.ask(withPaths("add"), literally(toAdd)));
    }
    end(toAdd.size());
    begin(SyncStep.COMMIT);
    if (subject.isPresent()) {
      mark(toCommit, subject.get());
      steps.put(step, new StepResult.Done(step, toCommit.size()));
      return;
    }
    end(!toCommit.isEmpty() && commit(toCommit) ? toCommit.size() : 0);
  }

  /** Commits these files, or none, with the words of the user, and says that it is a mark. */
  private void mark(Set<String> paths, String subject) throws GitFailure {
    // Without a path git makes an empty commit, whatever else is in the index. The settings of the
    // user could have git drop words that begin as a comment, and the trailer would take their
    // place.
    List<String> command =
        List.of(
            "commit",
            "--quiet",
            "--only",
            "--allow-empty",
            "--cleanup=whitespace",
            "-m",
            subject,
            "-m",
            Commit.MARK);
    GitProcess.Answer answer =
        paths.isEmpty()
            ? git.ask(command, List.of())
            : git.ask(withPaths(command.toArray(String[]::new)), literally(paths));
    if (answer.exitCode() != 0) {
      throw refusal(answer);
    }
  }

  /** Commits these files and nothing else that the user may have put in the index. */
  private boolean commit(Set<String> paths) throws GitFailure {
    GitProcess.Answer answer =
        git.ask(
            withPaths(
                "commit",
                "--quiet",
                "--only",
                "-m",
                request.commitMessage().of(paths.stream().map(repository::resolve).toList())),
            literally(paths));
    if (answer.exitCode() == 0) {
      return true;
    }
    // Only line ends or times differed, which `git add` has settled.
    if (answer.exitCode() == 1 && workspacePaths(status().entries()).isEmpty()) {
      return false;
    }
    throw refusal(answer);
  }

  private static GitFailure refusal(GitProcess.Answer answer) {
    GitFailure failure = GitMessages.failure(answer);
    // A hook may have shown what is in the files: nothing of the output is kept.
    return new GitFailure(
        failure.reason() == SyncFailure.GIT_FAILED ? SyncFailure.COMMIT_REFUSED : failure.reason(),
        failure.exitCode(),
        List.of());
  }

  /** The paths come through the standard input: there may be more than a command line can hold. */
  private static List<String> withPaths(String... command) {
    return Stream.concat(
            Stream.of(command), Stream.of("--pathspec-from-file=-", "--pathspec-file-nul"))
        .toList();
  }

  /**
   * A name with a star stands for itself only. Said for each path, because the option of git for
   * all of them would also hold for the commands of the hooks.
   */
  private static List<String> literally(Set<String> paths) {
    return paths.stream().map(path -> ":(literal)" + path).toList();
  }

  private Set<String> workspacePaths(List<TreeStatus.Entry> entries) {
    Set<String> paths = new TreeSet<>();
    for (TreeStatus.Entry entry : entries) {
      // With a slash at its end it is another repository in this one, not a file.
      if (!entry.path().endsWith("/") && files.inWorkspace(entry.path()).isPresent()) {
        paths.add(entry.path());
      }
    }
    return paths;
  }

  // Push

  /** Returns the failure if the remote has commits that are not here. */
  private Optional<GitFailure> push() throws GitFailure {
    begin(SyncStep.PUSH);
    if (status().ahead().orElse(1) == 0) {
      end(0);
      return Optional.empty();
    }
    GitProcess.Answer answer = git.askRemote("push", "--porcelain");
    // A line for each reference: a flag, a tab, the names, a tab and a summary.
    List<String> references =
        answer
            .output()
            .lines()
            .filter(line -> line.length() > 1 && line.charAt(1) == '\t')
            .toList();
    if (answer.exitCode() != 0) {
      GitFailure failure =
          rejection(references, answer).orElseGet(() -> GitMessages.failure(answer));
      if (failure.reason() == SyncFailure.PUSH_REJECTED) {
        return Optional.of(failure);
      }
      throw failure;
    }
    end((int) references.stream().filter(line -> line.charAt(0) != '=').count());
    return Optional.empty();
  }

  private static Optional<GitFailure> rejection(List<String> references, GitProcess.Answer answer) {
    List<String> refused = references.stream().filter(line -> line.charAt(0) == '!').toList();
    SyncFailure reason;
    if (refused.stream().anyMatch(line -> line.contains("[remote rejected]"))) {
      reason = SyncFailure.PUSH_REFUSED_BY_REMOTE;
    } else if (refused.stream().anyMatch(line -> line.contains("[rejected]"))) {
      reason = SyncFailure.PUSH_REJECTED;
    } else {
      return Optional.empty();
    }
    return Optional.of(
        new GitFailure(
            reason,
            OptionalInt.of(answer.exitCode()),
            refused.stream().map(GitMessages::clean).toList()));
  }

  // What git says

  private TreeStatus status() throws GitFailure {
    return TreeStatus.parse(
        git.local(
                "--no-optional-locks",
                "status",
                "--porcelain=v2",
                "--branch",
                "-z",
                "--untracked-files=all",
                "--ignore-submodules=all",
                "--no-renames")
            .fields());
  }

  private void refuseConflict(TreeStatus status) throws GitFailure {
    conflictedFiles = names(paths(status.unmerged()));
    if (!conflictedFiles.isEmpty()) {
      throw new GitFailure(SyncFailure.CONFLICT, OptionalInt.empty(), List.of());
    }
  }

  private static Set<String> paths(List<TreeStatus.Entry> entries) {
    return entries.stream()
        .map(TreeStatus.Entry::path)
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private List<Path> names(Set<String> paths) {
    return paths.stream().map(files::name).sorted().toList();
  }
}
