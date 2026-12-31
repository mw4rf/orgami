package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitEnvironment.Outcome;
import orgami.engine.git.GitEnvironment.Reading;
import orgami.engine.git.GitEnvironment.Source;
import orgami.engine.sync.Repositories;

/** Asks scripts that stand for a shell; the shell of the user is never started. */
class GitEnvironmentTest {
  private static final Duration LIMIT = Duration.ofSeconds(30);

  /** What a shell does with its fourth argument, after {@code -l -i -c}. */
  private static final String RUN = "exec /bin/sh -c \"$4\"\n";

  @TempDir private Path directory;

  @BeforeEach
  void onlyWhereThereIsASh() {
    assumeTrue(Files.isExecutable(Path.of("/bin/sh")));
  }

  @Test
  void gitGetsTheSocketAndThePathOfTheShellAndNothingElse() throws Exception {
    Path programs = Files.createDirectory(directory.resolve("programs"));
    // Stands for git, and is found only on the longer path.
    program(programs.resolve("git"), "/usr/bin/env\n");
    GitEnvironment environment =
        shell(
            "echo Welcome\n"
                + "export SSH_AUTH_SOCK=/tmp/agent.sock\n"
                + "export ORGAMI_TEST_SECRET=marker\n"
                + ("export PATH='" + programs + "':\"$PATH\"\n")
                + "/bin/sh -c \"$4\"\n"
                + "echo Goodbye\n");
    GitProcess git = new GitProcess(ProcessStarter.SYSTEM, directory, environment);

    List<String> lines = git.run(LIMIT, List.of("status")).output().lines().toList();

    assertEquals(Outcome.READ, environment.reading().outcome());
    assertTrue(lines.contains("SSH_AUTH_SOCK=/tmp/agent.sock"));
    assertTrue(lines.stream().anyMatch(line -> line.startsWith("PATH=" + programs + ":")));
    assertTrue(lines.stream().noneMatch(line -> line.contains("marker")));
    assertTrue(GitEnvironment.KEPT.containsAll(environment.reading().variables().keySet()));
    assertEquals(Optional.of(programs.resolve("git")), environment.program());
  }

  @Test
  void keepsAllTenAndAnyCharacter() throws IOException {
    StringBuilder exports = new StringBuilder();
    Map<String, String> expected = new HashMap<>();
    for (String name : GitEnvironment.KEPT) {
      String value = "a = b\n" + name + "=\"$x\" \\0 é";
      expected.put(name, value);
      exports.append("export ").append(name).append("='").append(value).append("'\n");
    }

    Reading reading = shell(exports + RUN).reading();

    assertEquals(expected, reading.variables());
    assertFalse(reading.toString().contains("a = b"));
  }

  @Test
  void aVariableThatTheShellRemovedIsNotInvented() throws IOException {
    Reading reading = shell("unset GNUPGHOME; export GIT_SSH=\n" + RUN).reading();

    assertFalse(reading.variables().containsKey("GNUPGHOME"));
    assertEquals("", reading.variables().get("GIT_SSH"));
  }

  @Test
  void theShellIsAskedOnceAsALoginShellWithoutInput() throws Exception {
    Path asked = directory.resolve("asked");
    GitEnvironment environment = shell("cat\necho \"$1 $2 $3\" >> '" + asked + "'\n" + RUN);
    assertFalse(Files.exists(asked));

    GitProcess git = script(environment, "true");
    git.run(LIMIT, List.of("status"));
    git.run(LIMIT, List.of("status"));
    environment.program();

    assertEquals("-l -i -c\n", Files.readString(asked));
  }

