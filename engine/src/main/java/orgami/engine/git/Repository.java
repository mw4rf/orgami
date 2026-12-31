package orgami.engine.git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import orgami.engine.query.LetterForms;
import orgami.orgcore.text.Utf8;

/**
 * Reads a git repository that has a working tree. Nothing here changes a file, the index or
 * anything else of the repository, and git is told not to refresh the index by the way.
 *
 * <p>A {@link Path} given here is absolute, or relative to the top, and must be below the top. A
 * path of a commit is a text as git has it, relative to the top, with {@code /}; {@link
 * #file(String)} makes a file of it. Whatever a name holds, it is a name: neither an option nor a
 * pattern.
 *
 * <p>Every method may be called by any thread, at the same time as any other. Each runs a git of
 * its own, but for {@link #content} and {@link #text}, which share one and wait for their turn. A
 * {@link Listing} belongs to one thread. Each call waits for git, so none belongs on the thread of
 * the interface.
 *
 * <p>A {@link GitException} says that git was not found, took too long, or was ended because the
 * thread was interrupted. {@code UNREADABLE_ANSWER} stands for the rest, a git that failed for a
 * reason that has no name here included. What a method looks for and does not find is no exception.
 *
 * <p>Close it when the repository is not needed any more. That closes no listing: who asked for one
 * closes it.
 */
public final class Repository implements AutoCloseable {
  /** The largest version of a file that is read, in bytes: 32 MiB. */
  public static final int MAX_CONTENT = 32 * 1024 * 1024;

  /**
   * @param command for one that looks at a few things
   * @param walk for one that looks at the whole history, or for the next commit that it finds
   * @param idle after which the git that reads versions is ended
   */
  record Limits(Duration command, Duration walk, Duration idle) {
    static final Limits STANDARD =
        new Limits(Duration.ofSeconds(30), Duration.ofSeconds(120), Duration.ofSeconds(60));
  }

  /** What {@link #find} found. */
  public sealed interface Search {
    /** The directory is in a working tree. */
    record Found(Repository repository) implements Search {}

    /** There is no history to read. */
    record None(Reason reason) implements Search {}
  }

  /** Why a directory has no history to read. */
  public enum Reason {
    /** The program is not there, or cannot be started. */
    NO_GIT,
    /** Neither the directory nor one above it is a working tree, or it is not there. */
    NOT_A_REPOSITORY,
    /** A repository without a working tree. */
    BARE,
    /** Git refuses the repository, or answers what cannot be read. */
    UNREADABLE_ANSWER
  }

  /** How {@link #mentions} compares letters. */
  public enum Letters {
    /** The bytes of the text, as an identifier wants it. */
    EXACT,
    /** {@code É} is {@code é}. */
    ANY_CASE,
    /** {@code é} is {@code e}. */
    ANY_ACCENT,
    /** {@code É} is {@code e}. */
    ANY_CASE_OR_ACCENT;

    public static Letters of(boolean ignoreCase, boolean ignoreAccents) {
      if (ignoreAccents) {
        return ignoreCase ? ANY_CASE_OR_ACCENT : ANY_ACCENT;
      }
      return ignoreCase ? ANY_CASE : EXACT;
    }

    /** The forms that a text is looked for in. */
    public LetterForms forms(String text) {
      return LetterForms.of(
          text,
          this == ANY_CASE || this == ANY_CASE_OR_ACCENT,
          this == ANY_ACCENT || this == ANY_CASE_OR_ACCENT);
    }
  }

  /** What stays in the directory of git while something waits for its end. */
  private static final List<String> UNFINISHED =
      List.of("MERGE_HEAD", "CHERRY_PICK_HEAD", "REVERT_HEAD", "rebase-merge", "rebase-apply");

  private static final Pattern ID = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

  /** Windows takes no longer command than 32767 characters. */
  private static final int MAX_NAMES = 20_000;

  /**
   * They come before every command. The settings of the user that would change the form of an
   * answer, or start another program, do not apply.
   */
  private static final List<String> GLOBAL =
      List.of(
          "--no-optional-locks",
          "--literal-pathspecs",
          "-c",
          "core.fsmonitor=false",
          "-c",
          "log.showSignature=false",
          "-c",
          "log.follow=false",
          "-c",
          "trailer.separators=:",
          "-c",
          "blame.ignoreRevsFile=");

