package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.git.ConnectionCheck.Failure;
import orgami.engine.git.ConnectionCheck.Item;
import orgami.engine.git.ConnectionCheck.Line;
import orgami.engine.git.ConnectionCheck.Report;
import orgami.engine.git.ConnectionCheck.State;
import orgami.engine.git.GitEnvironment.Outcome;
import orgami.engine.git.GitEnvironment.Source;
import orgami.engine.sync.Repositories;
import orgami.store.Log;

/**
 * The check with the real git on local repositories, and with scripts that stand for git and for
 * ssh. No network, and no ssh of the machine.
 */
class ConnectionCheckTest {
  private static final Duration LIMIT = Duration.ofSeconds(30);
  private static final String MARKER = "marker-of-the-details";

  @TempDir private Path directory;
  private final List<List<String>> commands = new CopyOnWriteArrayList<>();
  private final List<String> logged = new CopyOnWriteArrayList<>();

  @BeforeEach
  void prepare() {
    assumeTrue(Files.isExecutable(Path.of("/bin/sh")));
    Log.sendTo(Optional.of((_, _, message) -> logged.add(message)));
  }

  @AfterEach
  void nothingOfTheDetailsIsLogged() {
    Log.sendTo(Optional.empty());
    assertTrue(logged.stream().noneMatch(line -> line.contains(MARKER)), logged::toString);
    assertTrue(
        logged.stream().noneMatch(line -> line.contains(directory.getFileName().toString())),
        logged::toString);
  }

  // --- Support ---------------------------------------------------------------

  private Report check(Repositories repositories, Path where) throws InterruptedException {
    return ConnectionCheck.run(
        runner(repositories::startAny), where, GitEnvironment.inherited(), LIMIT);
  }

  private Function<Path, GitProcess> runner(ProcessStarter starter) {
    return place ->
        new GitProcess(
            builder -> {
              commands.add(List.copyOf(builder.command()));
              return starter.start(builder);
            },
            place);
  }

  /** A git that is a script. */
  private Report script(String text) throws InterruptedException {
    return ConnectionCheck.run(
        runner(builder -> builder.command("/bin/sh", "-c", text).start()),
        directory,
        GitEnvironment.inherited(),
        LIMIT);
  }

  /** Gives the clone a remote that ssh leads to, and a script in the place of ssh. */
  private Repositories withSsh(String script) throws IOException {
    Repositories repositories = new Repositories(directory);
    // Under this name git does not ask it first which ssh it is.
    Path ssh = Files.createDirectory(directory.resolve("fake")).resolve("ssh");
    Files.writeString(ssh, "#!/bin/sh\necho called >> '" + calls() + "'\n" + script + "\n");
    assertTrue(ssh.toFile().setExecutable(true));
    repositories.git(repositories.here, "config", "core.sshCommand", "'" + ssh + "'");
    repositories.git(
        repositories.here, "remote", "set-url", "origin", "git@host.invalid:notes.git");
    return repositories;
  }

  private Path calls() {
    return directory.resolve("calls");
  }

  private static void assertFails(Failure expected, Report report, Item item) {
    assertEquals(Optional.of(expected), report.line(item).failure());
    for (Line line : report.lines()) {
      if (line.item().compareTo(item) > 0) {
        assertEquals(new State.NotReached(), line.state());
      } else if (line.item() != item) {
        assertEquals(new State.Holds(), line.state());
      }
    }
    assertFalse(report.isGood());
  }

  // --- What holds --------------------------------------------------------------