  @Test
  void aShellThatHangsIsEndedAndGitStillRuns() throws Exception {
    Path pid = directory.resolve("pid");
    GitEnvironment environment =
        shell("trap '' TERM\necho $$ > '" + pid + "'\nwhile :; do sleep 1; done\n", 700);

    GitProcess.Answer answer = script(environment, "echo done").run(LIMIT, List.of("status"));

    assertEquals("done\n", answer.output());
    assertEquals(new Reading(Outcome.TIMED_OUT, Map.of()), environment.reading());
    long shell = Long.parseLong(Files.readString(pid).strip());
    for (int i = 0; i < 100 && isAlive(shell); i++) {
      Thread.sleep(50);
    }
    assertFalse(isAlive(shell));
  }

  private static boolean isAlive(long pid) {
    return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
  }

  @Test
  void whatTheShellLeavesBehindIsNotWaitedForAndLives() throws Exception {
    Path pid = directory.resolve("pid");
    GitEnvironment environment = shell("sleep 60 &\necho $! > '" + pid + "'\n" + RUN);
    long start = System.nanoTime();

    assertEquals(Outcome.READ, environment.reading().outcome());

    assertTrue(System.nanoTime() - start < Duration.ofSeconds(20).toNanos());
    long left = Long.parseLong(Files.readString(pid).strip());
    assertTrue(isAlive(left));
    ProcessHandle.of(left).ifPresent(ProcessHandle::destroy);
  }

  @Test
  void aShellThatFailsLeavesTheEnvironment() throws Exception {
    for (String text : List.of("exit 1\n", "echo PATH=/none\n", "eval \"$4\" | head -c 45\n")) {
      GitEnvironment environment = shell(text);

      assertEquals(new Reading(Outcome.FAILED, Map.of()), environment.reading(), text);
      assertEquals(
          SearchPath.find("git", System.getenv("PATH")).map(Path::of), environment.program());
      assertEquals("done\n", script(environment, "echo done").run(LIMIT, List.of("log")).output());
    }
  }

  @Test
  void aShellThatIsNoProgramIsNone() throws IOException {
    Path text = Files.writeString(directory.resolve("text"), "x");
    List<Optional<String>> none =
        List.of(
            Optional.empty(),
            Optional.of(""),
            Optional.of("sh"),
            Optional.of(directory.toString()),
            Optional.of(text.toString()));
    for (Optional<String> shell : none) {
      GitEnvironment environment = new GitEnvironment(Source.SHELL, Optional.empty(), shell, LIMIT);
      assertEquals(Outcome.NO_SHELL, environment.reading().outcome());
    }
  }

  @Test
  void inheritStartsNoShell() throws IOException {
    Path asked = directory.resolve("asked");
    Path shell = program(directory.resolve("shell"), "touch '" + asked + "'\n");
    GitEnvironment environment =
        new GitEnvironment(Source.INHERIT, Optional.empty(), Optional.of(shell.toString()), LIMIT);

    assertEquals(new Reading(Outcome.INHERITED, Map.of()), environment.reading());
    assertFalse(Files.exists(asked));
  }

  @Test
  void anInterruptionIsKeptAndTheShellAskedAgain() throws IOException {
    GitEnvironment environment = shell(RUN);
    Thread.currentThread().interrupt();
    Reading first = environment.reading();

    assertTrue(Thread.interrupted());
    assertEquals(Outcome.FAILED, first.outcome());
    assertEquals(Outcome.READ, environment.reading().outcome());
  }

  @Test
  void theGivenProgramRuns() throws Exception {
    Path own = program(directory.resolve("my git"), "echo \"$2\"\n");
    GitEnvironment environment = new GitEnvironment(Source.INHERIT, Optional.of(own));

    assertEquals(
        "status\n",
        new GitProcess(ProcessStarter.SYSTEM, directory, environment)
            .run(LIMIT, List.of("status"))
            .output());
    assertEquals(Optional.of(own), environment.program());

    GitEnvironment none =
        new GitEnvironment(Source.INHERIT, Optional.of(directory.resolve("none")));
    GitException failure =
        assertThrows(
            GitException.class,
            () ->
                new GitProcess(ProcessStarter.SYSTEM, directory, none)
                    .run(LIMIT, List.of("status")));
    assertEquals(GitException.Kind.GIT_NOT_FOUND, failure.kind());
    assertEquals(Optional.empty(), none.program());
  }

