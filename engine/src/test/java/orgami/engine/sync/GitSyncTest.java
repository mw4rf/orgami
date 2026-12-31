package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.git.ProcessStarter;
import orgami.engine.index.WrittenPath;
import orgami.store.GitIndexLock;
import orgami.store.WorkspaceSettings;

/** The synchronisation with the real git, on repositories of the test. */
class GitSyncTest {
  private static final String MESSAGE = "update --all # 'é'";

  private static final String LOCK = ".git/index.lock";

  private static final boolean WITH_STARS = orgami.engine.Files.canBeNamed("*");

  /** For git, a pattern. Windows has no name with a star. */
  private static final String BRACKETS = WITH_STARS ? "notes/a [b] *.org" : "notes/a [b].org";

  /** For git, a pattern that a file outside the workspace matches. */
  private static final String STAR = WITH_STARS ? "*.org" : "[p]rivate/secret.org";

  private Repositories repositories;
  private Path here;
  private Path there;

  @BeforeEach
  void create(@TempDir Path temporary) throws IOException {
    repositories = new Repositories(temporary);
    here = repositories.here;
    there = repositories.there;
  }

  @Test
  void commitsAndPushesTheFilesOfTheWorkspace() throws IOException {
    Repositories.write(here, "agenda.org", "* Changed\n");
    Repositories.write(here, BRACKETS, "* New\n");
    Repositories.write(here, "agenda.org_archive", "* Old\n");
    String configuration = Repositories.read(here, ".git/config");

    SyncResult result = sync();

    assertEquals(
        List.of(
            new StepResult.Done(SyncStep.STATUS, 3),
            new StepResult.NothingToDo(SyncStep.PULL),
            new StepResult.Done(SyncStep.ADD, 3),
            new StepResult.Done(SyncStep.COMMIT, 3),
            new StepResult.Done(SyncStep.PUSH, 1)),
        result.steps());
    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(MESSAGE, repositories.git(here, "log", "-1", "--format=%B"));
    assertEquals("", repositories.git(here, "status", "--porcelain"));
    assertEquals(configuration, Repositories.read(here, ".git/config"));
    repositories.git(there, "pull", "--quiet");
    assertEquals("* Changed\n", Repositories.read(there, "agenda.org"));
    assertEquals("* New\n", Repositories.read(there, BRACKETS));
    assertEquals("* Old\n", Repositories.read(there, "agenda.org_archive"));
  }

