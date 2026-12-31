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
import java.util.regex.Pattern;

/**
 * Reads commits and their files from {@code git log -z --name-status} with {@link #FORMAT}, as they
 * come. Every text ends with a NUL character, which none can hold, and the number of texts is known
 * before each is read: nothing in a subject or a name can be taken for something else.
 */
final class LogReader {
  /** The colon cannot begin the letters of a change, nor an identifier. */
  static final String FORMAT = "--format=:%H%x00%P%x00%at%x00%an%x00%s";

  /** No name and no subject is as long; what is longer is not an answer of git. */
  private static final int MAX_FIELD = 4 * 1024 * 1024;

  private static final Pattern STATUS = Pattern.compile("[AMTDRC][0-9]*|[AMTDRC]{2,}");

  /** How long git is silent before a commit counts as whole, in steps. */
  private static final int QUIET_STEPS = 10;

  private static final Duration QUIET_STEP = Duration.ofMillis(2);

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
  Optional<CommitChanges> next() throws IOException, GitException {
    copy = false;
    Optional<String> first = word();
    if (first.isEmpty()) {
      return Optional.empty();
    }
    if (first.get().startsWith(":")) {
      current = Optional.of(commit(first.get().substring(1)));
    } else {
      ahead = first;
    }
    if (current.isEmpty()) {
      throw unreadable();
    }
    return Optional.of(new CommitChanges(current.get(), changes()));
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
    return new Commit(
        id,
        parents.isEmpty() ? List.of() : List.of(parents.split(" ")),
        instant(time),
        author,
        subject);
  }

  private List<Change> changes() throws IOException, GitException {
    List<Change> changes = new ArrayList<>();
    while (!(eager && !changes.isEmpty() && isQuiet())) {
      Optional<String> word = word();
      if (word.isEmpty()) {
        break;
      }
      if (word.get().startsWith(":")) {
        ahead = word;
        break;
      }
      changes.add(change(word.get()));
    }
    return changes;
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
   * The start of a commit, or the letters of a change. An empty line, or an empty field, separates
   * the message from the files.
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

  private Change change(String status) throws IOException, GitException {
    if (!STATUS.matcher(status).matches()) {
      throw unreadable();
    }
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

  /** Reads the files alone, as {@code git diff -z --name-status} gives them. */
  static List<Change> changes(byte[] output) throws GitException {
    LogReader reader = new LogReader(new ByteArrayInputStream(output), false);
    try {
      List<Change> changes = reader.changes();
      if (reader.ahead.isPresent()) {
        throw unreadable();
      }
      return changes;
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
