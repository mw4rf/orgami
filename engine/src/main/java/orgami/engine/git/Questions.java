package orgami.engine.git;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.askpass.Main;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.QuestionFiles;

/**
 * Has the questions of ssh answered by whoever uses orgami: the passphrase of a key, whether to
 * trust a host seen for the first time. While git runs, {@code SSH_ASKPASS} names a small program
 * ({@link Main}) that hands each question over by a socket and prints the answer. git asks for the
 * name and the password of an address in {@code https} in the same way.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>A question is taken only from what a run of git has started, which knows a random word made
 *       for that run. The word and the socket are of no use once the run has ended.
 *   <li>One question at a time is asked, whatever the number of runs.
 *   <li>An answer is given to the program and to nobody else, and its characters are cleared then.
 *       No question and no answer goes to a log or to a file.
 *   <li>Without {@link #askWith} there is no answer, nor after {@link #close}: ssh then fails, as
 *       it would without these questions.
 * </ul>
 *
 * <p>May be shared by threads.
 */
public final class Questions implements AutoCloseable {
  /** What an answer looks like. */
  public enum Kind {
    /** A text that nobody may read on the screen. */
    SECRET,
    /** A text such as the name of a user. */
    TEXT,
    /** Yes or no. Any answer that is there is a yes. */
    CONFIRM,
    /** Nothing is to be answered: something is said, until it is no longer true. */
    NOTICE
  }

  /**
   * @param text the words of ssh or of git, as they are; may have several lines
   */
  public record Question(Kind kind, String text) {
    public Question {
      Objects.requireNonNull(kind);
      Objects.requireNonNull(text);
    }

    /** Does not show the text: it may name a file, a host or a user. */
    @Override
    public String toString() {
      return "Question[" + kind + "]";
    }
  }

  /** Asks the user. */
  public interface Asker {
    /**
     * Asks and waits, on a thread made for that. An interruption means that nobody waits for the
     * answer any more: what is shown has to go.
     *
     * @return the answer, which is cleared after its use; empty if there is none
     */
    Optional<char[]> ask(Question question) throws InterruptedException;
  }

  /** What ssh can start. */
  interface Helper {
    /** Returns the path of a program; empty if there is none on this system. */
    Optional<Path> program() throws IOException;
  }

  private static final Log LOG = Log.of(Questions.class);

  private static final String LAUNCHER = "orgami-askpass";

  private final QuestionFiles files;
  private final Helper helper;
  private final AtomicInteger refused = new AtomicInteger();

  /** Held while a question is asked. */
  private final ReentrantLock turn = new ReentrantLock(true);

  private volatile Optional<Asker> asker = Optional.empty();

  // Guarded by this.
  private final Set<QuestionRun> runs = new HashSet<>();
  private boolean closed;

  /**
   * Describes the questions of an application. Nothing is made before git runs.
   *
   * @param dataDirectory that of the application, an absolute path; the sockets are in a directory
   *     of it
   */
  public Questions(Path dataDirectory) {
    this(new QuestionFiles(dataDirectory.resolve("ask")));
  }

  private Questions(QuestionFiles files) {
    this(files, () -> helper(files, System::getProperty));
  }

  Questions(QuestionFiles files, Helper helper) {
    this.files = files;
    this.helper = helper;
  }

  /** Has the questions asked by this one from now on, in place of the one before. */
  public void askWith(Asker asker) {
    this.asker = Optional.of(asker);
  }

  /** How many times something without the word of a run has tried to ask. */
  public int refused() {
    return refused.get();
  }

  /** Answers nothing from now on, not even what is being asked. */
  @Override
  public void close() {
    Collection<QuestionRun> open;
    synchronized (this) {
      closed = true;
      open = List.copyOf(runs);
    }
    open.forEach(QuestionRun::close);
  }

