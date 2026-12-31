package orgami.engine.git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import orgami.engine.git.GitEnvironment.Outcome;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Looks at all that an exchange with the remote needs, one thing after the other, and says of each
 * whether it holds.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>It changes nothing: only commands that read are run, without the optional locks of git.
 *   <li>The remote is asked once, and never again by itself.
 *   <li>What git says goes to the caller, to be shown, and is in no log and no exception.
 * </ul>
 *
 * <p>It takes as long as the shell, git and the network take: never on the thread of the interface.
 */
public final class ConnectionCheck {
  /** What is looked at, in this order. */
  public enum Item {
    /** Git is there and is recent enough. */
    GIT,
    /** The search path and the agent of ssh are those of the terminal. */
    ENVIRONMENT,
    /** The folder is the top of a repository. */
    REPOSITORY,
    /** The branch follows one of a remote. */
    UPSTREAM,
    /** The remote answers. */
    REMOTE
  }

  /** Why something does not hold. */
  public enum Failure {
    /** The program is not there, or cannot be started. */
    GIT_NOT_FOUND,
    /** Git cannot rehearse a merge, for which it needs to be 2.38. The rest is looked at. */
    OLD_GIT,

    /** No login shell is known; the environment is the one of orgami. */
    NO_SHELL,
    /** The login shell gave no answer; the environment is the one of orgami. */
    SHELL_FAILED,
    /** The login shell took too long; the environment is the one of orgami. */
    SHELL_TIMED_OUT,

    /** The path is not a whole one, or no directory is there. */
    NO_DIRECTORY,
    /** Neither the directory nor one above it is a repository. */
    NO_REPOSITORY,
    /** A repository without working files. */
    BARE_REPOSITORY,
    /** The directory is a part of a larger repository. The rest is looked at. */
    INSIDE_ANOTHER_REPOSITORY,

    /** A commit is checked out in place of a branch. */
    NO_BRANCH,
    /** The repository has no remote: its versions are on this machine only. */
    NO_REMOTE,
    /** There is a remote, and the branch follows none of its branches. */
    NO_UPSTREAM,

    /** The host has another key than the one that is known of it. */
    HOST_CHANGED,
    /** Nobody has confirmed the key of the host yet. */
    HOST_NOT_KNOWN,
    /** The agent that holds the keys did not answer, or did not sign. */
    AGENT_SILENT,
    /** The key has a passphrase, and nobody could be asked for it. */
    PASSPHRASE_NEEDED,
    /** The host accepts none of the keys. */
    NO_KEY_ACCEPTED,
    /** An address of the web wants a name and a password, which were not given or not accepted. */
    NOT_SIGNED_IN,
    /** The name of the host is not found: a mistake in it, or no network. */
    NAME_NOT_FOUND,
    /** No answer in time. */
    NO_ANSWER,
    /** The repository is not on the host, or this user may not see it. */
    REMOTE_REPOSITORY_REFUSED,
    /** The remote answers, and has no branch yet. */
    REMOTE_EMPTY,

    /** Another reason, which the details give if git said one. */
    OTHER
  }

  /** What is known of an item. */
  public sealed interface State {
    record Holds() implements State {}

    record Fails(Failure failure) implements State {
      public Fails {
        Objects.requireNonNull(failure);
      }
    }

    /** One before it failed, without which this one cannot be looked at. */
    record NotReached() implements State {}
  }

  /**
   * @param details what git says of a failure, to be shown and nothing else; empty if it says
   *     nothing
   */
  public record Line(Item item, State state, String details) {
    public Line {
      Objects.requireNonNull(item);
      Objects.requireNonNull(state);
      Objects.requireNonNull(details);
    }

    /** Returns why it does not hold; empty if it holds or was not looked at. */
    public Optional<Failure> failure() {
      return state instanceof State.Fails(Failure failure)
          ? Optional.of(failure)
          : Optional.empty();
    }

    /** Without the details. */
    @Override
    public String toString() {
      return "Line[" + item + ", " + state + "]";
    }
  }