  /**
   * The files of a commit. {@code -c} is for a merge: the files that differ from each parent, and
   * none if there are none. {@code --root} is for the first commit, which adds its files.
   */
  private static final List<String> FILES =
      List.of(
          "-z",
          LogReader.FORMAT,
          "--encoding=UTF-8",
          "--raw",
          "--no-abbrev",
          "-c",
          "-M",
          "--root",
          "--no-ext-diff",
          "--no-textconv",
          "--no-color");

  private final GitProcess git;
  private final Limits limits;
  private final Path top;
  private final Path gitDirectory;
  private final ObjectFormat format;
  private final BlobReader blobs;
  private volatile Optional<GitVersion> version = Optional.empty();
  private volatile Optional<Boolean> composes = Optional.empty();

  private Repository(
      GitProcess git, Limits limits, Path top, Path gitDirectory, ObjectFormat format) {
    this.git = git;
    this.limits = limits;
    this.top = top;
    this.gitDirectory = gitDirectory;
    this.format = format;
    this.blobs =
        new BlobReader(git, command("cat-file", "--batch"), limits.command(), limits.idle());
  }

  /**
   * Looks for the working tree that a directory is in.
   *
   * @param runner makes what runs git in a directory
   * @throws GitException if git takes too long or the thread is interrupted
   */
  public static Search find(Function<Path, GitProcess> runner, Path directory) throws GitException {
    return find(runner, directory, Limits.STANDARD);
  }

  static Search find(Function<Path, GitProcess> runner, Path directory, Limits limits)
      throws GitException {
    if (!Files.isDirectory(directory)) {
      return new Search.None(Reason.NOT_A_REPOSITORY);
    }
    try {
      return look(runner, directory, limits);
    } catch (GitException e) {
      return switch (e.kind()) {
        case GIT_NOT_FOUND -> new Search.None(Reason.NO_GIT);
        case UNREADABLE_ANSWER -> new Search.None(Reason.UNREADABLE_ANSWER);
        case TIMEOUT, INTERRUPTED -> throw e;
      };
    }
  }

  private static Search look(Function<Path, GitProcess> runner, Path directory, Limits limits)
      throws GitException {
    GitProcess here = runner.apply(directory);
    // A path may hold a line break: each is the last thing that its command says.
    GitProcess.Answer kind =
        here.run(
            limits.command(),
            command(
                "rev-parse",
                "--is-bare-repository",
                "--is-inside-work-tree",
                "--show-object-format",
                "--absolute-git-dir"));
    if (kind.exitCode() != 0) {
      return new Search.None(reason(kind.errors()));
    }
    String[] lines = kind.output().split("\n", 4);
    if (lines.length != 4) {
      return new Search.None(Reason.UNREADABLE_ANSWER);
    }
    if (!lines[1].equals("true")) {
      return new Search.None(lines[0].equals("true") ? Reason.BARE : Reason.NOT_A_REPOSITORY);
    }
    Optional<ObjectFormat> format =
        switch (lines[2]) {
          // A git before 2.28 gives the question back, and knows no other format.
          case "sha1", "--show-object-format" -> Optional.of(ObjectFormat.SHA1);
          case "sha256" -> Optional.of(ObjectFormat.SHA256);
          default -> Optional.empty();
        };
    GitProcess.Answer place = here.run(limits.command(), command("rev-parse", "--show-toplevel"));
    if (format.isEmpty() || place.exitCode() != 0) {
      return new Search.None(Reason.UNREADABLE_ANSWER);
    }
    try {
      Path top = Path.of(withoutLineEnd(place.output())).toRealPath();
      Path gitDirectory = Path.of(withoutLineEnd(lines[3]));
      return new Search.Found(
          new Repository(runner.apply(top), limits, top, gitDirectory, format.get()));
    } catch (IOException | InvalidPathException e) {
      return new Search.None(Reason.UNREADABLE_ANSWER);
    }
  }

  private static Reason reason(String errors) {
    if (errors.contains("not a git repository")) {
      return Reason.NOT_A_REPOSITORY;
    }
    // The stand-in for git on a Mac without the command line tools.
    return errors.contains("xcode-select:") || errors.contains("xcrun: error:")
        ? Reason.NO_GIT
        : Reason.UNREADABLE_ANSWER;
  }

  private static String withoutLineEnd(String text) {
    return text.endsWith("\n") ? text.substring(0, text.length() - 1) : text;
  }

  // What does not depend on the commits