  /**
   * Opens a socket for a run of git, which the caller closes when git has ended.
   *
   * @return empty if nobody could answer, or if there is no socket or no program for ssh; that git
   *     runs without questions then is no failure
   */
  Optional<QuestionRun> begin() {
    synchronized (this) {
      if (closed || asker.isEmpty()) {
        return Optional.empty();
      }
    }
    try {
      Optional<Path> program = helper.program();
      if (program.isEmpty()) {
        return Optional.empty();
      }
      QuestionRun run = new QuestionRun(this, files, program.get());
      synchronized (this) {
        if (!closed) {
          runs.add(run);
          return Optional.of(run);
        }
      }
      run.close();
    } catch (IOException | UnsupportedOperationException e) {
      // The path may be too long for a socket.
      LOG.warning("ssh can ask nothing: {0}", LogValue.type(e));
    }
    return Optional.empty();
  }

  synchronized void ended(QuestionRun run) {
    runs.remove(run);
  }

  void refuse() {
    LOG.warning(
        "a question without the word of the run: {0}", LogValue.number(refused.incrementAndGet()));
  }

  /** Asks the user when it is the turn of this question. */
  Optional<char[]> ask(Question question) throws InterruptedException {
    turn.lockInterruptibly();
    try {
      Optional<Asker> now = asker;
      return now.isEmpty() ? Optional.empty() : now.get().ask(question);
    } finally {
      turn.unlock();
    }
  }

  /**
   * Finds what a question wants. ssh says it for some; for others only its words tell, which are
   * the same in every language of the system.
   *
   * @param prompt the variable {@code SSH_ASKPASS_PROMPT}
   */
  static Kind kindOf(String prompt, String text) {
    if (prompt.equals("none")) {
      return Kind.NOTICE;
    }
    // Of a host that is not known, ssh asks "(yes/no)" or "(yes/no/[fingerprint])".
    if (prompt.equals("confirm") || text.contains("(yes/no")) {
      return Kind.CONFIRM;
    }
    return text.startsWith("Username for ") ? Kind.TEXT : Kind.SECRET;
  }

  /**
   * The launcher beside that of the packaged application; from a build, a script over the same Java
   * and the same classes. From a build on Windows there is none, as ssh starts no script.
   */
  static Optional<Path> helper(QuestionFiles files, UnaryOperator<String> properties)
      throws IOException {
    String application = properties.apply("jpackage.app-path");
    if (application != null) {
      Path launcher = Path.of(application);
      String extension = launcher.getFileName().toString().endsWith(".exe") ? ".exe" : "";
      return Optional.of(launcher.resolveSibling(LAUNCHER + extension)).filter(Files::isExecutable);
    }
    // The program needs no module but java.base, so modules may be read as a class path.
    String classes =
        Stream.of("jdk.module.path", "java.class.path")
            .map(properties)
            .filter(path -> path != null && !path.isEmpty())
            .collect(Collectors.joining(File.pathSeparator));
    if (File.separatorChar == '\\' || classes.isEmpty()) {
      return Optional.empty();
    }
    List<String> command =
        new ArrayList<>(
            List.of(
                Path.of(properties.apply("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=true",
                "-XX:+UseSerialGC",
                "-XX:TieredStopAtLevel=1",
                "-Xmx32m",
                "-cp",
                absolute(classes),
                Main.class.getName()));
    return Optional.of(
        files.script(
            "#!/bin/sh\nexec "
                + command.stream().map(Questions::quoted).collect(Collectors.joining(" "))
                + " \"$@\"\n"));
  }

  /** git starts ssh in another directory. */
  private static String absolute(String classes) {
    return Stream.of(classes.split(File.pathSeparator))
        .filter(path -> !path.isEmpty())
        .map(path -> Path.of(path).toAbsolutePath().toString())
        .collect(Collectors.joining(File.pathSeparator));
  }

  private static String quoted(String word) {
    return "'" + word.replace("'", "'\\''") + "'";
  }

  /** Whether the user has a program of their own for the questions, which is then left alone. */
  static boolean hasOwn(Map<String, String> environment) {
    return environment.containsKey("SSH_ASKPASS") || environment.containsKey("GIT_ASKPASS");
  }
}