  @Test
  void anIndexOfItsOwnLeavesThatOfTheRepository() throws Exception {
    Repositories repositories = new Repositories(directory);
    Path index = repositories.here.resolve(".git/index");
    byte[] before = Files.readAllBytes(index);
    Path own = directory.toRealPath().resolve("own-index");
    GitProcess git = new GitProcess(repositories::startAny, repositories.here);
    GitProcess view = git.withIndex(own);

    assertEquals(0, view.run(LIMIT, List.of("read-tree", "HEAD")).exitCode());
    String blob = git.run(LIMIT, List.of("rev-parse", "HEAD:readme.txt")).output().strip();
    List<String> command =
        List.of("update-index", "--add", "--cacheinfo", "100644," + blob + ",new.org");
    assertEquals(0, view.run(LIMIT, command).exitCode());
    String tree = view.run(LIMIT, List.of("write-tree")).output().strip();

    assertEquals(
        List.of("agenda.org", "new.org", "readme.txt"),
        git.run(LIMIT, List.of("ls-tree", "--name-only", tree)).output().lines().toList());
    assertTrue(Files.exists(own));
    assertEquals(List.of(), differences(before, Files.readAllBytes(index)));
    assertThrows(IllegalArgumentException.class, () -> git.withIndex(Path.of("own")));
  }

  @Test
  void theIndexOfTheRepositoryIsNeverReadIntoOrWrittenFrom() throws Exception {
    Repositories repositories = new Repositories(directory);
    Path index = repositories.here.resolve(".git/index");
    byte[] before = Files.readAllBytes(index);
    GitProcess git = new GitProcess(repositories::startAny, repositories.here);
    String blob = git.run(LIMIT, List.of("rev-parse", "HEAD:readme.txt")).output().strip();

    for (List<String> command :
        List.of(
            List.of("read-tree", "HEAD"),
            List.of("update-index", "--add", "--cacheinfo", "100644," + blob + ",new.org"),
            List.of("write-tree"))) {
      assertThrows(IllegalArgumentException.class, () -> git.run(LIMIT, command));
      assertThrows(IllegalArgumentException.class, () -> git.runBytes(LIMIT, command));
      assertThrows(IllegalArgumentException.class, () -> git.start(command));
    }
    assertEquals(List.of(), differences(before, Files.readAllBytes(index)));
  }

  @Test
  void noShellIsAskedOnWindowsNorBelowATerminal() {
    assertEquals(Source.SHELL, GitEnvironment.inForce(Source.SHELL, false, false));
    assertEquals(Source.INHERIT, GitEnvironment.inForce(Source.SHELL, true, false));
    assertEquals(Source.INHERIT, GitEnvironment.inForce(Source.SHELL, false, true));
    assertEquals(Source.INHERIT, GitEnvironment.inForce(Source.INHERIT, false, false));
  }

  private static List<Integer> differences(byte[] before, byte[] after) {
    int at = Arrays.mismatch(before, after);
    return at < 0 ? List.of() : List.of(at);
  }

  private GitProcess script(GitEnvironment environment, String text) {
    return new GitProcess(
        description -> description.command("sh", "-c", text).start(), directory, environment);
  }

  private GitEnvironment shell(String text) throws IOException {
    return shell(text, LIMIT.toMillis());
  }

  private GitEnvironment shell(String text, long milliseconds) throws IOException {
    Path shell = program(directory.resolve("shell"), text);
    return new GitEnvironment(
        Source.SHELL,
        Optional.empty(),
        Optional.of(shell.toString()),
        Duration.ofMillis(milliseconds));
  }

  private static Path program(Path file, String text) throws IOException {
    Files.writeString(file, "#!/bin/sh\n" + text);
    assertTrue(file.toFile().setExecutable(true));
    return file;
  }
}