  /** The top of the working tree, as a real path. */
  public Path top() {
    return top;
  }

  /** The file that a path of a commit stands for in the working tree, there or not. */
  public Path file(String path) {
    return top.resolve(checked(path));
  }

  /** The version of git, asked once. */
  public GitVersion version() throws GitException {
    Optional<GitVersion> known = version;
    if (known.isEmpty()) {
      known = GitVersion.parse(run(limits.command(), "version").output());
      version = known;
    }
    return known.orElseThrow(Repository::unreadable);
  }

  /** Whether git can merge two commits without touching a file: from 2.38. */
  public boolean rehearsesMerges() throws GitException {
    return version().rehearsesMerges();
  }

  public ObjectFormat objectFormat() {
    return format;
  }

  /**
   * The identifier that this repository gives to a content, taken as the bytes that it would store:
   * where git converts line ends or applies a filter, those of the file are others. Runs nothing.
   */
  public String blobId(byte[] content) {
    return format.blobId(content);
  }

  // Now

  /**
   * Looks at the branch and at some files. A file that is as in the last commit, or that git is
   * told to ignore, is not in the answer.
   *
   * @param files files, not directories; may be none
   */
  public RepositoryState state(Collection<Path> files) throws GitException {
    Map<Path, String> names = new HashMap<>();
    for (Path file : files) {
      names.put(file, name(file));
    }
    List<String> arguments =
        new ArrayList<>(
            List.of(
                "--porcelain=v2",
                "--branch",
                "-z",
                "--no-renames",
                "--ahead-behind",
                names.isEmpty() ? "--untracked-files=no" : "--untracked-files=all",
                "--"));
    // Too many are not named: git looks at all, and the others are left out below.
    if (names.values().stream().mapToLong(String::length).sum() + names.size() <= MAX_NAMES) {
      arguments.addAll(names.values());
    }
    StatusReader status =
        StatusReader.parse(
            run(limits.command(), "status", arguments.toArray(String[]::new)).fields());
    Map<Path, Uncommitted> changed = new HashMap<>();
    names.forEach((file, name) ->
        Optional.ofNullable(status.files().get(name)).ifPresent(kind -> changed.put(file, kind)));
    return new RepositoryState(
        status.head(),
        status.branch(),
        status.upstream(),
        status.ahead(),
        status.behind(),
        UNFINISHED.stream().anyMatch(name -> Files.exists(gitDirectory.resolve(name))),
        changed);
  }

  // Commits by what they stand for

  /** The commit checked out; empty before the first one. */
  public Optional<String> head() throws GitException {
    return commit("HEAD");
  }

  /** The last commit received of the branch followed; empty if none is followed or received. */
  public Optional<String> upstream() throws GitException {
    return commit("@{upstream}");
  }

  private Optional<String> commit(String name) throws GitException {
    GitProcess.Answer answer =
        git.run(limits.command(), command("rev-parse", "--verify", "--quiet", name + "^{commit}"));
    return switch (answer.exitCode()) {
      case 0 -> Optional.of(id(answer.output().strip()));
      case 1 -> Optional.empty();
      default -> throw unreadable();
    };
  }

  /**
   * The commit that this branch was at just before an instant. The commits that a merge brought are
   * not looked at, only the merge. What counts is when a commit was made in its present form, not
   * {@link Commit#instant()}: a rebase makes it anew. Empty if there is none.
   */
  public Optional<String> lastBefore(Instant instant) throws GitException {
    long second = instant.minusNanos(1).getEpochSecond();
    if (second < 0 || head().isEmpty()) {
      return Optional.empty();
    }
    String answer =
        run(
                limits.walk(),
                "rev-list",
                "--max-count=1",
                "--first-parent",
                "--min-age=" + second,
                "HEAD",
                "--")
            .output()
            .strip();
    return answer.isEmpty() ? Optional.empty() : Optional.of(id(answer));
  }

  /** The commit where two histories part; one of them, if there are several; empty if none is. */
  public Optional<String> commonAncestor(String one, String other) throws GitException {
    // The two commits, then their common ancestors, each with a "^".
    for (String line :
        run(limits.walk(), "rev-parse", known(one) + "..." + known(other))
            .output()
            .lines()
            .toList()) {
      if (line.startsWith("^")) {
        return Optional.of(id(line.substring(1)));
      }
    }
    return Optional.empty();
  }

  // The history of a file

