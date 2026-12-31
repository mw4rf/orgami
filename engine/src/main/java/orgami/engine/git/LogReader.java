package orgami.engine.git;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads commits and their files from {@code git log -z --raw --no-abbrev} with {@link #FORMAT}, as
 * they come. Every text ends with a NUL character, which none can hold, and the number of texts is
 * known before each is read: nothing in a subject or a name can be taken for something else.
 */
final class LogReader {
  /** What a commit begins with. A file begins with a colon. */
  private static final String COMMIT = "@";

  /**
   * The values of {@link Commit#MARK_KEY}, one on each line. Git has these options since 2.22, and
   * orgami needs 2.27. What separates a key from its value is a setting of the user, which {@link
   * Repository} turns off.
   */
  private static final String MARKS =
      "%(trailers:key=" + Commit.MARK_KEY + ",valueonly,unfold,separator=%x0A)";

  static final String FORMAT = "--format=" + COMMIT + "%H%x00%P%x00%at%x00%an%x00%s%x00" + MARKS;

  /** No name and no subject is as long; what is longer is not an answer of git. */
  private static final int MAX_FIELD = 4 * 1024 * 1024;

  /**
   * The modes, the blobs and the letters of a file: of each former state, and of the new one after
   * them. A merge has a former state, a letter and a colon for each parent.
   */
  private static final Pattern FILE =
      Pattern.compile(
          "(?<parents>:+)(?<modes>([0-7]{6} )+)(?<ids>(([0-9a-f]{40}|[0-9a-f]{64}) )+)"
              + "(?<letters>[AMTDRC][0-9]*|[AMTDRC]{2,})");

  /** The mode of what is another repository: its identifier is that of a commit. */
  private static final String REPOSITORY = "160000";

  /** How long git is silent before a commit counts as whole, in steps. */
  private static final int QUIET_STEPS = 10;

  private static final Duration QUIET_STEP = Duration.ofMillis(2);

  /**
   * A file that a commit changed.
   *
   * @param blob as {@link FileVersion} has it
   */
  record ChangedFile(Change change, Optional<String> blob) {}

  /** A commit and the files that it changed, with their blobs. */
  record CommitFiles(Commit commit, List<ChangedFile> files) {
    CommitChanges changes() {
      return new CommitChanges(commit, files.stream().map(ChangedFile::change).toList());
    }
  }

  private final InputStream input;
  private final boolean eager;

  /** The first word of the next commit, read while looking for the end of this one. */
  private Optional<String> ahead = Optional.empty();

  private Optional<Commit> current = Optional.empty();
  private boolean copy;

  /**
   * @param eager gives a commit as soon as git is silent after it. Else it is given once the next
   *     one begins, for only that tells its end, and that may take long when git finds little. Git
   *     writes a commit at once; should the silence fall within one all the same, the same commit
   *     comes again with the rest of its files.
   */
  LogReader(InputStream input, boolean eager) {
    this.input = new BufferedInputStream(input, 64 * 1024);
    this.eager = eager;
  }

  /**
   * Reads one commit, or nothing at the end of the output.
   *
   * @throws EOFException if the output ends within a commit
   * @throws GitException if it has another form
   */
  Optional<CommitFiles> next() throws IOException, GitException {
    copy = false;
    Optional<String> first = word();
    if (first.isEmpty()) {
      return Optional.empty();
    }
    if (first.get().startsWith(COMMIT)) {
      current = Optional.of(commit(first.get().substring(COMMIT.length())));
    } else {
      ahead = first;
    }
    if (current.isEmpty()) {
      throw unreadable();
    }
    return Optional.of(new CommitFiles(current.get(), files()));
  }

  /**
   * Whether the commit read last has a file that git takes for the copy of another one, which is
   * still there. It is given as an added one.
   */
  boolean sawCopy() {
    return copy;
  }

  private Commit commit(String id) throws IOException, GitException {
    String parents = more();
    String time = more();
    String author = more();
    String subject = more();
    boolean isMark = more().lines().map(String::strip).anyMatch(Commit.MARK_VALUE::equals);
    return new Commit(
        id,
        parents.isEmpty() ? List.of() : List.of(parents.split(" ")),
        instant(time),
        author,
        subject,
        isMark);
  }

  private List<ChangedFile> files() throws IOException, GitException {
    List<ChangedFile> files = new ArrayList<>();
    while (!(eager && !files.isEmpty() && isQuiet())) {
      Optional<String> word = word();
      if (word.isEmpty()) {
        break;
      }
      if (word.get().startsWith(COMMIT)) {
        ahead = word;
        break;
      }
      files.add(file(word.get()));
    }
    return files;
  }

  private boolean isQuiet() throws IOException {
    for (int step = 0; step < QUIET_STEPS; step++) {
      if (input.available() > 0) {
        return false;
      }
      try {
        Thread.sleep(QUIET_STEP);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
    return true;
  }

  /**
   * The start of a commit, or that of a file. An empty line, or an empty field, separates the
   * message from the files.
   */
  private Optional<String> word() throws IOException, GitException {
    Optional<String> word = ahead;
    ahead = Optional.empty();
    while (word.isEmpty()) {
      Optional<String> field = field();
      if (field.isEmpty()) {
        return field;
      }
      word =
          field
              .map(text -> text.startsWith("\n") ? text.substring(1) : text)
              .filter(text -> !text.isEmpty());
    }
    return word;
  }

  private ChangedFile file(String start) throws IOException, GitException {
    Matcher file = FILE.matcher(start);
    if (!file.matches()) {
      throw unreadable();
    }
    int parents = file.group("parents").length();
    String[] modes = file.group("modes").split(" ");
    String[] ids = file.group("ids").split(" ");
    if (modes.length != parents + 1 || ids.length != parents + 1) {
      throw unreadable();
    }
    Change change = change(file.group("letters"));
    boolean isBlob = change.kind() != Change.Kind.DELETED && !modes[parents].equals(REPOSITORY);
    return new ChangedFile(change, isBlob ? Optional.of(ids[parents]) : Optional.empty());
  }

  private Change change(String status) throws IOException, GitException {
    String path = more();
    if (status.length() > 1 && Character.isLetter(status.charAt(1))) {
      // Of a merge: a letter for each parent, and the path in the merge alone.
      return Change.of(
          status.matches("A+")
              ? Change.Kind.ADDED
              : status.matches("D+") ? Change.Kind.DELETED : Change.Kind.MODIFIED,
          path);
    }
    return switch (status.charAt(0)) {
      case 'A' -> Change.of(Change.Kind.ADDED, path);
      case 'D' -> Change.of(Change.Kind.DELETED, path);
      case 'R' -> new Change(Change.Kind.RENAMED, more(), Optional.of(path));
      case 'C' -> {
        copy = true;
        yield Change.of(Change.Kind.ADDED, more());
      }
      default -> Change.of(Change.Kind.MODIFIED, path);
    };
  }

  /** Reads the files alone, as {@code git diff -z --raw --no-abbrev} gives them. */
  static List<Change> changes(byte[] output) throws GitException {
    LogReader reader = new LogReader(new ByteArrayInputStream(output), false);
    try {
      List<ChangedFile> files = reader.files();
      if (reader.ahead.isPresent()) {
        throw unreadable();
      }
      return files.stream().map(ChangedFile::change).toList();
    } catch (IOException e) {
      throw unreadable();
    }
  }

  /**
   * Reads a number of seconds. A commit made by a strange program may have no date that can be
   * read.
   */
  static Instant instant(String seconds) {
    try {
      return Instant.ofEpochSecond(Long.parseLong(seconds));
    } catch (NumberFormatException | DateTimeException e) {
      return Instant.EPOCH;
    }
  }

  private String more() throws IOException, GitException {
    return field().orElseThrow(EOFException::new);
  }

  private Optional<String> field() throws IOException, GitException {
    ByteArrayOutputStream field = new ByteArrayOutputStream(64);
    int next = input.read();
    if (next < 0) {
      return Optional.empty();
    }
    for (; next > 0; next = input.read()) {
      field.write(next);
      if (field.size() > MAX_FIELD) {
        throw unreadable();
      }
    }
    if (next < 0) {
      throw new EOFException();
    }
    return Optional.of(field.toString(StandardCharsets.UTF_8));
  }

  private static GitException unreadable() {
    return new GitException(GitException.Kind.UNREADABLE_ANSWER);
  }
}