  @Test
  void hasNothingToDoWhenBothSidesAreTheSame() throws IOException {
    String before = head(here);

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.NOTHING_TO_DO, result.outcome());
    assertEquals(
        List.of(
            new StepResult.NothingToDo(SyncStep.STATUS),
            new StepResult.NothingToDo(SyncStep.PULL),
            new StepResult.NothingToDo(SyncStep.ADD),
            new StepResult.NothingToDo(SyncStep.COMMIT),
            new StepResult.NothingToDo(SyncStep.PUSH)),
        result.steps());
    assertEquals(before, head(here));
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("commit")));
  }

  @Test
  void pushesACommitMadeByHand() throws IOException {
    repositories.commitHere("agenda.org", "* Mine\n");

    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());

    assertEquals(head(here), head(repositories.remote));
  }

  @Test
  void fastForwardsAndNamesTheFilesThatChanged() throws IOException {
    repositories.pushFromThere("agenda.org", "* Theirs\n");
    repositories.pushFromThere("notes/new.org", "* New\n");
    repositories.pushFromThere("readme.txt", "two\n");
    Repositories.write(here, "mine.org", "* Mine\n");

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(
        List.of(here.resolve("agenda.org"), here.resolve("notes/new.org")), result.changedFiles());
    assertEquals(1, result.otherChangedFiles());
    assertEquals("* Theirs\n", Repositories.read(here, "agenda.org"));
    assertEquals(head(here), head(repositories.remote));
  }

  @Test
  void namesTheFilesThatThePullRemoved() throws IOException {
    repositories.git(there, "rm", "--quiet", "agenda.org");
    repositories.git(there, "commit", "--quiet", "-m", "remove");
    repositories.git(there, "push", "--quiet");

    assertEquals(List.of(here.resolve("agenda.org")), sync().changedFiles());
  }

  @Test
  void mergesWhenGitIsToldTo() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    repositories.git(here, "config", "pull.rebase", "false");

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(List.of(here.resolve("theirs.org")), result.changedFiles());
    assertEquals("1", repositories.git(here, "rev-list", "--count", "--merges", "HEAD"));
    assertEquals(head(here), head(repositories.remote));
  }

  @Test
  void doesNotChooseHowToJoinTwoHistories() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    repositories.commitHere("mine.org", "* Mine\n");
    String before = head(here);

    assertFailure(sync(), SyncStep.PULL, SyncFailure.DIVERGED);

    assertEquals(before, head(here));
  }

  @Test
  void stopsAtAConflictAndLeavesItToTheUser() throws IOException {
    repositories.pushFromThere("agenda.org", "* Theirs\n");
    repositories.commitHere("agenda.org", "* Mine\n");
    repositories.git(here, "config", "pull.rebase", "false");
    Repositories.write(here, "other.org", "* Not committed\n");
    String before = head(here);
    String remote = head(repositories.remote);

    SyncResult result = sync();

    assertFailure(result, SyncStep.PULL, SyncFailure.CONFLICT);
    assertEquals(OptionalInt.of(1), result.failure().orElseThrow().exitCode());
    assertEquals(List.of(here.resolve("agenda.org")), result.conflictedFiles());
    assertEquals(List.of(here.resolve("agenda.org")), result.changedFiles());
    assertEquals(before, head(here));
    assertEquals(remote, head(repositories.remote));
    String marked = Repositories.read(here, "agenda.org");
    assertTrue(marked.contains("<<<<<<<"));

    // It stays as it is until the user has concluded the merge.
    assertFailure(sync(), SyncStep.STATUS, SyncFailure.CONFLICT);
    assertEquals(marked, Repositories.read(here, "agenda.org"));
    Repositories.write(here, "agenda.org", "* Both\n");
    repositories.git(here, "add", "agenda.org");
    assertFailure(sync(), SyncStep.STATUS, SyncFailure.UNFINISHED_OPERATION);
    repositories.git(here, "commit", "--quiet", "-m", "merge");
    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());
  }

  @Test
  void stopsAtAConflictOfARebase() throws IOException {
    repositories.pushFromThere("agenda.org", "* Theirs\n");
    repositories.commitHere("agenda.org", "* Mine\n");
    repositories.git(here, "config", "pull.rebase", "true");

    SyncResult result = sync();

    assertFailure(result, SyncStep.PULL, SyncFailure.CONFLICT);
    assertEquals(List.of(here.resolve("agenda.org")), result.changedFiles());
  }

  /** Git reports success here, with its marks in the file: they must never be committed. */
  @Test
  void stopsWhenGitCannotPutBackWhatItSetAside() throws IOException {
    repositories.pushFromThere("agenda.org", "* Theirs\n");
    Repositories.write(here, "agenda.org", "* Mine\n");
    repositories.git(here, "config", "pull.rebase", "true");
    repositories.git(here, "config", "rebase.autoStash", "true");

    SyncResult result = sync();

    assertFailure(result, SyncStep.PULL, SyncFailure.CONFLICT);
    assertEquals(head(repositories.remote), head(here));
  }

  @Test
  void doesNotPullOverChangesThatAreNotCommitted() throws IOException {
    repositories.pushFromThere("agenda.org", "* Theirs\n");
    Repositories.write(here, "agenda.org", "* Mine\n");

    SyncResult result = sync();

    assertFailure(result, SyncStep.PULL, SyncFailure.LOCAL_CHANGES_IN_THE_WAY);
    assertEquals("* Mine\n", Repositories.read(here, "agenda.org"));
    assertEquals(List.of(), result.changedFiles());
  }

  @Test
  void leavesEveryOtherChangeAlone() throws IOException {
    Repositories.write(here, "agenda.org", "* Mine\n");
    Repositories.write(here, STAR, "* Star\n");
    Repositories.write(here, "readme.txt", "staged\n");
    repositories.git(here, "add", "readme.txt");
    Repositories.write(here, "untracked.txt", "x\n");
    Repositories.write(here, "private/secret.org", "* Excluded\n");
    Repositories.write(here, ".hidden/a.org", "* Excluded\n");
    Repositories.write(here, "ignored.org", "* Ignored\n");
    Repositories.write(here, ".git/info/exclude", "ignored.org\n");

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(4, result.leftAlone());
    assertEquals(
        STAR + "\nagenda.org", repositories.git(here, "show", "--format=", "--name-only", "HEAD"));
    assertEquals("readme.txt", repositories.git(here, "diff", "--cached", "--name-only"));
  }

  /** On Windows the lock of Emacs is a regular file, with the ending of an Org file. */
  @Test
  void leavesALockOfEmacsAloneWithoutAnyPattern() throws IOException {
    Repositories.write(here, "agenda.org", "* Mine\n");
    Repositories.write(here, ".#agenda.org", "ann@elsewhere.7:1");
    WorkspaceSettings everything =
        new WorkspaceSettings(List.of(here), List.of("**/*.org"), List.of(), List.of(), 1 << 20);

    SyncResult result =
        new GitSync(repositories::start, GitSync.Limits.DEFAULT)
            .run(
                new SyncRequest(here, true, true, message(MESSAGE), everything, false),
                SyncListener.NONE);

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(1, result.leftAlone());
    assertEquals("agenda.org", repositories.git(here, "show", "--format=", "--name-only", "HEAD"));
  }

  @Test
  void commitsRemovalsStagedOrNot() throws IOException {
    repositories.commitHere("second.org", "* Second\n");
    repositories.git(here, "push", "--quiet");
    repositories.git(here, "rm", "--quiet", "agenda.org");
    Files.delete(here.resolve("second.org"));

    SyncResult result = sync();

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertTrue(result.steps().contains(new StepResult.Done(SyncStep.ADD, 1)));
    assertTrue(result.steps().contains(new StepResult.Done(SyncStep.COMMIT, 2)));
    assertEquals("readme.txt", repositories.git(here, "ls-tree", "--name-only", "HEAD"));
  }

  @Test
  void namesFilesAsTheWorkspaceDoesThroughALink() throws IOException {
    Path link = Files.createSymbolicLink(repositories.directory.resolve("link"), here);
    repositories.pushFromThere("agenda.org", "* Theirs\n");
    Repositories.write(here, "mine.org", "* Mine\n");

    SyncResult result = run(link, link, SyncListener.NONE);

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(List.of(link.resolve("agenda.org")), result.changedFiles());
    assertTrue(result.steps().contains(new StepResult.Done(SyncStep.COMMIT, 1)));
  }

  @Test
  void commitsOnlyBelowTheRootsOfTheWorkspace() throws IOException {
    Repositories.write(here, "org/in.org", "* In\n");
    Repositories.write(here, "out.org", "* Out\n");

    SyncResult result = run(here, here.resolve("org"), SyncListener.NONE);

    assertEquals(1, result.leftAlone());
    assertEquals("?? out.org", repositories.git(here, "status", "--porcelain"));
  }

  @Test
  void saysThatGitIsMissing() {
    GitSync sync =
        new GitSync(
            description -> {
              throw new IOException("error=2, No such file or directory");
            },
            GitSync.Limits.DEFAULT);

    assertFailure(
        sync.run(request(here, here), SyncListener.NONE),
        SyncStep.STATUS,
        SyncFailure.GIT_NOT_FOUND);
  }

  @Test
  void refusesADirectoryThatIsNotTheRepository() throws IOException {
    Path directory = repositories.directory;
    Path plain = Files.createDirectory(directory.resolve("plain"));
    Path inside = Files.createDirectory(here.resolve("inside"));
    Path missing = directory.resolve("missing");

    assertFailure(sync(plain), SyncStep.STATUS, SyncFailure.NOT_A_REPOSITORY);
    assertFailure(sync(repositories.remote), SyncStep.STATUS, SyncFailure.NOT_A_REPOSITORY);
    assertFailure(sync(inside), SyncStep.STATUS, SyncFailure.INSIDE_ANOTHER_REPOSITORY);
    assertFailure(sync(missing), SyncStep.STATUS, SyncFailure.NO_DIRECTORY);
    assertFailure(
        run(here, plain, SyncListener.NONE), SyncStep.STATUS, SyncFailure.OUTSIDE_WORKSPACE);
  }

  @Test
  void refusesABranchWithoutCounterpart() throws IOException {
    repositories.git(here, "checkout", "--quiet", "-b", "topic");
    assertFailure(sync(), SyncStep.STATUS, SyncFailure.NO_UPSTREAM);
    repositories.git(here, "remote", "remove", "origin");
    assertFailure(sync(), SyncStep.STATUS, SyncFailure.NO_REMOTE);
    repositories.git(here, "checkout", "--quiet", "--detach");
    assertFailure(sync(), SyncStep.STATUS, SyncFailure.NO_BRANCH);
  }

  @Test
  void refusesAPushThatTheConfigurationForces() throws IOException {
    repositories.git(here, "config", "remote.origin.push", "+refs/heads/*:refs/heads/*");

    assertFailure(sync(), SyncStep.STATUS, SyncFailure.FORCED_PUSH_CONFIGURED);
  }

  @Test
  void saysThatTheRemoteCannotBeReached() throws IOException {
    repositories.git(here, "remote", "set-url", "origin", repositories.directory + "/gone.git");

    SyncResult result = sync();

    assertFailure(result, SyncStep.PULL, SyncFailure.REMOTE_UNREACHABLE);
    assertFalse(result.failure().orElseThrow().messages().isEmpty());
  }

  /** The server asks for a password, and there is no terminal to type it in. */
  @Test
  void doesNotWaitForAPassword() throws IOException {
    try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      Thread.ofPlatform().daemon().start(() -> askForPassword(server));
      // No helper of the machine is asked.
      repositories.git(here, "config", "credential.helper", "");
      repositories.git(
          here, "remote", "set-url", "origin", "http://127.0.0.1:" + server.getLocalPort() + "/x");

      assertFailure(sync(), SyncStep.PULL, SyncFailure.AUTHENTICATION);
    }
  }

  private static void askForPassword(ServerSocket server) {
    while (true) {
      try (Socket socket = server.accept()) {
        byte[] request = new byte[8192];
        if (socket.getInputStream().read(request) > 0) {
          socket
              .getOutputStream()
              .write(
                  ("HTTP/1.1 401 Unauthorized\r\nWWW-Authenticate: Basic realm=\"x\"\r\n"
                          + "Content-Length: 0\r\nConnection: close\r\n\r\n")
                      .getBytes(StandardCharsets.US_ASCII));
        }
      } catch (IOException e) {
        return;
      }
    }
  }

  @Test
  void saysThatSshRefusesTheUser() throws IOException {
    repositories.git(here, "remote", "set-url", "origin", "ssh://git@example.invalid/x");
    Path ssh = repositories.directory.resolve("ssh.sh");
    Files.writeString(
        ssh, "echo 'git@example.invalid: Permission denied (publickey).' >&2\nexit 255\n");
    // In a file, since Windows passes no quotes in an argument.
    repositories.git(here, "config", "core.sshCommand", "sh '" + WrittenPath.of(ssh) + "'");

    assertFailure(sync(), SyncStep.PULL, SyncFailure.AUTHENTICATION);
  }

  @Test
  void saysThatSomebodyPushedInBetween() throws IOException {
    Repositories.write(here, "agenda.org", "* Mine\n");

    SyncResult result =
        run(
            here,
            here,
            new SyncListener() {
              @Override
              public void stepBegan(SyncStep step) {
                if (step == SyncStep.PUSH) {
                  try {
                    repositories.pushFromThere("theirs.org", "* Theirs\n");
                  } catch (IOException e) {
                    throw new AssertionError(e);
                  }
                }
              }
            });

    assertFailure(result, SyncStep.PUSH, SyncFailure.PUSH_REJECTED);
    assertEquals(head(there), head(repositories.remote));
  }

  @Test
  void saysThatTheRemoteRefusesThePush() throws IOException {
    repositories.hook(repositories.remote, "pre-receive", "echo SECRET >&2; exit 1");
    Repositories.write(here, "agenda.org", "* Mine\n");

    SyncResult result = sync();

    assertFailure(result, SyncStep.PUSH, SyncFailure.PUSH_REFUSED_BY_REMOTE);
    assertFalse(result.toString().contains("SECRET"));
  }

  @Test
  void keepsNothingOfWhatAHookShows() throws IOException {
    repositories.hook(here.resolve(".git"), "pre-commit", "echo 'fatal: SECRET' >&2; exit 1");
    Repositories.write(here, "agenda.org", "* SECRET\n");

    SyncResult result = sync();

    assertFailure(result, SyncStep.COMMIT, SyncFailure.COMMIT_REFUSED);
    assertFalse(result.toString().contains("SECRET"));
  }

  @Test
  void saysThatGitDoesNotKnowTheUser() throws IOException {
    repositories.git(here, "config", "--unset", "user.name");
    repositories.git(here, "config", "--unset", "user.email");
    repositories.git(here, "config", "user.useConfigOnly", "true");
    Repositories.write(here, "agenda.org", "* Mine\n");

    assertFailure(sync(), SyncStep.COMMIT, SyncFailure.IDENTITY_MISSING);
  }

  @Test
  void saysThatAnotherGitHoldsTheLock() throws IOException {
    Repositories.write(here, "agenda.org", "* Mine\n");
    Files.createFile(here.resolve(".git/index.lock"));

    SyncFailure reason = sync().failure().orElseThrow().reason();

    assertEquals(SyncFailure.LOCKED, reason);
    assertTrue(Files.exists(here.resolve(".git/index.lock")));
  }

  @Test
  void endsGitWhenItTakesTooLong() throws IOException {
    repositories.hook(here.resolve(".git"), "pre-commit", "sleep 60");
    Repositories.write(here, "agenda.org", "* Mine\n");
    GitSync sync =
        new GitSync(
            repositories::start, new GitSync.Limits(Duration.ofSeconds(3), Duration.ofSeconds(30)));
    long start = System.nanoTime();

    SyncResult result = sync.run(request(here, here), SyncListener.NONE);

    assertFailure(result, SyncStep.COMMIT, SyncFailure.TIMEOUT);
    assertTrue(System.nanoTime() - start < Duration.ofSeconds(40).toNanos());
    // Windows can only end a process by force: git leaves its lock, and orgami removes it.
    assertFalse(Files.exists(here.resolve(LOCK)));
    assertTrue(result.lock().stream().allMatch(GitIndexLock.Removal.REMOVED::equals));
  }

  @ParameterizedTest
  @ValueSource(strings = {"add", "commit"})
  void removesTheLockThatItsOwnEndedGitLeaves(String command) throws IOException {
    SyncResult result =
        endedByForce(command, ": > .git/index.lock", false, UnaryOperator.identity());

    assertFailure(
        result, command.equals("add") ? SyncStep.ADD : SyncStep.COMMIT, SyncFailure.TIMEOUT);
    assertEquals(Optional.of(GitIndexLock.Removal.REMOVED), result.lock());
    assertFalse(Files.exists(here.resolve(LOCK)));
    assertEquals(SyncResult.Outcome.SYNCHRONISED, sync().outcome());
  }

  @Test
  void leavesTheLockThatWasThereBefore() throws IOException {
    Files.createFile(here.resolve(LOCK));

    SyncResult result = endedByForce("add", ":", false, UnaryOperator.identity());

    assertFailure(result, SyncStep.ADD, SyncFailure.TIMEOUT);
    assertLeft(result, Optional.empty());
  }

  @ParameterizedTest
  @ValueSource(strings = {"pull", "push"})
  void leavesTheLockOfAnotherCommand(String command) throws IOException {
    SyncResult result =
        endedByForce(command, ": > .git/index.lock", false, UnaryOperator.identity());

    assertFailure(
        result, command.equals("pull") ? SyncStep.PULL : SyncStep.PUSH, SyncFailure.TIMEOUT);
    assertLeft(result, Optional.empty());
  }

  @Test
  void leavesTheLockInADryRun() throws IOException {
    SyncResult result = endedByForce("add", ": > .git/index.lock", true, UnaryOperator.identity());

    assertLeft(result, Optional.of(GitIndexLock.Removal.DRY_RUN));
  }

  @Test
  void leavesALockThatAnotherGitHasTaken() throws IOException {
    SyncResult result =
        endedByForce(
            "add",
            ": > .git/index.lock",
            false,
            process -> new Followed(process, () -> Files.writeString(here.resolve(LOCK), "x")));

    assertLeft(result, Optional.of(GitIndexLock.Removal.CHANGED));
  }

  /** Git makes a file; a directory cannot be its own, and stands for whatever is not deleted. */
  @Test
  void saysThatTheLockCouldNotBeRemoved() throws IOException {
    SyncResult result =
        endedByForce("add", "mkdir .git/index.lock", false, UnaryOperator.identity());

    assertLeft(result, Optional.of(GitIndexLock.Removal.UNREADABLE));
  }

  /** On Windows a process has its exit code, for which a handle waits, before it is gone. */
  @Test
  void waitsForAGitThatOutlivesItsEndForAMoment() throws IOException {
    SyncResult result =
        endedByForce("add", ": > .git/index.lock", false, process -> new Lingering(process, 700));

    assertEquals(Optional.of(GitIndexLock.Removal.REMOVED), result.lock());
    assertFalse(Files.exists(here.resolve(LOCK)));
  }

  @Test
  void leavesTheLockOfAGitThatDoesNotEnd() throws IOException {
    long start = System.nanoTime();

    SyncResult result =
        endedByForce(
            "add", ": > .git/index.lock", false, process -> new Lingering(process, 3_600_000));

    assertLeft(result, Optional.of(GitIndexLock.Removal.PROCESS_ALIVE));
    // The limit of the command, twice the time to end, and what comes before.
    assertTrue(System.nanoTime() - start < Duration.ofSeconds(25).toNanos());
  }

  /** A hook, or the git that the first one is only the start of, may still write. */
  @Test
  void leavesTheLockWhileAProcessThatGitStartedLives() throws IOException {
    AtomicReference<Process> git = new AtomicReference<>();
    SyncResult result =
        endedByForce(
            "add",
            ": > .git/index.lock",
            false,
            process -> {
              git.set(process);
              return new Wrapped(process) {
                @Override
                public Stream<ProcessHandle> descendants() {
                  return Stream.concat(super.descendants(), Stream.of(new Undying()));
                }
              };
            });

    assertFalse(git.get().isAlive(), "git itself has ended");
    assertLeft(result, Optional.of(GitIndexLock.Removal.PROCESS_ALIVE));
  }

  /** The lock that is removed at last is the one seen after the end, or none. */
  @Test
  void leavesALockThatAnotherGitHasTakenWhileTheSystemRefused() throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    Path git = here.resolve(".git");
    Set<PosixFilePermission> usual = Files.getPosixFilePermissions(git);
    try {
      SyncResult result =
          endedByForce(
              "add",
              ": > .git/index.lock",
              false,
              process ->
                  new Followed(
                      process,
                      () -> {
                        Files.setPosixFilePermissions(
                            git, PosixFilePermissions.fromString("r-xr-xr-x"));
                        CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS)
                            .execute(() -> {
                              // The other lock is there before the directory allows a removal.
                              try {
                                Files.writeString(here.resolve(LOCK), "other");
                                Files.setPosixFilePermissions(git, usual);
                              } catch (IOException e) {
                                throw new UncheckedIOException(e);
                              }
                            });
                      }));

      assertLeft(result, Optional.of(GitIndexLock.Removal.CHANGED));
      assertEquals("other", Files.readString(here.resolve(LOCK)));
    } finally {
      Files.setPosixFilePermissions(git, usual);
    }
  }

  /** As on Windows while something still has the file open. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void triesAgainWhileTheSystemRefusesTheRemoval(boolean forAMoment) throws IOException {
    assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
    Path git = here.resolve(".git");
    Set<PosixFilePermission> usual = Files.getPosixFilePermissions(git);
    try {
      SyncResult result =
          endedByForce(
              "add",
              ": > .git/index.lock",
              false,
              process ->
                  new Followed(
                      process,
                      () -> {
                        Files.setPosixFilePermissions(
                            git, PosixFilePermissions.fromString("r-xr-xr-x"));
                        if (forAMoment) {
                          CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS)
                              .execute(() -> assertTrue(git.toFile().setWritable(true)));
                        }
                      }));

      if (forAMoment) {
        assertEquals(Optional.of(GitIndexLock.Removal.REMOVED), result.lock());
        assertFalse(Files.exists(here.resolve(LOCK)));
      } else {
        assertLeft(result, Optional.of(GitIndexLock.Removal.REFUSED));
      }
    } finally {
      Files.setPosixFilePermissions(git, usual);
    }
  }

  @Test
  void leavesTheLockWhereGitCanBeAskedToEnd() throws IOException {
    SyncResult result = ended("add", ": > .git/index.lock", false, UnaryOperator.identity(), false);

    assertFailure(result, SyncStep.ADD, SyncFailure.TIMEOUT);
    assertLeft(result, Optional.empty());
  }

  private void assertLeft(SyncResult result, Optional<GitIndexLock.Removal> said) {
    assertEquals(said, result.lock());
    assertTrue(Files.exists(here.resolve(LOCK)));
  }

  private SyncResult endedByForce(
      String command, String script, boolean dryRun, UnaryOperator<Process> seen)
      throws IOException {
    return ended(command, script, dryRun, seen, true);
  }

  /** Synchronises a change with a git that, for one command, runs a script and has no end. */
  private SyncResult ended(
      String command,
      String script,
      boolean dryRun,
      UnaryOperator<Process> seen,
      boolean endsByForce)
      throws IOException {
    Repositories.write(here, "agenda.org", "* Mine\n");
    Path endless = repositories.directory.resolve("endless.sh");
    Files.writeString(endless, script + "\nwhile :; do sleep 1; done\n");
    ProcessStarter starter =
        description -> {
          if (!description.command().contains(command)) {
            return repositories.start(description);
          }
          return seen.apply(description.command("sh", endless.toString()).start());
        };
    GitSync sync =
        new GitSync(
            starter, new GitSync.Limits(Duration.ofSeconds(3), Duration.ofSeconds(3)), endsByForce);
    return sync.run(
        new SyncRequest(here, true, true, message(MESSAGE), Repositories.workspace(here), dryRun),
        SyncListener.NONE);
  }

  /**
   * A process after whose end something happens as soon as it is asked for its state, which is
   * between the look at the lock and its removal.
   */
  private static final class Followed extends Wrapped {
    private interface Event {
      void happen() throws IOException;
    }

    private final Event event;

    Followed(Process process, Event event) {
      super(process);
      this.event = event;
    }

    @Override
    public boolean isAlive() {
      if (process.isAlive()) {
        return true;
      }
      try {
        event.happen();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      return false;
    }
  }

  /** A process that is there for some time after its handle says that it has ended. */
  private static final class Lingering extends Wrapped {
    private final long milliseconds;

    Lingering(Process process, long milliseconds) {
      super(process);
      this.milliseconds = milliseconds;
    }

    private long left() {
      Instant end = ended.get();
      return process.isAlive() || end == null
          ? milliseconds
          : milliseconds - Duration.between(end, Instant.now()).toMillis();
    }

    @Override
    public boolean isAlive() {
      return left() > 0;
    }

    @Override
    public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
      long end = System.nanoTime() + unit.toNanos(timeout);
      while (isAlive()) {
        if (System.nanoTime() >= end) {
          return false;
        }
        Thread.sleep(10);
      }
      return true;
    }
  }

  /** A process that nothing ends. */
  private static final class Undying implements ProcessHandle {
    @Override
    public long pid() {
      return Long.MAX_VALUE;
    }

    @Override
    public Optional<ProcessHandle> parent() {
      return Optional.empty();
    }

    @Override
    public Stream<ProcessHandle> children() {
      return Stream.empty();
    }

    @Override
    public Stream<ProcessHandle> descendants() {
      return Stream.empty();
    }

    @Override
    public Info info() {
      throw new UnsupportedOperationException();
    }

    @Override
    public CompletableFuture<ProcessHandle> onExit() {
      return new CompletableFuture<>();
    }

    @Override
    public boolean supportsNormalTermination() {
      return false;
    }

    @Override
    public boolean destroy() {
      return false;
    }

    @Override
    public boolean destroyForcibly() {
      return false;
    }

    @Override
    public boolean isAlive() {
      return true;
    }

    @Override
    public int compareTo(ProcessHandle other) {
      return Long.compare(pid(), other.pid());
    }

    @Override
    public boolean equals(Object other) {
      return this == other;
    }

    @Override
    public int hashCode() {
      return System.identityHashCode(this);
    }
  }

  private static class Wrapped extends Process {
    protected final Process process;
    protected final AtomicReference<Instant> ended = new AtomicReference<>();

    Wrapped(Process process) {
      this.process = process;
      process.toHandle().onExit().thenRun(() -> ended.set(Instant.now()));
    }

    @Override
    public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
      return process.waitFor(timeout, unit);
    }

    @Override
    public int waitFor() throws InterruptedException {
      return process.waitFor();
    }

    @Override
    public int exitValue() {
      return process.exitValue();
    }

    @Override
    public void destroy() {
      process.destroy();
    }

    @Override
    public ProcessHandle toHandle() {
      return process.toHandle();
    }

    @Override
    public OutputStream getOutputStream() {
      return process.getOutputStream();
    }

    @Override
    public InputStream getInputStream() {
      return process.getInputStream();
    }

    @Override
    public InputStream getErrorStream() {
      return process.getErrorStream();
    }
  }

  @Test
  void endsGitWhenTheThreadIsInterrupted() throws IOException {
    SyncResult result =
        run(
            here,
            here,
            new SyncListener() {
              @Override
              public void stepBegan(SyncStep step) {
                if (step == SyncStep.PULL) {
                  Thread.currentThread().interrupt();
                }
              }
            });

    assertTrue(Thread.interrupted());
    assertFailure(result, SyncStep.PULL, SyncFailure.INTERRUPTED);
  }

  @Test
  void enclosesEveryProcessAndRefusesASecondRun() {
    List<String> events = new ArrayList<>();
    AtomicReference<SyncResult> second = new AtomicReference<>();
    GitSync sync =
        new GitSync(
            description -> {
              events.add("git");
              return repositories.start(description);
            },
            GitSync.Limits.DEFAULT);

    sync.run(
        request(here, here),
        new SyncListener() {
          @Override
          public void began(Path repository) {
            events.add("began");
            second.set(sync.run(request(here, here), SyncListener.NONE));
          }

          @Override
          public void ended(Path repository) {
            events.add("ended");
          }
        });

    assertFailure(second.get(), SyncStep.STATUS, SyncFailure.ALREADY_RUNNING);
    assertEquals("began", events.getFirst());
    assertEquals("ended", events.getLast());
    assertEquals(1, events.stream().filter("ended"::equals).count());
    assertEquals(
        SyncResult.Outcome.NOTHING_TO_DO,
        sync.run(request(here, here), SyncListener.NONE).outcome());
  }

  @Test
  void startsNothingWhenTheListenerFails() {
    GitSync sync = new GitSync(repositories::start, GitSync.Limits.DEFAULT);
    SyncListener failing =
        new SyncListener() {
          @Override
          public void began(Path repository) {
            throw new IllegalStateException("x");
          }
        };

    assertThrows(IllegalStateException.class, () -> sync.run(request(here, here), failing));

    assertEquals(List.of(), repositories.commands);
    assertEquals(
        SyncResult.Outcome.NOTHING_TO_DO,
        sync.run(request(here, here), SyncListener.NONE).outcome());
  }

  @Test
  void refusesAnUnusableRequest() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new SyncRequest(
                Path.of("here"),
                true,
                true,
                message(MESSAGE),
                Repositories.workspace(here),
                false));
    assertThrows(
        IllegalArgumentException.class,
        () -> new SyncRequest(here, true, true, message(" "), Repositories.workspace(here), false));
  }

  // What the preferences leave out.

  @Test
  void withoutPullNothingOfTheRemoteIsAskedFor() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    Repositories.write(here, "agenda.org", "* Mine\n");

    SyncResult result = sync(false, false, MESSAGE);

    assertEquals(
        List.of(SyncStep.STATUS, SyncStep.ADD, SyncStep.COMMIT),
        result.steps().stream().map(StepResult::step).toList());
    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertFalse(Files.exists(here.resolve("theirs.org")));
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("pull")));
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("push")));
  }

  @Test
  void withoutPushTheCommitStaysHere() throws IOException {
    String remote = repositories.git(here, "ls-remote", "origin", "HEAD");
    Repositories.write(here, "agenda.org", "* Mine\n");

    SyncResult result = sync(true, false, MESSAGE);

    assertEquals(
        List.of(SyncStep.STATUS, SyncStep.PULL, SyncStep.ADD, SyncStep.COMMIT),
        result.steps().stream().map(StepResult::step).toList());
    assertEquals(remote, repositories.git(here, "ls-remote", "origin", "HEAD"));
    assertEquals(MESSAGE, repositories.git(here, "log", "-1", "--format=%B"));
  }

  /** The refusals of a synchronisation do not depend on its steps, and no push is forced. */
  @Test
  void withoutPullAPushThatIsBehindIsRefused() throws IOException {
    repositories.pushFromThere("theirs.org", "* Theirs\n");
    Repositories.write(here, "agenda.org", "* Mine\n");

    SyncResult result = sync(false, true, MESSAGE);

    assertEquals(SyncFailure.PUSH_REJECTED, result.failure().orElseThrow().reason());
    assertTrue(repositories.commands.stream().noneMatch(command -> command.contains("--force")));
  }

  @Test
  void theMessageHasTheTimeTheNumberOfFilesAndTheMachine() throws IOException {
    Repositories.write(here, "agenda.org", "* Mine\n");
    Repositories.write(here, "more.org", "* More\n");

    sync(true, true, "{{{count}}} on {host}, {yyyy}-{MM}-{dd} {HH}:{mm}");

    assertEquals(
        "{2} on herons, 2026-10-24 09:05", repositories.git(here, "log", "-1", "--format=%B"));
  }

  private SyncResult sync(boolean pull, boolean push, String message) {
    return new GitSync(repositories::start, GitSync.Limits.DEFAULT)
        .run(
            new SyncRequest(
                here, pull, push, message(message), Repositories.workspace(here), false),
            SyncListener.NONE);
  }

  private SyncResult sync() {
    return sync(here);
  }

  private SyncResult sync(Path repository) {
    return run(repository, repository, SyncListener.NONE);
  }

  private SyncResult run(Path repository, Path root, SyncListener listener) {
    return new GitSync(repositories::start, GitSync.Limits.DEFAULT)
        .run(request(repository, root), listener);
  }

  private static SyncRequest request(Path repository, Path root) {
    return new SyncRequest(
        repository, true, true, message(MESSAGE), Repositories.workspace(root), false);
  }

  private String head(Path repository) throws IOException {
    return repositories.git(repository, "rev-parse", "HEAD");
  }

  private static void assertFailure(SyncResult result, SyncStep step, SyncFailure reason) {
    StepResult.Failed failure = result.failure().orElseThrow(() -> new AssertionError(result));
    assertEquals(reason, failure.reason(), result::toString);
    assertEquals(step, failure.step());
    assertEquals(failure, result.steps().getLast());
    assertEquals(SyncResult.Outcome.FAILED, result.outcome());
  }

  private static CommitMessage message(String text) {
    return new CommitMessage(text, () -> LocalDateTime.of(2026, 10, 24, 9, 5), () -> "herons");
  }
}
