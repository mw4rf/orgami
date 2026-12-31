package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.askpass.Exchange;
import orgami.engine.git.GitEnvironment.Source;
import orgami.engine.git.Questions.Kind;
import orgami.engine.git.Questions.Question;
import orgami.engine.sync.Repositories;
import orgami.store.Log;
import orgami.store.QuestionFiles;

/**
 * The questions of ssh from the program that ssh starts to who answers. ssh itself is a script; git
 * and the program are the real ones.
 */
@DisabledOnOs(OS.WINDOWS)
class QuestionsTest {
  private static final Duration LIMIT = Duration.ofSeconds(60);
  private static final String MARKER = "marker-é-6f1d0c";
  private static final String PASSPHRASE = "Enter passphrase for key '/nowhere/key': ";
  private static final String HOST =
      "The authenticity of host 'example.invalid' can't be established.\n"
          + "Are you sure you want to continue connecting (yes/no/[fingerprint])? ";

  @TempDir private Path directory;

  /** Short, as the path of a socket has to be. */
  private Path data;

  private Questions questions;
  private final List<String> logged = new CopyOnWriteArrayList<>();

  @BeforeEach
  void prepare() throws IOException {
    data = Files.createTempDirectory(Path.of("/tmp"), "orgami");
    questions = new Questions(data);
    Log.sendTo(
        Optional.of(
            new Log.Sink() {
              @Override
              public void accept(Level level, String source, String message) {
                logged.add(message);
              }

              @Override
              public CompletableFuture<List<String>> tail(int count) {
                return CompletableFuture.completedFuture(List.of());
              }
            }));
  }

