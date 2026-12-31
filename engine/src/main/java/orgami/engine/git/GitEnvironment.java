package orgami.engine.git;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Where git finds its program and the agent of ssh. An application started from the Finder has a
 * short {@code PATH} and nothing of what the start files of the shell export: with {@link
 * Source#SHELL}, the user's login shell is asked for it.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>The shell is started once at most for an instance, when git is first needed, and is ended
 *       after a limit of time. What it said is kept.
 *   <li>Only the variables of {@link #KEPT} are taken from it, and none is written to a log. Those
 *       that it does not have stay as orgami inherited them.
 *   <li>A shell that is missing, fails or takes too long leaves everything as inherited.
 * </ul>
 *
 * <p>May be shared by threads. The first use may take some seconds: never on the thread of the
 * interface.
 */
public final class GitEnvironment {
  /** Where the variables come from. */
  public enum Source {
    /** From the login shell of the user. The same as {@link #INHERIT} on Windows. */
    SHELL,
    /** From what started orgami. No shell is ever started. */
    INHERIT
  }

  /** How asking the shell ended. */
  public enum Outcome {
    /** The shell answered. */
    READ,
    /** {@code SHELL} names no program. */
    NO_SHELL,
    /** The shell cannot be started, or ended without an answer. */
    FAILED,
    /** The shell took too long and was ended. */
    TIMED_OUT,
    /** No shell was to be asked. */
    INHERITED
  }

  /**
   * What the shell said.
   *
   * @param variables some of {@link #KEPT}; empty unless the outcome is {@link Outcome#READ}
   */
  public record Reading(Outcome outcome, Map<String, String> variables) {
    public Reading {
      Objects.requireNonNull(outcome);
      variables = Map.copyOf(variables);
    }

    private Reading(Outcome outcome) {
      this(outcome, Map.of());
    }

    /** Shows no value: they are the user's. */
    @Override
    public String toString() {
      return "Reading[outcome=" + outcome + ", variables=" + variables.size() + "]";
    }
  }

  /** All that is taken from the shell. */
  public static final List<String> KEPT =
      List.of(
          "PATH",
          "SSH_AUTH_SOCK",
          "SSH_AGENT_PID",
          "GIT_SSH",
          "GIT_SSH_COMMAND",
          "GIT_ASKPASS",
          "SSH_ASKPASS",
          "GIT_CONFIG_GLOBAL",
          "XDG_CONFIG_HOME",
          "GNUPGHOME");

  private static final Log LOG = Log.of(GitEnvironment.class);

  private static final Duration LIMIT = Duration.ofSeconds(5);

  /** How long the shell has to end after its answer, or once it is told to. */
  private static final Duration GRACE = Duration.ofMillis(500);

  /** Start files may write something too. */
  private static final int MAX_OUTPUT = 4 * 1024 * 1024;

  private final Source source;
  private final Optional<Path> executable;
  private final Optional<String> shell;
  private final Duration limit;
  private final Optional<Questions> questions;

  /** Null until the shell was asked. */
  private Reading reading;

  /**
   * @param executable the git to run, a whole path; empty for the first one of the {@code PATH}
   */
  public GitEnvironment(Source source, Optional<Path> executable) {
    this(
        inForce(source, File.separatorChar == '\\', System.getenv("TERM") != null),
        executable,
        Optional.ofNullable(System.getenv("SHELL")),
        LIMIT);
  }

  /**
   * One that asks this shell, whatever has started orgami, and not that of the user.
   *
   * @param shell a program that takes what a login shell takes
   */
  public static GitEnvironment of(Path shell, Optional<Path> executable) {
    return new GitEnvironment(Source.SHELL, executable, Optional.of(shell.toString()), LIMIT);
  }

  /**
   * Where the environment comes from on this machine. No shell is asked on Windows, nor when orgami
   * was itself started from a terminal: it then has the environment of a shell already, and an
   * interactive shell started below a terminal can take that terminal for itself.
   */
  static Source inForce(Source asked, boolean windows, boolean terminal) {
    return windows || terminal ? Source.INHERIT : asked;
  }

  /** For the tests, which never start the shell of the user. */
  GitEnvironment(Source source, Optional<Path> executable, Optional<String> shell, Duration limit) {
    this(source, executable, shell, limit, Optional.empty());
  }

  private GitEnvironment(
      Source source,
      Optional<Path> executable,
      Optional<String> shell,
      Duration limit,
      Optional<Questions> questions) {
    this.source = Objects.requireNonNull(source);
    this.executable = Objects.requireNonNull(executable);
    this.shell = Objects.requireNonNull(shell);
    this.limit = Objects.requireNonNull(limit);
    this.questions = Objects.requireNonNull(questions);
  }

  /** Everything as orgami got it. */
  public static GitEnvironment inherited() {
    return new GitEnvironment(Source.INHERIT, Optional.empty());
  }

  /**
   * The same, where ssh and git can ask the user something during a run. To be made before the
   * first use: the shell is asked again.
   */
  public GitEnvironment with(Questions questions) {
    return new GitEnvironment(source, executable, shell, limit, Optional.of(questions));
  }

  /** What asks the user, if something does. */
  public Optional<Questions> questions() {
    return questions;
  }

  /**
   * Opens the questions of one run of git, which the caller closes; empty if there are none, or if
   * the environment in force has a program of the user's own for them.
   */
  Optional<QuestionRun> asking() {
    if (questions.isEmpty()
        || Questions.hasOwn(System.getenv())
        || Questions.hasOwn(reading().variables())) {
      return Optional.empty();
    }
    return questions.get().begin();
  }

  /**
   * What the shell said; asks it if that was not done. If the thread is interrupted meanwhile, the
   * interruption stays set, and the next call asks again.
   */
  public synchronized Reading reading() {
    if (reading != null) {
      return reading;
    }
    if (source == Source.INHERIT) {
      reading = new Reading(Outcome.INHERITED);
      return reading;
    }
    long start = System.nanoTime();
    Reading answer;
    try {
      Optional<Path> program = shell.flatMap(GitEnvironment::program);
      answer = program.isPresent() ? ask(program.get()) : new Reading(Outcome.NO_SHELL);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new Reading(Outcome.FAILED);
    }
    LOG.info(
        "environment of the shell: {0}, {1} variables, {2}",
        LogValue.code(answer.outcome()),
        LogValue.number(answer.variables().size()),
        LogValue.duration(Duration.ofNanos(System.nanoTime() - start)));
    reading = answer;
    return answer;
  }

  /**
   * The git that runs: the one given, or the first of the {@code PATH} in force; empty if there is
   * none. May ask the shell, as {@link #reading()} does.
   */
  public Optional<Path> program() {
    if (executable.isPresent()) {
      return executable.filter(path -> SearchPath.isProgram(path.toString()));
    }
    String path = reading().variables().getOrDefault("PATH", System.getenv("PATH"));
    return SearchPath.find("git", path).map(Path::of);
  }

  /** The first word of a command: a name for the search path, or a whole path. */
  String word() {
    return executable.map(Path::toString).orElse("git");
  }

  /** Puts what the shell said over what is there. */
  void addTo(Map<String, String> environment) {
    environment.putAll(reading().variables());
  }

  private static Optional<Path> program(String file) {
    return SearchPath.isProgram(file) ? Optional.of(Path.of(file)) : Optional.empty();
  }

  private Reading ask(Path program) throws InterruptedException {
    String mark = "orgami-" + UUID.randomUUID();
    ProcessBuilder builder =
        new ProcessBuilder(program.toString(), "-l", "-i", "-c", command(mark))
            .redirectError(ProcessBuilder.Redirect.DISCARD);
    File home = new File(System.getProperty("user.home", ""));
    if (home.isDirectory()) {
      builder.directory(home);
    }
    Process process;
    try {
      process = builder.start();
    } catch (IOException e) {
      return new Reading(Outcome.FAILED);
    }
    try {
      process.getOutputStream().close();
    } catch (IOException e) {
      // It has ended already.
    }
    Answer answer = new Answer(process.getInputStream(), mark);
    try {
      if (!answer.ended.await(limit.toNanos(), TimeUnit.NANOSECONDS)) {
        end(process);
        return new Reading(Outcome.TIMED_OUT);
      }
      // The start files may have left an agent behind, which has to live: only the shell is ended.
      if (!process.waitFor(GRACE.toNanos(), TimeUnit.NANOSECONDS)) {
        process.destroyForcibly();
      }
    } catch (InterruptedException e) {
      end(process);
      throw e;
    }
    return answer
        .fields()
        .map(fields -> new Reading(Outcome.READ, kept(fields)))
        .orElseGet(() -> new Reading(Outcome.FAILED));
  }

  /**
   * The line for the shell. Shells differ in how they show their variables, so a {@code sh} does
   * it, which has what the shell exports and nothing else. Everything stands between single
   * quotation marks, which zsh, bash and fish read alike as long as there is none inside. A NUL
   * character ends each field, since a value may hold a line break.
   */
  private static String command(String mark) {
    String fields =
        KEPT.stream()
            .map(name ->
                "[ -n \"${" + name + "+x}\" ] && printf \"" + name + "=%s\\0\" \"$" + name + "\"; ")
            .collect(Collectors.joining());
    return "/bin/sh -c 'printf \"%s\\0\" \""
        + mark
        + "\"; "
        + fields
        + "printf \"%s\\0\" \""
        + mark
        + "\"'";
  }

  private static Map<String, String> kept(String fields) {
    Map<String, String> variables = new HashMap<>();
    for (String field : fields.split("\0")) {
      int equals = field.indexOf('=');
      if (equals > 0 && KEPT.contains(field.substring(0, equals))) {
        variables.put(field.substring(0, equals), field.substring(equals + 1));
      }
    }
    return variables;
  }

  /** Ends the shell and what it has started. An interactive shell ignores being asked. */
  private static void end(Process process) {
    List<ProcessHandle> all =
        Stream.concat(process.descendants(), Stream.of(process.toHandle())).toList();
    all.forEach(ProcessHandle::destroy);
    try {
      process.waitFor(GRACE.toNanos(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    all.forEach(ProcessHandle::destroyForcibly);
  }

  /** Reads until the second mark: what a start file leaves behind may keep the output open. */
  private static final class Answer {
    private final CountDownLatch ended = new CountDownLatch(1);
    private final String mark;
    private volatile String fields;

    Answer(InputStream stream, String mark) {
      this.mark = mark + "\0";
      Thread.ofPlatform().daemon().name("shell-output").start(() -> read(stream));
    }

    /** What is between the marks; empty if they are not there. */
    Optional<String> fields() {
      return Optional.ofNullable(fields);
    }

    private void read(InputStream stream) {
      ByteArrayOutputStream kept = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      try (stream) {
        for (int count = stream.read(buffer); count >= 0; count = stream.read(buffer)) {
          if (fields == null && kept.size() < MAX_OUTPUT) {
            kept.write(buffer, 0, count);
            look(kept.toString(StandardCharsets.UTF_8));
          }
        }
      } catch (IOException e) {
        // The shell was ended.
      }
      ended.countDown();
    }

    private void look(String text) {
      int first = text.indexOf(mark);
      int second = first < 0 ? -1 : text.indexOf(mark, first + mark.length());
      if (second >= 0) {
        fields = text.substring(first + mark.length(), second);
        ended.countDown();
      }
    }
  }
}