  /**
   * The commits that changed a file, newest first, through its renames. A merge is one of them if
   * its file is that of none of its parents. A file that was deleted and made again keeps the
   * versions from before. Each has the identifier of its content, which this method does not read.
   *
   * <p>Git follows one name at a time: what another branch did under the former name, after the
   * rename, is not found.
   */
  public Listing<FileVersion> versions(Path file) throws GitException {
    Listing<FileVersion> versions =
        log(
            following("HEAD", name(file)),
            true,
            commit ->
                commit.files().stream()
                    .map(one -> new FileVersion(commit.commit(), one.change(), one.blob()))
                    .toList());
    return versions.correctedBy(this::withoutCopy);
  }

  private static List<String> following(String from, String name) {
    List<String> arguments = new ArrayList<>(FILES);
    arguments.addAll(List.of("--follow", from, "--", name));
    return arguments;
  }

  /**
   * Git goes on with the versions of another file, still there, that a new file is like: with those
   * of the template that a note was made from. They are not the note's own. What goes on is the
   * file that was renamed in this commit, if there is one, or else the same name.
   */
  private Listing.Turn withoutCopy(LogReader.CommitFiles read) throws GitException {
    Commit commit = read.commit();
    String path = read.files().getFirst().change().path();
    LogReader.ChangedFile file =
        files(commit.id()).stream()
            .filter(one -> one.change().path().equals(path))
            .findFirst()
            .orElseThrow(Repository::unreadable);
    Optional<GitProcess.Running> before = Optional.empty();
    if (!commit.parents().isEmpty()) {
      String name = file.change().formerPath().orElse(path);
      before = Optional.of(start(following(commit.parents().getFirst(), name)));
    }
    return new Listing.Turn(new LogReader.CommitFiles(commit, List.of(file)), before);
  }

  /** The bytes of a file in a commit. */
  public Content content(String commit, String path) throws GitException {
    String name = known(commit) + ":" + checked(path);
    if (path.indexOf('\n') < 0 && !path.endsWith("\r")) {
      return blobs.read(name);
    }
    // The questions are lines, and only a recent git can have them end otherwise.
    Optional<String> id = blob(commit, path);
    return id.isPresent() ? blobs.read(id.get()) : new Content.Absent();
  }

  /** The text of a file in a commit. */
  public TextContent text(String commit, String path) throws GitException {
    return switch (content(commit, path)) {
      case Content.Absent _ -> new TextContent.Absent();
      case Content.TooLarge large -> new TextContent.TooLarge(large.size());
      case Content.Found found ->
          switch (Utf8.decode(found.bytes())) {
            case Utf8.Decoded.Valid valid -> new TextContent.Found(valid.source());
            case Utf8.Decoded.Invalid invalid -> new TextContent.NotText(invalid.offset());
          };
    };
  }

  private Optional<String> blob(String commit, String path) throws GitException {
    List<String> entries = run(limits.command(), "ls-tree", "-z", commit, "--", path).fields();
    if (entries.isEmpty()) {
      return Optional.empty();
    }
    // "100644 blob <id>\t<path>"
    String[] words = entries.getFirst().split("[ \t]", 4);
    if (words.length != 4) {
      throw unreadable();
    }
    return words[1].equals("blob") ? Optional.of(id(words[2])) : Optional.empty();
  }

  /**
   * For each line of a file as it is in the head, the commit that last changed it. A line ends with
   * a line feed, or at the end of the file. Empty if the head does not have the file.
   */
  public Optional<List<LineAge>> ages(Path file) throws GitException {
    String name = name(file);
    GitProcess.Bytes answer =
        git.runBytes(limits.walk(), command("blame", "--incremental", "HEAD", "--", name));
    if (answer.exitCode() == 0) {
      return Optional.of(BlameReader.parse(answer.output()));
    }
    Optional<String> head = head();
    if (head.isEmpty() || blob(head.get(), name).isEmpty()) {
      return Optional.empty();
    }
    throw unreadable();
  }

  // The history of the folder

  /** The files that a commit changed; see {@link CommitChanges} for a merge. */
  public List<Change> changed(String commit) throws GitException {
    return files(commit).stream().map(LogReader.ChangedFile::change).toList();
  }

  private List<LogReader.ChangedFile> files(String commit) throws GitException {
    List<String> arguments = new ArrayList<>(FILES);
    arguments.addAll(List.of("--no-walk", known(commit), "--"));
    try (Listing<LogReader.CommitFiles> one = log(arguments, false, List::of)) {
      return one.next().orElseThrow(Repository::unreadable).files();
    }
  }