  /**
   * What was found.
   *
   * @param lines one for each {@link Item}, in their order
   * @param directory the one that was asked about
   * @param program the git that runs
   * @param version that of this git
   * @param environment how asking the shell ended
   * @param top the top of the working tree
   * @param upstream the short name of the branch followed
   */
  public record Report(
      List<Line> lines,
      Path directory,
      Optional<Path> program,
      Optional<GitVersion> version,
      Outcome environment,
      Optional<Path> top,
      Optional<String> upstream) {
    public Report {
      lines = List.copyOf(lines);
    }

    public Line line(Item item) {
      return lines.get(item.ordinal());
    }

    /** Whether everything holds. */
    public boolean isGood() {
      return lines.stream().allMatch(line -> line.state() instanceof State.Holds);
    }

    /** Without names and paths. */
    @Override
    public String toString() {
      return "Report" + lines;
    }
  }

  /** A failure of the remote, and any of the texts by which it is known, in lower case. */
  record Row(Failure failure, List<String> texts) {}

  /**
   * How ssh, git and the known hosts of repositories say it under {@code LC_ALL=C}. The first row
   * that fits is the one that counts: after most of these ssh goes on, and ends with the words of
   * {@link Failure#NO_KEY_ACCEPTED}.
   */
  static final List<Row> ROWS =
      List.of(
          new Row(Failure.HOST_CHANGED, List.of("remote host identification has changed")),
          new Row(Failure.HOST_NOT_KNOWN, List.of("host key verification failed")),
          new Row(
              Failure.AGENT_SILENT,
              List.of(
                  "agent refused operation",
                  "communication with agent failed",
                  "error connecting to agent",
                  "could not open a connection to your authentication agent")),
          new Row(
              Failure.PASSPHRASE_NEEDED,
              List.of("enter passphrase", "incorrect passphrase", "ssh_askpass:")),
          new Row(Failure.NO_KEY_ACCEPTED, List.of("permission denied (")),
          new Row(
              Failure.NOT_SIGNED_IN,
              List.of(
                  "could not read username",
                  "could not read password",
                  "authentication failed",
                  "terminal prompts disabled")),
          new Row(Failure.NAME_NOT_FOUND, List.of("could not resolve host")),
          new Row(
              Failure.NO_ANSWER,
              List.of(
                  "connection timed out",
                  "operation timed out",
                  "network is unreachable",
                  "no route to host")),
          new Row(
              Failure.REMOTE_REPOSITORY_REFUSED,
              List.of(
                  "repository not found",
                  "does not appear to be a git repository",
                  "access denied")));

  private static final Log LOG = Log.of(ConnectionCheck.class);

  private static final Duration LOCAL = Duration.ofSeconds(30);
  private static final Duration NETWORK = Duration.ofSeconds(15);

  /** What git answers with {@code --exit-code} when the remote has no such reference. */
  private static final int NONE_FOUND = 2;

  /** After one of them the next items can still be looked at. */
  private static final Set<Failure> GOES_ON =
      Set.of(Failure.OLD_GIT, Failure.INSIDE_ANOTHER_REPOSITORY);

  private static final int MAX_DETAILS = 4000;

  /** User names and passwords in an address. */
  private static final Pattern CREDENTIALS = Pattern.compile("(?<=://)[^/\\s]*@");