  @Test
  void everythingHoldsAndNothingIsChanged() throws Exception {
    Repositories repositories = new Repositories(directory);
    Repositories.write(repositories.here, "agenda.org", "* Changed\n");
    Repositories.write(repositories.here, "new.org", "* New\n");
    // Git would write the index again to note this time, if it took its optional locks.
    Path same = repositories.here.resolve("readme.txt");
    Files.setLastModifiedTime(
        same, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
    Map<String, String> here = contents(repositories.here);
    Map<String, String> remote = contents(repositories.remote);

    Report report = check(repositories, repositories.here);

    assertTrue(report.isGood(), report::toString);
    assertEquals(List.of(Item.values()), report.lines().stream().map(Line::item).toList());
    assertEquals(Optional.of(repositories.here), report.top());
    assertEquals(Optional.of("origin/main"), report.upstream());
    assertTrue(report.version().orElseThrow().rehearsesMerges());
    assertEquals(Outcome.INHERITED, report.environment());
    assertEquals(here, contents(repositories.here));
    assertEquals(remote, contents(repositories.remote));
    assertEquals(1, asked());
  }

  private long asked() {
    return commands.stream().filter(command -> command.contains("ls-remote")).count();
  }

  /** The names, sizes, times and hashes of all files, those of git included. */
  private static Map<String, String> contents(Path top) throws Exception {
    Map<String, String> contents = new TreeMap<>();
    try (Stream<Path> all = Files.walk(top)) {
      for (Path file : all.toList()) {
        contents.put(
            top.relativize(file).toString(),
            Files.isDirectory(file)
                ? "directory"
                : Files.size(file) + " " + Files.getLastModifiedTime(file) + " " + hash(file));
      }
    }
    return contents;
  }

  private static String hash(Path file) throws IOException, NoSuchAlgorithmException {
    return HexFormat.of()
        .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
  }

  // --- Git and the environment -------------------------------------------------

  @Test
  void aGitThatIsNotThereEndsTheCheck() throws Exception {
    Report report =
        ConnectionCheck.run(
            runner(_ -> {
              throw new IOException(MARKER);
            }),
            directory,
            GitEnvironment.inherited(),
            LIMIT);

    assertEquals(Optional.of(Failure.GIT_NOT_FOUND), report.line(Item.GIT).failure());
    assertEquals(new State.Holds(), report.line(Item.ENVIRONMENT).state());
    for (Item item : List.of(Item.REPOSITORY, Item.UPSTREAM, Item.REMOTE)) {
      assertEquals(new State.NotReached(), report.line(item).state());
    }
    assertEquals(1, commands.size());
  }

  @Test
  void theStandInOfAMacIsNoGit() throws Exception {
    Report report = script("echo 'xcode-select: note: " + MARKER + "' >&2; exit 1");

    assertEquals(Optional.of(Failure.GIT_NOT_FOUND), report.line(Item.GIT).failure());
    assertTrue(report.line(Item.GIT).details().contains(MARKER));
    assertFalse(report.toString().contains(MARKER));
  }

  @ParameterizedTest
  @CsvSource({"2.37.9, OLD_GIT", "2.38.0, ", "2.50.1 (Apple Git-155), "})
  void anOldGitIsToldAndTheRestIsLookedAt(String version, Failure expected) throws Exception {
    Repositories repositories = new Repositories(directory);

    Report report =
        ConnectionCheck.run(
            runner(builder ->
                builder.command().contains("version")
                    ? builder.command("echo", "git version " + version).start()
                    : repositories.startAny(builder)),
            repositories.here,
            GitEnvironment.inherited(),
            LIMIT);

    assertEquals(Optional.ofNullable(expected), report.line(Item.GIT).failure());
    assertEquals(new State.Holds(), report.line(Item.REMOTE).state());
  }

  @Test
  void whatIsNoVersionIsNoGit() throws Exception {
    assertEquals(Optional.of(Failure.OTHER), script("echo " + MARKER).line(Item.GIT).failure());
  }

  @ParameterizedTest
  @CsvSource({"exit 1, SHELL_FAILED", "sleep 20, SHELL_TIMED_OUT", ", NO_SHELL"})
  void aShellThatDoesNotAnswerIsToldAndTheRestIsLookedAt(String text, Failure expected)
      throws Exception {
    Repositories repositories = new Repositories(directory);
    Optional<String> shell = Optional.empty();
    if (text != null) {
      Path file = Files.writeString(directory.resolve("shell"), "#!/bin/sh\n" + text + "\n");
      assertTrue(file.toFile().setExecutable(true));
      shell = Optional.of(file.toString());
    }
    GitEnvironment environment =
        new GitEnvironment(
            Source.SHELL,
            Optional.empty(),
            shell,
            expected == Failure.SHELL_TIMED_OUT ? Duration.ofMillis(300) : LIMIT);

    Report report =
        ConnectionCheck.run(runner(repositories::startAny), repositories.here, environment, LIMIT);

    assertEquals(Optional.of(expected), report.line(Item.ENVIRONMENT).failure());
    assertEquals(new State.Holds(), report.line(Item.REMOTE).state());
  }

  // --- The repository and its branch ---------------------------------------------

  @Test
  void aFolderInNoRepository() throws Exception {
    Repositories repositories = new Repositories(directory);
    Path folder = Files.createDirectory(repositories.directory.resolve("folder"));

    assertFails(Failure.NO_REPOSITORY, check(repositories, folder), Item.REPOSITORY);
    assertFails(Failure.NO_DIRECTORY, check(repositories, folder.resolve("none")), Item.REPOSITORY);
    assertFails(Failure.NO_DIRECTORY, check(repositories, Path.of("src")), Item.REPOSITORY);
    assertFails(Failure.BARE_REPOSITORY, check(repositories, repositories.remote), Item.REPOSITORY);
    assertEquals(0, asked());
  }

  @Test
  void aPartOfALargerRepositoryIsToldAndTheRestIsLookedAt() throws Exception {
    Repositories repositories = new Repositories(directory);
    Path part = Files.createDirectory(repositories.here.resolve("part"));

    Report report = check(repositories, part);

    assertEquals(
        Optional.of(Failure.INSIDE_ANOTHER_REPOSITORY), report.line(Item.REPOSITORY).failure());
    assertEquals(Optional.of(repositories.here), report.top());
    assertEquals(new State.Holds(), report.line(Item.REMOTE).state());
  }

  @Test
  void aBranchThatFollowsNothing() throws Exception {
    Repositories repositories = new Repositories(directory);
    Path here = repositories.here;
    repositories.git(here, "checkout", "--quiet", "--detach");
    assertFails(Failure.NO_BRANCH, check(repositories, here), Item.UPSTREAM);

    repositories.git(here, "checkout", "--quiet", "-b", "other");
    assertFails(Failure.NO_UPSTREAM, check(repositories, here), Item.UPSTREAM);

    repositories.git(here, "branch", "--quiet", "--set-upstream-to=main");
    assertFails(Failure.NO_UPSTREAM, check(repositories, here), Item.UPSTREAM);

    repositories.git(here, "branch", "--unset-upstream");
    repositories.git(here, "remote", "remove", "origin");
    assertFails(Failure.NO_REMOTE, check(repositories, here), Item.UPSTREAM);
    assertEquals(0, asked());
  }

  // --- The remote ----------------------------------------------------------------

  @Test
  void aRemoteWithoutABranchAnswersAllTheSame() throws Exception {
    Repositories repositories = new Repositories(directory);
    Path empty = repositories.directory.resolve("empty.git");
    repositories.git(repositories.directory, "init", "--quiet", "--bare", empty.toString());
    repositories.git(repositories.here, "remote", "set-url", "origin", empty.toString());

    assertFails(Failure.REMOTE_EMPTY, check(repositories, repositories.here), Item.REMOTE);
  }

  @Test
  void aRemoteThatIsNotThere() throws Exception {
    Repositories repositories = new Repositories(directory);
    repositories.git(
        repositories.here,
        "remote",
        "set-url",
        "origin",
        repositories.directory.resolve(MARKER).toString());

    Report report = check(repositories, repositories.here);

    assertFails(Failure.REMOTE_REPOSITORY_REFUSED, report, Item.REMOTE);
    assertTrue(report.line(Item.REMOTE).details().contains(MARKER));
    assertFalse(report.toString().contains(MARKER));
    assertEquals(1, asked());
  }

  static Stream<Arguments> whatSshSays() {
    String denied = "git@host.invalid: Permission denied (publickey).";
    return Stream.of(
        Arguments.of(
            Failure.HOST_CHANGED,
            "@  WARNING: REMOTE HOST IDENTIFICATION HAS CHANGED!  @\n"
                + "Host key verification failed."),
        Arguments.of(
            Failure.HOST_NOT_KNOWN,
            "ssh_askpass: exec(/none): No such file or directory\nHost key verification failed."),
        Arguments.of(
            Failure.AGENT_SILENT,
            "sign_and_send_pubkey: signing failed for ED25519 \"key\" from agent: agent refused"
                + " operation\n"
                + denied),
        Arguments.of(
            Failure.AGENT_SILENT,
            "sign_and_send_pubkey: signing failed for ED25519 \"key\" from agent: communication"
                + " with agent failed\n"
                + denied),
        Arguments.of(Failure.AGENT_SILENT, "Error connecting to agent: No such file\n" + denied),
        Arguments.of(
            Failure.AGENT_SILENT,
            "Could not open a connection to your authentication agent.\n" + denied),
        Arguments.of(
            Failure.PASSPHRASE_NEEDED,
            "ssh_askpass: exec(/none): No such file or directory\n" + denied),
        Arguments.of(Failure.PASSPHRASE_NEEDED, "Enter passphrase for key 'key':\n" + denied),
        Arguments.of(
            Failure.PASSPHRASE_NEEDED,
            "Load key \"key\": incorrect passphrase supplied to decrypt private key\n" + denied),
        Arguments.of(Failure.NO_KEY_ACCEPTED, denied),
        Arguments.of(
            Failure.NO_KEY_ACCEPTED, "Permission denied (publickey,keyboard-interactive)."),
        Arguments.of(
            Failure.NOT_SIGNED_IN,
            "fatal: could not read Username for 'https://host.invalid': terminal prompts"
                + " disabled"),
        Arguments.of(Failure.NOT_SIGNED_IN, "fatal: could not read Password for 'x'"),
        Arguments.of(Failure.NOT_SIGNED_IN, "fatal: Authentication failed for 'x'"),
        Arguments.of(Failure.NOT_SIGNED_IN, "fatal: terminal prompts disabled"),
        Arguments.of(
            Failure.NAME_NOT_FOUND,
            "ssh: Could not resolve hostname host.invalid: nodename nor servname provided"),
        Arguments.of(
            Failure.NO_ANSWER, "ssh: connect to host host.invalid port 22: Connection timed out"),
        Arguments.of(
            Failure.NO_ANSWER, "ssh: connect to host host.invalid port 22: Operation timed out"),
        Arguments.of(
            Failure.NO_ANSWER, "ssh: connect to host host.invalid port 22: Network is unreachable"),
        Arguments.of(
            Failure.NO_ANSWER, "ssh: connect to host host.invalid port 22: No route to host"),
        Arguments.of(Failure.REMOTE_REPOSITORY_REFUSED, "ERROR: Repository not found."),
        Arguments.of(
            Failure.REMOTE_REPOSITORY_REFUSED,
            "fatal: 'notes.git' does not appear to be a git repository"),
        Arguments.of(Failure.REMOTE_REPOSITORY_REFUSED, "remote: Access denied to the repository"),
        Arguments.of(Failure.OTHER, "ssh: something else"));
  }

  @ParameterizedTest
  @MethodSource("whatSshSays")
  void aFailureOfSshIsToldByItsKindAfterOneAttempt(Failure expected, String says) throws Exception {
    Repositories repositories =
        withSsh("cat >&2 <<'END'\n" + says + "\n" + MARKER + "\nEND\nexit 255");

    Report report = check(repositories, repositories.here);

    assertFails(expected, report, Item.REMOTE);
    assertTrue(report.line(Item.REMOTE).details().contains(MARKER));
    assertEquals(1, asked());
    assertEquals("called\n", Files.readString(calls()));
  }

  /** So that no text is in the table without a line of ssh above. */
  @Test
  void everyTextOfTheTableIsTried() {
    List<Arguments> all = whatSshSays().toList();
    for (ConnectionCheck.Row row : ConnectionCheck.ROWS) {
      for (String text : row.texts()) {
        assertEquals(row.failure(), ConnectionCheck.failure(text));
        assertTrue(
            all.stream()
                .anyMatch(one ->
                    one.get()[0] == row.failure()
                        && ((String) one.get()[1]).toLowerCase().contains(text)),
            text);
      }
    }
  }

  @Test
  void aRemoteThatIsSilentIsEndedAtTheLimit() throws Exception {
    Repositories repositories = withSsh("exec sleep 30");
    long start = System.nanoTime();

    Report report =
        ConnectionCheck.run(
            runner(repositories::startAny),
            repositories.here,
            GitEnvironment.inherited(),
            Duration.ofSeconds(1));

    assertFails(Failure.NO_ANSWER, report, Item.REMOTE);
    assertTrue(System.nanoTime() - start < Duration.ofSeconds(20).toNanos());
    assertEquals(1, asked());
  }

  @Test
  void aPasswordOfAnAddressIsNotShown() throws Exception {
    Report report = script("echo 'for https://me:secret@host.invalid/x' >&2; exit 1");

    assertEquals("for https://***@host.invalid/x", report.line(Item.GIT).details());
  }

  @Test
  void anInterruptionEndsIt() throws Exception {
    Repositories repositories = new Repositories(directory);
    Thread.currentThread().interrupt();

    assertThrows(InterruptedException.class, () -> check(repositories, repositories.here));
  }
}
