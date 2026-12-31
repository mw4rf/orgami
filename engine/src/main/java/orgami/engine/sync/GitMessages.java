package orgami.engine.sync;

import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import orgami.engine.git.GitProcess;

/**
 * What a failed git means, where its exit code does not tell: git has no other codes than 1 and 128
 * for most failures. Its messages are read in the {@code C} locale.
 */
final class GitMessages {
  private static final int MAX_LINES = 10;
  private static final int MAX_LINE_LENGTH = 300;

  /** User names and passwords in an address. */
  private static final Pattern CREDENTIALS = Pattern.compile("(?<=://)[^/\\s]*@");

  private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

  /** Any of the texts gives the reason. The first meaning that applies is the one that counts. */
  private record Meaning(SyncFailure reason, List<String> texts) {
    boolean isIn(String text) {
      return texts.stream().anyMatch(text::contains);
    }
  }

  private static final List<Meaning> MEANINGS =
      List.of(
          // The stand-in for git on a Mac without the command line tools.
          new Meaning(SyncFailure.GIT_NOT_FOUND, List.of("xcode-select:", "xcrun: error:")),
          new Meaning(
              SyncFailure.NOT_A_REPOSITORY,
              List.of("fatal: not a git repository", "must be run in a work tree")),
          new Meaning(SyncFailure.LOCKED, List.of(".lock': File exists")),
          new Meaning(
              SyncFailure.LOCAL_CHANGES_IN_THE_WAY,
              List.of(
                  "would be overwritten by",
                  "cannot pull with rebase:",
                  "Please commit or stash them")),
          new Meaning(
              SyncFailure.DIVERGED,
              List.of(
                  "Need to specify how to reconcile divergent branches",
                  "Not possible to fast-forward")),
          new Meaning(
              SyncFailure.NO_UPSTREAM,
              List.of(
                  "no such ref was fetched",
                  "There is no tracking information for the current branch")),
          new Meaning(
              SyncFailure.IDENTITY_MISSING,
              List.of(
                  "Please tell me who you are",
                  "empty ident name",
                  "no email was given",
                  "no name was given")),
          // Before the next one, whose texts git adds to these.
          new Meaning(
              SyncFailure.AUTHENTICATION,
              List.of(
                  "could not read Username",
                  "could not read Password",
                  "terminal prompts disabled",
                  "Authentication failed",
                  "Permission denied (",
                  "Host key verification failed",
                  "The requested URL returned error: 401",
                  "The requested URL returned error: 403")),
          new Meaning(
              SyncFailure.REMOTE_UNREACHABLE,
              List.of(
                  "Could not resolve host",
                  "Could not read from remote repository",
                  "does not appear to be a git repository",
                  "unable to access '",
                  "unable to connect to")));

  private GitMessages() {}

  /** Describes an answer whose exit code says that git failed. */
  static GitFailure failure(GitProcess.Answer answer) {
    SyncFailure reason =
        MEANINGS.stream()
            .filter(meaning -> meaning.isIn(answer.errors()))
            .findFirst()
            .map(Meaning::reason)
            .orElse(SyncFailure.GIT_FAILED);
    return new GitFailure(reason, OptionalInt.of(answer.exitCode()), lines(answer.errors()));
  }

  /**
   * The lines that git itself wrote. Hooks and the remote write to the same stream, and may show
   * file content: only what git says when it gives up is kept, and those of its errors that are
   * known here.
   */
  private static List<String> lines(String errors) {
    return errors
        .lines()
        .filter(line ->
            line.startsWith("fatal: ")
                || line.startsWith("error: ")
                    && MEANINGS.stream().anyMatch(meaning -> meaning.isIn(line)))
        .limit(MAX_LINES)
        .map(GitMessages::clean)
        .toList();
  }

  static String clean(String line) {
    String text = CONTROL.matcher(CREDENTIALS.matcher(line).replaceAll("***@")).replaceAll(" ");
    return text.length() <= MAX_LINE_LENGTH ? text : text.substring(0, MAX_LINE_LENGTH) + "…";
  }
}