  private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\n]]");

  private final Function<Path, GitProcess> runner;
  private final Path directory;
  private final GitEnvironment environment;
  private final Duration network;

  private final List<Line> lines = new ArrayList<>();
  private Optional<GitVersion> version = Optional.empty();
  private Optional<Path> top = Optional.empty();
  private Optional<String> upstream = Optional.empty();
  private Optional<String> remote = Optional.empty();

  /**
   * @param runner makes what runs git in a directory
   * @param directory the one that is to be a repository
   * @param environment the one that the runner uses
   */
  private ConnectionCheck(
      Function<Path, GitProcess> runner,
      Path directory,
      GitEnvironment environment,
      Duration network) {
    this.runner = Objects.requireNonNull(runner);
    this.directory = Objects.requireNonNull(directory);
    this.environment = Objects.requireNonNull(environment);
    this.network = network;
  }

  /**
   * Looks at everything, and returns when that is done.
   *
   * @param runner makes what runs git in a directory
   * @param directory the one that is to be a repository
   * @param environment the one that the runner uses
   * @throws InterruptedException if the thread is interrupted; git is ended then
   */
  public static Report run(
      Function<Path, GitProcess> runner, Path directory, GitEnvironment environment)
      throws InterruptedException {
    return run(runner, directory, environment, NETWORK);
  }

  /**
   * @param network how long the remote may take
   */
  static Report run(
      Function<Path, GitProcess> runner,
      Path directory,
      GitEnvironment environment,
      Duration network)
      throws InterruptedException {
    return new ConnectionCheck(runner, directory, environment, network).look();
  }

  private Report look() throws InterruptedException {
    Outcome read = environment.reading().outcome();
    if (Thread.interrupted()) {
      throw new InterruptedException();
    }
    boolean git = add(Item.GIT, true, this::git);
    add(Item.ENVIRONMENT, true, () -> shell(read));
    boolean repository = add(Item.REPOSITORY, git, this::repository);
    boolean followed = add(Item.UPSTREAM, repository, this::upstream);
    add(Item.REMOTE, followed, this::remote);
    return new Report(lines, directory, environment.program(), version, read, top, upstream);
  }

  /** What looking at one item gives: nothing if it holds. */
  private interface Look {
    Optional<Problem> look() throws GitException;
  }

  private record Problem(Failure failure, String details) {}

  private static Optional<Problem> problem(Failure failure) {
    return Optional.of(new Problem(failure, ""));
  }

  private static Optional<Problem> problem(Failure failure, GitProcess.Answer answer) {
    return Optional.of(new Problem(failure, details(answer.errors())));
  }

  /** Adds the line of an item, and returns whether the next one can be looked at. */
  private boolean add(Item item, boolean reached, Look look) throws InterruptedException {
    if (!reached) {
      lines.add(new Line(item, new State.NotReached(), ""));
      return false;
    }
    Optional<Problem> problem;
    try {
      problem = look.look();
    } catch (GitException e) {
      problem =
          switch (e.kind()) {
            case INTERRUPTED -> throw new InterruptedException();
            case GIT_NOT_FOUND -> problem(Failure.GIT_NOT_FOUND);
            case TIMEOUT -> problem(item == Item.REMOTE ? Failure.NO_ANSWER : Failure.OTHER);
            case UNREADABLE_ANSWER -> problem(Failure.OTHER);
          };
    }
    if (problem.isEmpty()) {
      lines.add(new Line(item, new State.Holds(), ""));
      return true;
    }
    Failure failure = problem.get().failure();
    LOG.info("connection: {0}: {1}", LogValue.code(item), LogValue.code(failure));
    lines.add(new Line(item, new State.Fails(failure), problem.get().details()));
    return GOES_ON.contains(failure);
  }

  private Optional<Problem> git() throws GitException {
    // The version does not depend on the directory, which may not be there.
    Path place = directory;
    while (place != null && !Files.isDirectory(place)) {
      place = place.getParent();
    }
    GitProcess.Answer answer =
        runner
            .apply(place == null ? Path.of(System.getProperty("user.home")) : place)
            .run(LOCAL, List.of("version"));
    // The stand-in for git on a Mac without the command line tools.
    if (answer.errors().contains("xcode-select:") || answer.errors().contains("xcrun: error:")) {
      return problem(Failure.GIT_NOT_FOUND, answer);
    }
    version = GitVersion.parse(answer.output());
    if (answer.exitCode() != 0 || version.isEmpty()) {
      return problem(Failure.OTHER, answer);
    }
    return version.get().rehearsesMerges() ? Optional.empty() : problem(Failure.OLD_GIT);
  }

  private static Optional<Problem> shell(Outcome outcome) {
    return switch (outcome) {
      case READ, INHERITED -> Optional.empty();
      case NO_SHELL -> problem(Failure.NO_SHELL);
      case FAILED -> problem(Failure.SHELL_FAILED);
      case TIMED_OUT -> problem(Failure.SHELL_TIMED_OUT);
    };
  }

  private Optional<Problem> repository() throws GitException {
    if (!directory.isAbsolute() || !Files.isDirectory(directory)) {
      return problem(Failure.NO_DIRECTORY);
    }
    return switch (Repository.find(runner, directory)) {
      case Repository.Search.Found(Repository found) -> {
        try (found) {
          top = Optional.of(found.top());
          yield isTop(found.top()) ? Optional.empty() : problem(Failure.INSIDE_ANOTHER_REPOSITORY);
        }
      }
      case Repository.Search.None(Repository.Reason reason) ->
          switch (reason) {
            case NO_GIT -> problem(Failure.GIT_NOT_FOUND);
            case NOT_A_REPOSITORY -> problem(Failure.NO_REPOSITORY);
            case BARE -> problem(Failure.BARE_REPOSITORY);
            // Asked again for its words: that the folder is another user's, for example.
            case UNREADABLE_ANSWER ->
                problem(Failure.OTHER, read(directory, "rev-parse", "--show-toplevel"));
          };
    };
  }

  private boolean isTop(Path found) {
    try {
      return Files.isSameFile(found, directory);
    } catch (IOException e) {
      return false;
    }
  }

  private Optional<Problem> upstream() throws GitException {
    Path place = top.orElseThrow();
    RepositoryState state;
    switch (Repository.find(runner, place)) {
      case Repository.Search.Found(Repository found) -> {
        try (found) {
          state = found.state(List.of());
        }
      }
      case Repository.Search.None _ -> {
        return problem(Failure.OTHER);
      }
    }
    if (state.branch().isEmpty()) {
      return problem(Failure.NO_BRANCH);
    }
    if (state.upstream().isEmpty()) {
      GitProcess.Answer remotes = read(place, "remote");
      return problem(remotes.output().isBlank() ? Failure.NO_REMOTE : Failure.NO_UPSTREAM);
    }
    GitProcess.Answer name =
        read(place, "config", "--get", "branch." + state.branch().get() + ".remote");
    if (name.exitCode() != 0 || name.output().isBlank()) {
      return problem(Failure.OTHER, name);
    }
    // A branch can follow another one of the same repository.
    if (name.output().strip().equals(".")) {
      return problem(Failure.NO_UPSTREAM);
    }
    upstream = state.upstream();
    remote = Optional.of(name.output().strip());
    return Optional.empty();
  }

  private Optional<Problem> remote() throws GitException {
    GitProcess.Answer answer =
        runner
            .apply(top.orElseThrow())
            .run(
                network,
                List.of("ls-remote", "--exit-code", "--heads", "--", remote.orElseThrow()));
    return switch (answer.exitCode()) {
      case 0 -> Optional.empty();
      case NONE_FOUND -> problem(Failure.REMOTE_EMPTY);
      default -> problem(failure(answer.errors()), answer);
    };
  }

  private GitProcess.Answer read(Path place, String... command) throws GitException {
    List<String> arguments = new ArrayList<>(List.of("--no-optional-locks"));
    arguments.addAll(List.of(command));
    return runner.apply(place).run(LOCAL, arguments);
  }

  /** Reads why the remote did not answer. */
  static Failure failure(String errors) {
    String text = errors.toLowerCase(Locale.ROOT);
    return ROWS.stream()
        .filter(row -> row.texts().stream().anyMatch(text::contains))
        .findFirst()
        .map(Row::failure)
        .orElse(Failure.OTHER);
  }

  /** The words of git for the window, without a password that an address may hold. */
  private static String details(String errors) {
    String text =
        CONTROL
            .matcher(CREDENTIALS.matcher(errors.replace("\r\n", "\n")).replaceAll("***@"))
            .replaceAll(" ")
            .strip();
    return text.length() <= MAX_DETAILS ? text : text.substring(0, MAX_DETAILS) + "…";
  }
}