  /**
   * The files that differ between two commits, whatever happened between them.
   *
   * @param from a commit, or {@link ObjectFormat#emptyTree()} for nothing
   */
  public List<Change> changedBetween(String from, String to) throws GitException {
    return LogReader.changes(
        expectSuccess(
                git.runBytes(
                    limits.walk(),
                    command(
                        "diff",
                        "--raw",
                        "--no-abbrev",
                        "-z",
                        "-M",
                        "--no-ext-diff",
                        "--no-textconv",
                        "--no-color",
                        "--no-relative",
                        known(from),
                        known(to),
                        "--")))
            .output());
  }

  /**
   * The commits in which a file got more or fewer occurrences of a text, newest first, each with
   * these files only. A rename alone is none.
   *
   * <p>Git compares bytes and folds nothing: unless the letters are {@code EXACT} it is given an
   * expression with every form of each letter ({@link LetterForms}, which says what the forms are).
   * What is typed is never an expression itself. A text over {@link LetterForms#MAX_TEXT}
   * characters is looked for exactly as it is. A file where one form took the place of another has
   * as many as before, and is not found.
   *
   * <p>Leaving accents out is slow where git uses the expressions of the system, as on a Mac: two
   * or three megabytes of text in a second, less for a long text.
   *
   * @param text not empty
   * @param under a file or a directory, the only one to look at
   * @param count at most so many; the listing says that it stopped there
   * @param limit at most so long, from now; the listing says that it stopped there
   */
  public Listing<CommitChanges> mentions(
      String text, Letters letters, Optional<Path> under, int count, Duration limit)
      throws GitException {
    if (text.isEmpty() || text.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a text to look for");
    }
    List<String> arguments = new ArrayList<>(FILES);
    Optional<String> expression = letters.forms(text).expression();
    arguments.add("-S" + expression.orElse(text));
    if (expression.isPresent()) {
      arguments.add("--pickaxe-regex");
    }
    arguments.addAll(List.of("--full-history", "HEAD", "--"));
    if (under.isPresent()) {
      Optional.of(place(under.get())).filter(name -> !name.isEmpty()).ifPresent(arguments::add);
    }
    Listing<CommitChanges> found =
        log(
            arguments,
            true,
            commit -> commit.files().isEmpty() ? List.of() : List.of(commit.changes()));
    return found.within(count, limit);
  }

  /**
   * The files that a commit deleted, newest first. A renamed file is not deleted, wherever it went.
   * One that was deleted twice is there twice.
   *
   * @param under the directories to look in; none gives nothing
   */
  public Listing<DeletedFile> deleted(Collection<Path> under) throws GitException {
    List<String> names = new ArrayList<>();
    for (Path directory : under) {
      names.add(place(directory));
    }
    if (names.isEmpty()) {
      return Listing.empty();
    }
    List<String> arguments = new ArrayList<>(FILES);
    // Without --full-diff a file that leaves these directories would be a deleted one.
    arguments.addAll(List.of("--diff-filter=D", "--full-history", "--full-diff", "HEAD", "--"));
    if (!names.contains("")) {
      arguments.addAll(names);
    }
    return log(
        arguments,
        false,
        commit ->
            commit.files().stream()
                .map(file -> file.change().path())
                .filter(path -> names.stream().anyMatch(name -> isBelow(path, name)))
                .map(path ->
                    new DeletedFile(commit.commit(), path, commit.commit().parents().getFirst()))
                .toList());
  }

  private static boolean isBelow(String path, String directory) {
    return directory.isEmpty() || path.equals(directory) || path.startsWith(directory + "/");
  }

  /**
   * The commits of the current branch that are wanted, newest first, those that a merge brought
   * included. They have no files here: {@link #changed} looks for them.
   *
   * @param wanted asked for each commit, on the thread that asks for the next one
   */
  public Listing<Commit> commits(Predicate<Commit> wanted) throws GitException {
    return log(
        List.of(
            "-z", LogReader.FORMAT, "--encoding=UTF-8", "--no-patch", "--no-color", "HEAD", "--"),
        false,
        commit -> wanted.test(commit.commit()) ? List.of(commit.commit()) : List.of());
  }

