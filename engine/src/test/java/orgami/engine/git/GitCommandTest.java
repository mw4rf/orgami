package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GitCommandTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "checkout main",
        "restore .",
        "reset",
        "stash",
        "rebase",
        "clean",
        "gc",
        "rm a.org",
        "mv a.org b.org",
        "tag -d one",
        "branch -D main",
        "--no-optional-locks reset",
        "-c core.quotePath=false reset",
        "-c",
        "-C /elsewhere status",
        "--git-dir=/elsewhere status",
        "commit --amend",
        "add -f a.org",
        "fetch --force",
        "push --force",
        "push --force-with-lease",
        "push --force-with-lease=main",
        "push -f",
        "push --mirror",
        "push --delete origin main",
        "push origin +main",
        "push origin :main",
        "merge origin/main",
        "merge --abort",
        "merge --no-edit --hard",
        "read-tree -u 1234",
        "read-tree --reset 1234",
        "read-tree -m 1234 5678",
        "config user.name me",
        "remote remove origin"
      })
  void refusesWhatThrowsWorkAway(String line) {
    List<String> arguments = line.isEmpty() ? List.of() : List.of(line.split(" "));

    assertThrows(IllegalArgumentException.class, () -> GitCommand.of(arguments));
  }

  @Test
  void knowsTheCommandsOfTheList() {
    assertEquals(GitCommand.STATUS, of("--no-optional-locks", "status", "-z"));
    assertEquals(GitCommand.LOG, of("-c", "core.quotePath=false", "log", "--follow"));
    assertEquals(GitCommand.CONFIG, of("config", "-z", "--get-regexp", "^remote"));
    assertEquals(GitCommand.REMOTE, of("remote"));
    assertEquals(GitCommand.MERGE, of("merge", "--ff-only", "1234"));
    assertEquals(GitCommand.PUSH, of("push", "--porcelain"));
  }

  @Test
  void onlyTheCommandsOfAnIndexNeedOneOfTheirOwn() {
    assertEquals(
        List.of(GitCommand.READ_TREE, GitCommand.UPDATE_INDEX, GitCommand.WRITE_TREE),
        java.util.Arrays.stream(GitCommand.values()).filter(GitCommand::needsOwnIndex).toList());
    assertEquals(GitCommand.READ_TREE, of("read-tree", "1234"));
  }

  @Test
  void aTextOfTheUserIsNoOption() {
    assertEquals(GitCommand.COMMIT, of("commit", "--quiet", "-m", "--amend"));
    assertEquals(GitCommand.ADD, of("add", "--", "--force"));
    assertEquals(GitCommand.LOG, of("log", "-S", "--hard"));
  }

  private static GitCommand of(String... arguments) {
    return GitCommand.of(List.of(arguments));
  }
}
