package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.sync.Repositories;

/** The runner itself: with the real git on a temporary repository, and with scripts. */
class GitProcessTest {
  private static final Duration LIMIT = Duration.ofSeconds(30);

  @TempDir private Path directory;

  @Test
  void limitsWhatItKeepsWithoutBlockingTheProcess() {
    GitProcess git = script("head -c 20000000 /dev/zero");

    for (GitException failure :
        List.of(
            assertThrows(GitException.class, () -> git.run(LIMIT, List.of("status"))),
            assertThrows(GitException.class, () -> git.runBytes(LIMIT, List.of("status"))))) {
      assertEquals(GitException.Kind.UNREADABLE_ANSWER, failure.kind());
    }
  }

  @Test
  void doesNotWaitForAProgramThatGitLeavesBehind() throws GitException {
    GitProcess git = script("sleep 20 & echo done");
    long start = System.nanoTime();

    GitProcess.Answer answer = git.run(LIMIT, List.of("status"));

    assertEquals("done\n", answer.output());
    assertTrue(System.nanoTime() - start < Duration.ofSeconds(15).toNanos());
  }

  @Test
  void aProgramThatIsNotThereIsNamed() {
    GitProcess git =
        new GitProcess(
            _ -> {
              throw new IOException("none");
            },
            directory);

    for (GitException failure :
        List.of(
            assertThrows(GitException.class, () -> git.runBytes(LIMIT, List.of("status"))),
            assertThrows(GitException.class, () -> git.start(List.of("status"))))) {
      assertEquals(GitException.Kind.GIT_NOT_FOUND, failure.kind());
    }
  }

  @Test
  void startsNothingOutsideTheList() {
    GitProcess git =
        new GitProcess(
            _ -> {
              throw new AssertionError("started");
            },
            directory);
    List<String> reset = List.of("reset", "HEAD");

    assertThrows(IllegalArgumentException.class, () -> git.run(LIMIT, reset));
    assertThrows(IllegalArgumentException.class, () -> git.run(LIMIT, reset, List.of("a")));
    assertThrows(IllegalArgumentException.class, () -> git.runBytes(LIMIT, reset));
    assertThrows(IllegalArgumentException.class, () -> git.start(reset));
  }

  @Test
  void givesTheBytesOfAFileAsTheyAre() throws Exception {
    Repositories repositories = new Repositories(directory);
    byte[] content = {'a', '\r', '\n', 0, (byte) 0xff, (byte) 0xc3, '\n'};
    Files.write(repositories.here.resolve("bytes.org"), content);
    repositories.git(repositories.here, "add", "bytes.org");
    GitProcess git = git(repositories);

    GitProcess.Bytes answer = git.runBytes(LIMIT, List.of("cat-file", "blob", ":bytes.org"));

    assertEquals(0, answer.exitCode());
    assertArrayEquals(content, answer.output());
    GitProcess.Bytes refused = git.runBytes(LIMIT, List.of("cat-file", "blob", ":none.org"));
    assertTrue(refused.exitCode() != 0);
    assertTrue(refused.errors().contains("fatal:"));
    assertFalse(refused.toString().contains("fatal:"));
  }

  @Test
  void readsAStreamToItsEnd() throws Exception {
    Repositories repositories = new Repositories(directory);
    for (int i = 0; i < 3; i++) {
      repositories.commitHere("agenda.org", "* Number " + i + "\n");
    }

    try (GitProcess.Running log = git(repositories).start(List.of("log", "--format=%s"))) {
      String output = new String(log.output().readAllBytes(), StandardCharsets.UTF_8);

      assertEquals("by hand\nby hand\nby hand\nstart\n", output);
      assertEquals(0, log.end(LIMIT));
      assertFalse(log.alive());
    }
  }

  @Test
  void aProcessKeptOpenAnswersTwice() throws Exception {
    Repositories repositories = new Repositories(directory);

    try (GitProcess.Running batch =
        git(repositories).start(List.of("cat-file", "--batch=%(objecttype) %(objectsize)"))) {
      assertEquals("blob 8\n* First\n\n", ask(batch, "HEAD:agenda.org", 16));
      assertTrue(batch.alive());
      assertEquals("blob 4\none\n\n", ask(batch, "HEAD:readme.txt", 12));
      assertTrue(batch.alive());
      assertEquals(0, batch.end(LIMIT));
    }
  }

  private static String ask(GitProcess.Running batch, String object, int length)
      throws IOException {
    OutputStream input = batch.input();
    input.write((object + "\n").getBytes(StandardCharsets.UTF_8));
    input.flush();
    return new String(batch.output().readNBytes(length), StandardCharsets.UTF_8);
  }

  @Test
  void closingEndsALivingProcess() throws Exception {
    Repositories repositories = new Repositories(directory);
    GitProcess.Running batch = git(repositories).start(List.of("cat-file", "--batch"));
    assertTrue(batch.alive());

    batch.close();
    batch.close();

    assertFalse(batch.alive());
  }

  @Test
  void closingKillsAProcessThatDoesNotEndWhenAsked() throws Exception {
    GitProcess.Running stubborn =
        script("trap '' TERM; echo ready; while :; do sleep 1; done").start(List.of("status"));
    InputStream output = stubborn.output();
    assertEquals("ready\n", new String(output.readNBytes(6), StandardCharsets.UTF_8));

    assertTimeoutPreemptively(Duration.ofSeconds(20), stubborn::close);

    assertFalse(stubborn.alive());
  }

  @Test
  void aStreamWithoutEndIsEndedAtTheLimit() throws Exception {
    GitProcess.Running endless = script("while :; do sleep 1; done").start(List.of("status"));

    GitException failure =
        assertThrows(GitException.class, () -> endless.end(Duration.ofMillis(200)));

    assertEquals(GitException.Kind.TIMEOUT, failure.kind());
    assertFalse(endless.alive());
  }

  @Test
  void aProcessThatWritesManyErrorsIsNotHeldUp() throws Exception {
    try (GitProcess.Running loud =
        script("head -c 1000000 /dev/zero >&2; echo done").start(List.of("status"))) {
      assertEquals("done\n", new String(loud.output().readAllBytes(), StandardCharsets.UTF_8));
      assertEquals(0, loud.end(LIMIT));
    }
  }

  @Test
  void everyWayToRunHasTheSameCommandAndEnvironment() throws Exception {
    GitProcess git =
        new GitProcess(
            description -> {
              assertEquals(List.of("git", "--no-pager", "status"), description.command());
              Map<String, String> environment = description.environment();
              assertEquals("0", environment.get("GIT_TERMINAL_PROMPT"));
              assertEquals("force", environment.get("SSH_ASKPASS_REQUIRE"));
              assertFalse(environment.containsKey("GIT_DIR"));
              assertFalse(environment.containsKey("GIT_INDEX_FILE"));
              return description.command("true").start();
            },
            directory);

    git.run(LIMIT, List.of("status"));
    git.runBytes(LIMIT, List.of("status"));
    git.start(List.of("status")).close();
  }

  private static GitProcess git(Repositories repositories) {
    return new GitProcess(repositories::startAny, repositories.here);
  }

  private GitProcess script(String text) {
    return new GitProcess(description -> description.command("sh", "-c", text).start(), directory);
  }
}