  /**
   * The commits of the current branch that were written in a period, newest first, those that a
   * merge brought included, each with its files. A merge has its own only, mostly none.
   *
   * @param from included
   * @param to not included
   */
  public Listing<CommitChanges> between(Instant from, Instant to) throws GitException {
    List<String> arguments = new ArrayList<>(FILES);
    // Git goes by the time when a commit was made anew, which is not before it was written.
    arguments.addAll(List.of("--max-age=" + Math.max(0, from.getEpochSecond()), "HEAD", "--"));
    return log(
        arguments,
        false,
        commit -> {
          Instant written = commit.commit().instant();
          return written.isBefore(from) || !written.isBefore(to)
              ? List.of()
              : List.of(commit.changes());
        });
  }

  private <T> Listing<T> log(List<String> arguments, boolean eager, Listing.Finder<T> finder)
      throws GitException {
    return new Listing<>(start(arguments), eager, finder, () -> head().isEmpty(), limits.walk());
  }

  private GitProcess.Running start(List<String> arguments) throws GitException {
    return git.start(command("log", arguments.toArray(String[]::new)));
  }

  /** Ends the git that reads versions, even while it is asked. No version is read afterwards. */
  @Override
  public void close() {
    blobs.close();
  }

  // Commands and names

  private static List<String> command(String name, String... arguments) {
    List<String> command = new ArrayList<>(GLOBAL);
    command.add(name);
    command.addAll(Arrays.asList(arguments));
    return List.copyOf(command);
  }

  private GitProcess.Answer run(Duration limit, String name, String... arguments)
      throws GitException {
    GitProcess.Bytes answer = expectSuccess(git.runBytes(limit, command(name, arguments)));
    return new GitProcess.Answer(
        answer.exitCode(), new String(answer.output(), StandardCharsets.UTF_8), answer.errors());
  }

  private static GitProcess.Bytes expectSuccess(GitProcess.Bytes answer) throws GitException {
    if (answer.exitCode() != 0) {
      throw unreadable();
    }
    return answer;
  }

  private static String id(String answer) throws GitException {
    if (!ID.matcher(answer).matches()) {
      throw unreadable();
    }
    return answer;
  }

  /** Checks an identifier that a caller gives: a name of git could be an option. */
  private static String known(String commit) {
    if (!ID.matcher(commit).matches()) {
      throw new IllegalArgumentException("not the whole identifier of a commit");
    }
    return commit;
  }

  /** Checks a path of a commit that a caller gives. */
  private static String checked(String path) {
    boolean whole =
        Arrays.stream(path.split("/", -1))
            .noneMatch(name -> name.isEmpty() || name.equals(".") || name.equals(".."));
    if (!whole || path.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("not a path below the top of the repository");
    }
    return path;
  }

  private String name(Path file) throws GitException {
    String name = place(file);
    if (name.isEmpty()) {
      throw new IllegalArgumentException("not a file below the top of the repository");
    }
    return name;
  }

  /** The name that git has for a file or a directory; empty for the top. */
  private String place(Path path) throws GitException {
    Path whole = top.resolve(path).normalize();
    if (!whole.startsWith(top)) {
      whole = real(whole);
    }
    if (!whole.startsWith(top)) {
      throw new IllegalArgumentException("not below the top of the repository");
    }
    String name =
        StreamSupport.stream(top.relativize(whole).spliterator(), false)
            .map(Path::toString)
            .collect(Collectors.joining("/"));
    String composed = Normalizer.normalize(name, Normalizer.Form.NFC);
    return composed.equals(name) || !composes() ? name : composed;
  }

  /**
   * Whether git composes the letters of the names that it finds in the working tree. It says so in
   * a repository made on a Mac, where the system may give an accent apart from its letter.
   */
  private boolean composes() throws GitException {
    Optional<Boolean> known = composes;
    if (known.isEmpty()) {
      GitProcess.Answer answer =
          git.run(
              limits.command(),
              command("config", "--type=bool", "--get", "core.precomposeUnicode"));
      known = Optional.of(answer.output().strip().equals("true"));
      composes = known;
    }
    return known.get();
  }

  /** Follows the links of the part of a path that is there. */
  private static Path real(Path path) {
    for (Path there = path; there != null; there = there.getParent()) {
      try {
        return there.toRealPath().resolve(there.relativize(path)).normalize();
      } catch (IOException e) {
        // Not there: the directory above it may be.
      }
    }
    return path;
  }

  private static GitException unreadable() {
    return new GitException(GitException.Kind.UNREADABLE_ANSWER);
  }
}
