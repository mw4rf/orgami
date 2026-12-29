package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What is made of the answers of git, without git. */
class GitAnswersTest {
  @Test
  void readsTheStatus() throws GitFailure {
    TreeStatus status =
        TreeStatus.parse(
            List.of(
                "# branch.oid 1234",
                "# branch.head main",
                "# branch.upstream origin/main",
                "# branch.ab +2 -1",
                "1 .M N... 100644 100644 100644 1 1 a b.org",
                "1 D. N... 100644 000000 000000 1 0 gone.org",
                "u UU N... 100644 100644 100644 100644 1 2 3 both.org",
                "? new\nline.org"));

    assertEquals(OptionalInt.of(2), status.ahead());
    assertTrue(status.hasUpstream());
    assertEquals(
        List.of("a b.org", "gone.org", "both.org", "new\nline.org"),
        status.entries().stream().map(TreeStatus.Entry::path).toList());
    assertEquals(
        List.of(
            TreeStatus.Kind.UNSTAGED,
            TreeStatus.Kind.STAGED,
            TreeStatus.Kind.UNMERGED,
            TreeStatus.Kind.UNSTAGED),
        status.entries().stream().map(TreeStatus.Entry::kind).toList());
  }

  @Test
  void refusesAStatusOfAnotherForm() {
    for (String line : List.of("", "x", "1 .M N...", "# branch.ab many")) {
      GitFailure failure =
          assertThrows(GitFailure.class, () -> TreeStatus.parse(List.of(line)), line);
      assertEquals(SyncFailure.UNREADABLE_ANSWER, failure.reason());
    }
  }

  @Test
  void hidesCredentialsAndWhatHooksWrite() {
    GitFailure failure =
        GitMessages.failure(
            new GitProcess.Answer(
                128,
                "",
                "remote: text\n* Title\nerror: some text\n"
                    + "fatal: unable to access 'https://me:p@ss@example.invalid/x/': why\n"));

    assertEquals(SyncFailure.REMOTE_UNREACHABLE, failure.reason());
    assertEquals(
        List.of("fatal: unable to access 'https://***@example.invalid/x/': why"),
        failure.messages());
  }

  @Test
  void knowsWhichRemoteIsPushedTo() {
    String forced = "remote.backup.push\n+refs/heads/*:refs/heads/*";
    assertFalse(new PushSettings(List.of()).isForced("main"));
    assertFalse(new PushSettings(List.of(forced)).isForced("main"));
    assertTrue(new PushSettings(List.of(forced, "remote.pushdefault\nbackup")).isForced("main"));
    assertFalse(
        new PushSettings(
                List.of(forced, "remote.pushdefault\nbackup", "branch.main.pushremote\norigin"))
            .isForced("main"));
    assertTrue(new PushSettings(List.of("remote.origin.mirror")).isForced("main"));
    assertFalse(new PushSettings(List.of("remote.origin.mirror\nfalse")).isForced("main"));
  }

  @Test
  void limitsWhatItKeepsWithoutBlockingTheProcess(@TempDir Path directory) {
    GitProcess git =
        new GitProcess(
            description -> description.command("sh", "-c", "head -c 20000000 /dev/zero").start(),
            directory);

    GitFailure failure =
        assertThrows(GitFailure.class, () -> git.run(Duration.ofSeconds(30), List.of("status")));

    assertEquals(SyncFailure.UNREADABLE_ANSWER, failure.reason());
  }

  @Test
  void doesNotWaitForAProgramThatGitLeavesBehind(@TempDir Path directory) throws GitFailure {
    GitProcess git =
        new GitProcess(
            description -> description.command("sh", "-c", "sleep 20 & echo done").start(),
            directory);
    long start = System.nanoTime();

    GitProcess.Answer answer = git.run(Duration.ofSeconds(30), List.of("status"));

    assertEquals("done\n", answer.output());
    assertTrue(System.nanoTime() - start < Duration.ofSeconds(15).toNanos());
  }
}
