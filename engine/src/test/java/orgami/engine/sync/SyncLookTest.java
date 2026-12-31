package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitEnvironment;

/** Where a repository is, asked of the real git, and versions made in one without a remote. */
class SyncLookTest {
  @TempDir private Path directory;
  private Repositories repositories;
  private Path here;

  @BeforeEach
  void prepare() throws IOException {
    repositories = new Repositories(directory);
    here = repositories.here;
  }

  private GitSync git() {
    return new GitSync(repositories::start, GitSync.Limits.DEFAULT);
  }

  private static SyncRequest request(Path repository) {
    return new SyncRequest(
        repository,
        true,
        true,
        new CommitMessage("made", LocalDateTime::now, () -> "host"),
        Repositories.workspace(repository),
        false);
  }

  private String head() throws IOException {
    return repositories.git(here, "rev-parse", "HEAD");
  }

  @Test
  void countsWhatWaitsOnBothSides() throws IOException {
    SyncLook quiet = git().look(request(here));
    assertEquals(Optional.empty(), quiet.failure());
    assertEquals(Optional.empty(), quiet.noExchange());
    assertEquals(0, quiet.changed() + quiet.toSend() + quiet.toReceive());
    assertEquals(Optional.of(head()), quiet.head());
    assertEquals(Optional.of(head()), quiet.upstream());
    assertEquals(
        Optional.of(
            Instant.ofEpochSecond(
                Long.parseLong(repositories.git(here, "log", "-1", "--format=%ct")))),
        quiet.headTime());

    repositories.pushFromThere("agenda.org", "* First\n* Theirs\n");
    repositories.pushFromThere("agenda.org", "* First\n* Theirs\n* Again\n");
    Repositories.write(here, "new.org", "* New\n");
    assertEquals(SyncResult.Outcome.SYNCHRONISED, git().commit(request(here)).outcome());
    // Neither is of the workspace.
    Repositories.write(here, "readme.txt", "two\n");
    repositories.git(here, "init", "--quiet", "inner.org");
    Repositories.write(here, "agenda.org", "* Mine\n");
    repositories.git(here, "fetch", "--quiet");
    String upstream = repositories.git(here, "rev-parse", "@{upstream}");
    String status = repositories.git(here, "status", "--porcelain");

    SyncLook look = git().look(request(here));

    assertEquals(1, look.changed());
    assertEquals(1, look.toSend());
    assertEquals(2, look.toReceive());
    assertTrue(look.isAt(new NeedsChoice.Sides(head(), upstream, Optional.empty())));
    assertFalse(look.isAt(new NeedsChoice.Sides(upstream, upstream, Optional.empty())));
    assertFalse(look.isAt(new NeedsChoice.Sides(head(), head(), Optional.empty())));
    assertEquals(status, repositories.git(here, "status", "--porcelain"));
  }

  @Test
  void withoutARemoteVersionsAreMadeAndNothingElse() throws IOException {
    repositories.git(here, "remote", "remove", "origin");
    Repositories.write(here, "agenda.org", "* Mine\n");
    repositories.git(here, "init", "--quiet", "inner.org");

    SyncLook look = git().look(request(here));
    assertEquals(Optional.of(SyncFailure.NO_REMOTE), look.noExchange());
    assertEquals(1, look.changed());

    SyncResult result = git().commit(request(here));

    assertEquals(SyncResult.Outcome.SYNCHRONISED, result.outcome());
    assertEquals(1, result.leftAlone());
    assertEquals("made", repositories.git(here, "log", "-1", "--format=%s"));
    assertEquals("agenda.org", repositories.git(here, "show", "--name-only", "--format=", "HEAD"));
    assertEquals(0, git().look(request(here)).changed());
    assertEquals(SyncFailure.NO_REMOTE, git().send(request(here)).failure().orElseThrow().reason());
  }

  @Test
  void saysWhyNothingIsExchangedOrMade() throws IOException {
    repositories.git(here, "config", "push.default", "upstream");
    repositories.git(here, "config", "remote.origin.push", "+refs/heads/main:refs/heads/main");
    assertEquals(
        Optional.of(SyncFailure.FORCED_PUSH_CONFIGURED), git().look(request(here)).noExchange());
    repositories.git(here, "config", "--unset", "remote.origin.push");
    repositories.git(here, "branch", "--unset-upstream");
    assertEquals(Optional.of(SyncFailure.NO_UPSTREAM), git().look(request(here)).noExchange());

    Path none = Files.createDirectory(directory.resolve("none"));
    assertEquals(Optional.of(SyncFailure.NOT_A_REPOSITORY), git().look(request(none)).failure());
    assertEquals(
        Optional.of(SyncFailure.NO_DIRECTORY),
        git().look(request(directory.resolve("gone"))).failure());
  }

  @Test
  void aRepositoryWithoutACommitCanBeLookedAt() throws IOException {
    Path fresh = Files.createDirectory(directory.resolve("fresh"));
    repositories.git(fresh, "init", "--quiet");
    Repositories.write(fresh, "a.org", "* A\n");

    SyncLook look = git().look(request(fresh));

    assertEquals(Optional.empty(), look.failure());
    assertEquals(Optional.empty(), look.head());
    assertEquals(Optional.empty(), look.headTime());
    assertEquals(1, look.changed());
  }

  /** The preferences can change while a run goes on, and the one that follows has another git. */
  @Test
  @Timeout(60)
  void twoEnvironmentsNeverRunAtOnce() throws Exception {
    CountDownLatch began = new CountDownLatch(1);
    CountDownLatch go = new CountDownLatch(1);
    GitSync first = git();
    GitSync second = first.with(GitEnvironment.inherited());
    Thread run =
        Thread.ofPlatform()
            .start(() ->
                first.commit(
                    request(here),
                    new SyncListener() {
                      @Override
                      public void stepBegan(SyncStep step) {
                        began.countDown();
                        try {
                          go.await();
                        } catch (InterruptedException e) {
                          throw new AssertionError(e);
                        }
                      }
                    }));
    began.await();

    assertEquals(
        List.of(SyncFailure.ALREADY_RUNNING),
        second.commit(request(here)).failure().stream().map(StepResult.Failed::reason).toList());
    assertEquals(Optional.of(SyncFailure.ALREADY_RUNNING), second.look(request(here)).failure());

    go.countDown();
    run.join();
    assertEquals(Optional.empty(), second.look(request(here)).failure());
  }
}