  @AfterEach
  void clean() throws IOException {
    Log.sendTo(Optional.empty());
    questions.close();
    try (Stream<Path> all = Files.walk(data)) {
      for (Path path : all.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }

  private static Optional<char[]> text(String text) {
    return Optional.of(text.toCharArray());
  }

  private List<Path> sockets() throws IOException {
    Path place = data.resolve("ask");
    if (!Files.exists(place)) {
      return List.of();
    }
    try (Stream<Path> all = Files.list(place)) {
      return all.filter(file -> file.toString().endsWith(".sock")).toList();
    }
  }

  // --- git, a script for ssh, the program, the socket, the answer ---------------

  /** A repository whose remote is reached by a script that asks what ssh asks. */
  private Repositories repositories(Path secrets) throws IOException {
    Repositories repositories = new Repositories(Files.createDirectory(directory.resolve("r")));
    Path expected = Files.writeString(secrets.resolve("expected"), MARKER);
    Path ssh = secrets.resolve("ssh");
    Files.writeString(
        ssh,
        """
        #!/bin/sh
        answer=$("$SSH_ASKPASS" "%s") || { echo "no passphrase" >&2; exit 255; }
        [ "$answer" = "$(cat '%s')" ] || { echo "wrong passphrase" >&2; exit 255; }
        answer=$("$SSH_ASKPASS" "%s") || { echo "no host" >&2; exit 255; }
        [ "$answer" = yes ] || { echo "wrong host" >&2; exit 255; }
        answer=$(SSH_ASKPASS_PROMPT=confirm "$SSH_ASKPASS" "Allow use of key?") || exit 255
        for command; do :; done
        exec sh -c "$command"
        """
            .formatted(PASSPHRASE, expected, HOST));
    assertTrue(ssh.toFile().setExecutable(true));
    repositories.git(repositories.here, "config", "core.sshCommand", "'" + ssh + "'");
    repositories.git(repositories.here, "config", "ssh.variant", "ssh");
    repositories.git(
        repositories.here,
        "remote",
        "set-url",
        "origin",
        "git@example.invalid:" + repositories.remote);
    return repositories;
  }

  private GitProcess git(Repositories repositories) {
    return new GitProcess(
        repositories::startAny, repositories.here, GitEnvironment.inherited().with(questions));
  }

  @Test
  void whatIsAnsweredReachesSshAndStaysNowhere(@TempDir Path secrets) throws Exception {
    Repositories repositories = repositories(secrets);
    List<Question> asked = new CopyOnWriteArrayList<>();
    List<char[]> given = new CopyOnWriteArrayList<>();
    questions.askWith(question -> {
      asked.add(question);
      char[] answer = question.kind() == Kind.SECRET ? MARKER.toCharArray() : new char[] {'x'};
      given.add(answer);
      return Optional.of(answer);
    });

    GitProcess.Answer answer = git(repositories).run(LIMIT, List.of("fetch"));

    assertEquals(0, answer.exitCode(), answer.errors());
    assertEquals(
        List.of(
            new Question(Kind.SECRET, PASSPHRASE),
            new Question(Kind.CONFIRM, HOST),
            new Question(Kind.CONFIRM, "Allow use of key?")),
        asked);
    given.forEach(one -> assertArrayEquals(new char[one.length], one));
    assertFalse((answer.errors() + answer.output() + answer).contains(MARKER));
    assertTrue(logged.stream().noneMatch(line -> line.contains(MARKER)), "in the log");
    assertTrue(asked.stream().noneMatch(one -> one.toString().contains("nowhere")));
    assertEquals(List.of(), sockets());
    for (Path root : List.of(data, repositories.directory)) {
      try (Stream<Path> all = Files.walk(root)) {
        for (Path file : all.filter(Files::isRegularFile).toList()) {
          String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
          assertFalse(content.contains(MARKER), "in a file");
        }
      }
    }
  }

  @Test
  void withoutAnAnswerSshFailsAsBefore(@TempDir Path secrets) throws Exception {
    Repositories repositories = repositories(secrets);
    questions.askWith(_ -> Optional.empty());

    GitProcess.Answer answer = git(repositories).run(LIMIT, List.of("fetch"));

    assertNotEquals(0, answer.exitCode());
    assertTrue(answer.errors().contains("no passphrase"), answer.errors());
  }

  @Test
  void aQuestionIsWithdrawnWhenGitIsEnded(@TempDir Path secrets) throws Exception {
    Repositories repositories = repositories(secrets);
    CountDownLatch withdrawn = new CountDownLatch(1);
    CountDownLatch asked = new CountDownLatch(1);
    questions.askWith(_ -> {
      asked.countDown();
      try {
        Thread.sleep(LIMIT);
        return Optional.empty();
      } catch (InterruptedException e) {
        withdrawn.countDown();
        throw e;
      }
    });

    GitException failure =
        assertThrows(
            GitException.class,
            () -> git(repositories).run(Duration.ofSeconds(4), List.of("fetch")));

    assertEquals(GitException.Kind.TIMEOUT, failure.kind());
    assertEquals(0, asked.getCount());
    assertTrue(withdrawn.await(10, TimeUnit.SECONDS));
    assertEquals(List.of(), sockets());
  }

  // --- What git is given --------------------------------------------------------

  private Map<String, String> environmentOf(GitEnvironment environment, String... command)
      throws GitException {
    Map<String, String> seen = new HashMap<>();
    GitProcess git =
        new GitProcess(
            description -> {
              seen.putAll(description.environment());
              return description.command("true").start();
            },
            directory,
            environment);
    git.run(LIMIT, List.of(command));
    return seen;
  }

  private GitEnvironment shell(String exports) throws IOException {
    Path shell = directory.resolve("shell");
    Files.writeString(shell, "#!/bin/sh\n" + exports + "\nexec /bin/sh -c \"$4\"\n");
    assertTrue(shell.toFile().setExecutable(true));
    return new GitEnvironment(Source.SHELL, Optional.empty(), Optional.of(shell.toString()), LIMIT)
        .with(questions);
  }

  @Test
  void onlyWhatMayAskGetsTheThreeVariables() throws Exception {
    questions.askWith(_ -> Optional.empty());
    GitEnvironment environment = GitEnvironment.inherited().with(questions);

    Map<String, String> first = environmentOf(environment, "fetch");
    Map<String, String> second = environmentOf(environment, "push");

    for (String name : List.of("SSH_ASKPASS", Exchange.SOCKET, Exchange.WORD)) {
      assertTrue(first.containsKey(name), name);
      assertFalse(environmentOf(environment, "status").containsKey(name), name);
      assertFalse(environmentOf(GitEnvironment.inherited(), "fetch").containsKey(name), name);
    }
    assertNotEquals(first.get(Exchange.WORD), second.get(Exchange.WORD));
    assertEquals(64, first.get(Exchange.WORD).length());
    assertTrue(logged.stream().noneMatch(line -> line.contains(first.get(Exchange.WORD))));
  }

  @Test
  void theProgramOfTheUserIsLeftAlone() throws Exception {
    questions.askWith(_ -> Optional.empty());

    Map<String, String> own = environmentOf(shell("export SSH_ASKPASS=/own/ask"), "fetch");
    Map<String, String> ofGit = environmentOf(shell("export GIT_ASKPASS=/own/ask"), "fetch");
    Map<String, String> none = environmentOf(shell(""), "fetch");

    assertEquals("/own/ask", own.get("SSH_ASKPASS"));
    assertFalse(own.containsKey(Exchange.WORD));
    assertEquals("/own/ask", ofGit.get("GIT_ASKPASS"));
    assertFalse(ofGit.containsKey("SSH_ASKPASS"));
    assertTrue(none.containsKey(Exchange.WORD));
  }

  @Test
  void nothingIsOpenedWhenNobodyCanAnswer() throws Exception {
    GitEnvironment environment = GitEnvironment.inherited().with(questions);

    assertFalse(environmentOf(environment, "fetch").containsKey("SSH_ASKPASS"));
    assertFalse(Files.exists(data.resolve("ask")));
    questions.askWith(_ -> Optional.empty());
    questions.close();
    assertFalse(environmentOf(environment, "fetch").containsKey("SSH_ASKPASS"));
  }

  @Test
  void aSocketThatCannotBeMadeIsNoFailure() throws Exception {
    Path far = Files.createDirectories(directory.resolve("a".repeat(120)));
    Questions unreachable = new Questions(far);
    unreachable.askWith(_ -> Optional.empty());

    assertFalse(
        environmentOf(GitEnvironment.inherited().with(unreachable), "fetch")
            .containsKey("SSH_ASKPASS"));
  }

  // --- The socket ---------------------------------------------------------------

  private QuestionRun begin() throws IOException {
    return new QuestionRun(questions, new QuestionFiles(data.resolve("ask")), Path.of("/none"));
  }

  private static Map<String, String> variables(QuestionRun run) {
    Map<String, String> variables = new HashMap<>();
    run.addTo(variables);
    return variables;
  }

  private static SocketChannel connect(QuestionRun run) throws IOException {
    return SocketChannel.open(UnixDomainSocketAddress.of(variables(run).get(Exchange.SOCKET)));
  }

  /** What the program reads: nothing for -1 in place of a length, or for the end. */
  private static Optional<String> reply(SocketChannel channel) throws IOException {
    ByteBuffer all = ByteBuffer.allocate(1000);
    while (channel.read(all) >= 0) {
      // To the end.
    }
    all.flip();
    int length = all.hasRemaining() ? all.getInt() : -1;
    return length < 0
        ? Optional.empty()
        : Optional.of(StandardCharsets.UTF_8.decode(all.slice(4, length)).toString());
  }

  private static Optional<String> ask(QuestionRun run, String word, String text)
      throws IOException {
    try (SocketChannel channel = connect(run)) {
      Exchange.ask(channel, new Exchange.Request(word, "", text));
      return reply(channel);
    }
  }

  @Test
  void aWrongWordIsRefusedAndCounted() throws Exception {
    List<Question> asked = new CopyOnWriteArrayList<>();
    questions.askWith(question -> {
      asked.add(question);
      return text(MARKER);
    });
    try (QuestionRun run = begin();
        QuestionRun other = begin()) {
      String word = variables(run).get(Exchange.WORD);

      assertEquals(Optional.empty(), ask(run, "", "a"));
      assertEquals(Optional.empty(), ask(run, word.substring(1), "a"));
      assertEquals(Optional.empty(), ask(other, word, "a"));
      assertEquals(3, questions.refused());
      assertEquals(List.of(), asked);

      assertEquals(Optional.of(MARKER), ask(run, word, "a"));
      assertEquals(3, questions.refused());
      assertEquals(3, logged.size(), logged::toString);
      assertTrue(logged.stream().noneMatch(line -> line.contains(word) || line.contains(MARKER)));
    }
  }

  @Test
  void aQuestionIsWithdrawnWhenTheProgramIsGone() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch withdrawn = new CountDownLatch(1);
    questions.askWith(question -> {
      if (question.text().equals("next")) {
        return text("b");
      }
      asked.countDown();
      try {
        new CountDownLatch(1).await();
        return Optional.empty();
      } finally {
        withdrawn.countDown();
      }
    });
    try (QuestionRun run = begin()) {
      String word = variables(run).get(Exchange.WORD);
      try (SocketChannel channel = connect(run)) {
        Exchange.ask(channel, new Exchange.Request(word, "none", "Touch the key"));
        assertTrue(asked.await(10, TimeUnit.SECONDS));
      }
      assertTrue(withdrawn.await(10, TimeUnit.SECONDS));

      assertEquals(Optional.of("b"), ask(run, word, "next"));
    }
  }

  @Test
  void oneThatSaysNothingHoldsUpTheOthersForAShortTimeOnly() throws Exception {
    questions.askWith(_ -> text("b"));
    try (QuestionRun run = begin();
        SocketChannel silent = connect(run)) {
      assertTrue(silent.isConnected());
      String word = variables(run).get(Exchange.WORD);

      assertEquals(
          Optional.of("b"),
          assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ask(run, word, "a")));
    }
  }

