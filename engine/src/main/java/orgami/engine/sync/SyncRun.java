package orgami.engine.sync;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.store.GitIndexLock;
import orgami.store.Log;
import orgami.store.LogValue;

/** One synchronisation; see {@link GitSync} for what it promises. */
final class SyncRun {
  private static final Log LOG = Log.of(GitSync.class);

  /** What git leaves in its directory while an operation is not concluded. */
  private static final List<String> UNFINISHED =
      List.of("MERGE_HEAD", "CHERRY_PICK_HEAD", "REVERT_HEAD", "rebase-merge", "rebase-apply");

  private final GitProcess git;
  private final GitSync.Limits limits;
  private final SyncRequest request;
  private final Path repository;
  private final SyncListener listener;
  private final boolean endsByForce;
  private final WorkspaceFiles files;

  private final List<StepResult> steps = new ArrayList<>();
  private SyncStep step = SyncStep.STATUS;
  private Path gitDirectory;
  private List<Path> changedFiles = List.of();
  private int otherChangedFiles;
  private List<Path> conflictedFiles = List.of();
  private int leftAlone;

  SyncRun(
      GitProcess git,
      GitSync.Limits limits,
      SyncRequest request,
      Path repository,
      SyncListener listener,
      boolean endsByForce) {
    this.git = git;
    this.limits = limits;
    this.request = request;
    this.repository = repository;
    this.listener = listener;
    this.endsByForce = endsByForce;
    this.files = new WorkspaceFiles(request.repository(), repository, request.workspace());
  }

  SyncResult run() {
    try {
      begin(SyncStep.STATUS);
      TreeStatus status = inspect();
      if (request.pull()) {
        begin(SyncStep.PULL);
        status = pull(status);
      }
      boolean committed = addAndCommit(status);
      if (request.push()) {
        begin(SyncStep.PUSH);
        push(committed || status.ahead().orElse(1) > 0);
      }
    } catch (GitFailure failure) {
      steps.add(
          new StepResult.Failed(step, failure.reason(), failure.exitCode(), failure.messages()));
      LOG.info(
          "synchronisation stopped at {0}: {1}",
          LogValue.code(step), LogValue.code(failure.reason()));
      if (failure.reason() == SyncFailure.INTERRUPTED) {
        Thread.currentThread().interrupt();
      }
    }
    return new SyncResult(
        steps,
        changedFiles,
        otherChangedFiles,
        conflictedFiles,
        leftAlone,
        git.removal(),
        !request.pull() || !request.push());
  }

  private void begin(SyncStep next) {
    step = next;
    listener.stepBegan(next);
  }

  private void end(int count) {
    steps.add(count > 0 ? new StepResult.Done(step, count) : new StepResult.NothingToDo(step));
  }

  // Status

  /** Refuses what the next steps could make worse, or fail at half way. */
  private TreeStatus inspect() throws GitFailure {
    List<String> places =
        local("rev-parse", "--show-toplevel", "--absolute-git-dir").output().lines().toList();
    if (places.size() != 2) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    gitDirectory = Path.of(places.get(1));
    if (endsByForce) {
      git.removes(new GitIndexLock(gitDirectory, request.dryRun()));
    }
    if (!isRepository(Path.of(places.get(0)))) {
      throw new GitFailure(SyncFailure.INSIDE_ANOTHER_REPOSITORY);
    }
    if (files.isEmpty()) {
      throw new GitFailure(SyncFailure.OUTSIDE_WORKSPACE);
    }
    TreeStatus status = status();
    refuseConflict(status, OptionalInt.empty());
    if (isUnfinished()) {
      throw new GitFailure(SyncFailure.UNFINISHED_OPERATION);
    }
    String branch = status.branch().orElseThrow(() -> new GitFailure(SyncFailure.NO_BRANCH));
    if (!status.hasUpstream()) {
      boolean remote = !local("remote").output().isBlank();
      throw new GitFailure(remote ? SyncFailure.NO_UPSTREAM : SyncFailure.NO_REMOTE);
    }
    if (isPushForced(branch)) {
      throw new GitFailure(SyncFailure.FORCED_PUSH_CONFIGURED);
    }
    end(workspacePaths(status.entries()).size());
    return status;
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
    GitProcess.Answer answer =
        run(limits.local(), List.of("config", "-z", "--get-regexp", PushSettings.NAMES));
    // 1: there is no such setting.
    if (answer.exitCode() > 1) {
      throw GitMessages.failure(answer);
    }
    return new PushSettings(answer.fields()).isForced(branch);
  }

  // Pull