  @Test
  void whatIsNoQuestionIsNoAnswerAndTheNextOneIsServed() throws Exception {
    questions.askWith(_ -> text("b"));
    try (QuestionRun run = begin()) {
      try (SocketChannel channel = connect(run)) {
        channel.write(ByteBuffer.wrap(new byte[] {127, 0, 0, 0, 1}));
        assertEquals(-1, channel.read(ByteBuffer.allocate(1)));
      }
      assertEquals(Optional.of("b"), ask(run, variables(run).get(Exchange.WORD), "a"));
    }
  }

  @Test
  void anAskerThatFailsIsNoAnswer() throws Exception {
    questions.askWith(_ -> {
      throw new IllegalStateException(MARKER);
    });
    try (QuestionRun run = begin()) {
      assertEquals(Optional.empty(), ask(run, variables(run).get(Exchange.WORD), "a"));
    }
    assertTrue(logged.stream().noneMatch(line -> line.contains(MARKER)));
  }

  @Test
  void closingWithdrawsWhatIsAskedAndDeletesTheSocket() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    questions.askWith(_ -> {
      asked.countDown();
      new CountDownLatch(1).await();
      return Optional.empty();
    });
    QuestionRun run = questions.begin().orElseThrow();
    try (SocketChannel channel = connect(run)) {
      Exchange.ask(
          channel, new Exchange.Request(variables(run).get(Exchange.WORD), "", "Password: "));
      assertTrue(asked.await(10, TimeUnit.SECONDS));

      assertTimeoutPreemptively(Duration.ofSeconds(10), questions::close);

      assertTrue(channel.read(ByteBuffer.allocate(4)) != 0);
    }
    assertEquals(List.of(), sockets());
    assertThrows(IOException.class, () -> connect(run));
  }

  @Test
  void asksOneQuestionAtATime() throws Exception {
    List<String> events = new CopyOnWriteArrayList<>();
    questions.askWith(question -> {
      events.add("begin");
      Thread.sleep(200);
      events.add("end");
      return text("a");
    });
    try (QuestionRun one = begin();
        QuestionRun two = begin()) {
      List<CompletableFuture<Void>> all = new ArrayList<>();
      for (QuestionRun run : List.of(one, two)) {
        all.add(
            CompletableFuture.runAsync(() -> {
              try {
                ask(run, variables(run).get(Exchange.WORD), "a");
              } catch (IOException e) {
                throw new AssertionError(e);
              }
            }));
      }
      for (CompletableFuture<Void> each : all) {
        each.get(10, TimeUnit.SECONDS);
      }
    }
    assertEquals(List.of("begin", "end", "begin", "end"), events);
  }

  // --- Small parts --------------------------------------------------------------

  @Test
  void theKindIsThatOfSshOrOfItsWords() {
    assertEquals(Kind.SECRET, Questions.kindOf("", PASSPHRASE));
    assertEquals(Kind.SECRET, Questions.kindOf("", "Password for 'https://a@example.invalid': "));
    assertEquals(Kind.TEXT, Questions.kindOf("", "Username for 'https://example.invalid': "));
    assertEquals(Kind.CONFIRM, Questions.kindOf("", HOST));
    assertEquals(Kind.CONFIRM, Questions.kindOf("confirm", "Allow use of key?"));
    assertEquals(Kind.NOTICE, Questions.kindOf("none", "Confirm user presence for key"));
  }

  @Test
  void thePackagedApplicationHasALauncherBesideItsOwn() throws IOException {
    QuestionFiles files = new QuestionFiles(data.resolve("ask"));
    Map<String, String> packaged =
        Map.of("jpackage.app-path", directory.resolve("orgami").toString(), "java.class.path", "a");

    assertEquals(Optional.empty(), Questions.helper(files, packaged::get));

    Path launcher = Files.createFile(directory.resolve("orgami-askpass"));
    assertTrue(launcher.toFile().setExecutable(true));
    assertEquals(Optional.of(launcher), Questions.helper(files, packaged::get));
    assertFalse(Files.exists(data.resolve("ask")));
    // The plain JVM of an image has no class path.
    assertEquals(Optional.empty(), Questions.helper(files, Map.of("java.home", "/j")::get));
  }

  @Test
  void theScriptOfABuildQuotesEveryPath() throws IOException {
    Map<String, String> build =
        Map.of("java.home", "/a j'dk", "jdk.module.path", "/m 1.jar", "java.class.path", "/c.jar");

    Path script =
        Questions.helper(new QuestionFiles(data.resolve("ask")), build::get).orElseThrow();

    String text = Files.readString(script);
    assertTrue(text.contains("exec '/a j'\\''dk/bin/java' "), text);
    assertTrue(text.contains(" '-cp' '/m 1.jar:/c.jar' 'orgami.engine.askpass.Main' \"$@\""), text);
  }
}