  private TreeStatus pull(TreeStatus before) throws GitFailure {
    GitFailure failure = null;
    try {
      checked(limits.network(), List.of("pull"));
    } catch (GitFailure e) {
      failure = e;
    }
    TreeStatus after;
    try {
      // Also after a failure: a conflict, or an interrupted pull, has changed files.
      after = status();
      Set<String> changed = changes(before, after);
      changedFiles =
          changed.stream().map(files::inWorkspace).flatMap(Optional::stream).sorted().toList();
      otherChangedFiles = changed.size() - changedFiles.size();
    } catch (GitFailure e) {
      throw failure == null ? e : failure;
    }
    // The exit code does not tell: git reports success when it could not put back what
    // `merge.autoStash` or `rebase.autoStash` had set aside.
    refuseConflict(after, failure == null ? OptionalInt.empty() : failure.exitCode());
    if (isUnfinished()) {
      throw failure == null
          ? new GitFailure(SyncFailure.UNFINISHED_OPERATION)
          : new GitFailure(
              SyncFailure.UNFINISHED_OPERATION, failure.exitCode(), failure.messages());
    }
    if (failure != null) {
      throw failure;
    }
    end(changedFiles.size() + otherChangedFiles);
    return after;
  }

  /**
   * The files whose content the pull can have changed: those that differ between the two commits,
   * and those of which git does not say the same as before.
   */
  private Set<String> changes(TreeStatus before, TreeStatus after) throws GitFailure {
    Set<String> changed = new TreeSet<>();
    if (after.commit().isPresent() && !after.commit().equals(before.commit())) {
      String commit = after.commit().get();
      List<String> command =
          before.commit().isPresent()
              ? List.of(
                  "diff-tree",
                  "-r",
                  "-z",
                  "--name-only",
                  "--no-renames",
                  before.commit().get(),
                  commit)
              : List.of("ls-tree", "-r", "-z", "--name-only", commit);
      changed.addAll(checked(limits.local(), command).fields());
    }
    Set<TreeStatus.Entry> known = new HashSet<>(before.entries());
    after.entries().stream()
        .filter(entry -> !known.contains(entry))
        .map(TreeStatus.Entry::path)
        .forEach(changed::add);
    return changed;
  }

  // Add and commit

  /** Tells whether there is a new commit. */
  private boolean addAndCommit(TreeStatus status) throws GitFailure {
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
      expectSuccess(run(limits.local(), withPaths("add"), literally(toAdd)));
    }
    end(toAdd.size());
    begin(SyncStep.COMMIT);
    boolean committed = !toCommit.isEmpty() && commit(toCommit);
    end(committed ? toCommit.size() : 0);
    return committed;
  }

  /** Commits these files and nothing else that the user may have put in the index. */
  private boolean commit(Set<String> paths) throws GitFailure {
    GitProcess.Answer answer =
        run(
            limits.local(),
            withPaths(
                "commit", "--quiet", "--only", "-m", request.commitMessage().of(paths.size())),
            literally(paths));
    if (answer.exitCode() == 0) {
      return true;
    }
    // Only line ends or times differed, which `git add` has settled.
    if (answer.exitCode() == 1 && workspacePaths(status().entries()).isEmpty()) {
      return false;
    }
    GitFailure failure = GitMessages.failure(answer);
    // A hook may have shown what is in the files: nothing of the output is kept.
    throw new GitFailure(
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
      if (files.inWorkspace(entry.path()).isPresent()) {
        paths.add(entry.path());
      }
    }
    return paths;
  }

  // Push

  private void push(boolean wanted) throws GitFailure {
    if (!wanted) {
      end(0);
      return;
    }
    GitProcess.Answer answer = run(limits.network(), List.of("push", "--porcelain"));
    // A line for each reference: a flag, a tab, the names, a tab and a summary.
    List<String> references =
        answer
            .output()
            .lines()
            .filter(line -> line.length() > 1 && line.charAt(1) == '\t')
            .toList();
    if (answer.exitCode() != 0) {
      throw rejection(references, answer).orElseGet(() -> GitMessages.failure(answer));
    }
    end((int) references.stream().filter(line -> line.charAt(0) != '=').count());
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

  // Commands

  private TreeStatus status() throws GitFailure {
    return TreeStatus.parse(
        local(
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

  private void refuseConflict(TreeStatus status, OptionalInt exitCode) throws GitFailure {
    conflictedFiles =
        status.unmerged().stream().map(entry -> files.name(entry.path())).sorted().toList();
    if (!conflictedFiles.isEmpty()) {
      throw new GitFailure(SyncFailure.CONFLICT, exitCode, List.of());
    }
  }

  private GitProcess.Answer run(Duration limit, List<String> arguments) throws GitFailure {
    return run(limit, arguments, List.of());
  }

  private GitProcess.Answer run(Duration limit, List<String> arguments, List<String> input)
      throws GitFailure {
    try {
      return git.run(limit, arguments, input);
    } catch (GitException e) {
      throw new GitFailure(e);
    }
  }

  private GitProcess.Answer local(String... arguments) throws GitFailure {
    return checked(limits.local(), List.of(arguments));
  }

  private GitProcess.Answer checked(Duration limit, List<String> arguments) throws GitFailure {
    return expectSuccess(run(limit, arguments));
  }

  private static GitProcess.Answer expectSuccess(GitProcess.Answer answer) throws GitFailure {
    if (answer.exitCode() != 0) {
      throw GitMessages.failure(answer);
    }
    return answer;
  }
}
