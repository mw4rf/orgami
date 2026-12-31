package orgami.engine.history;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.git.Change;
import orgami.engine.git.Commit;
import orgami.engine.git.CommitChanges;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.SearchPreferences.LetterCase;
import orgami.engine.sync.WorkspaceFiles;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.WorkspaceSettings;

/**
 * The versions of the notes in which some words came or went, the newest first, given one by one as
 * git finds them.
 *
 * <p>What is compared: the words as they were typed, together, spaces included, anywhere in a line,
 * within a longer word too. Capitals count as the search page has it ({@code
 * SearchPreferences.letterCase}), but only the letters from A to Z are the same in both cases: git
 * takes an É for another letter than an é. Accents always count, whatever {@code
 * SearchPreferences.ignoreAccents} says, for git cannot leave them out. Words that a line break
 * parts are not found.
 *
 * <p>A version is one in which a note has more or fewer occurrences than before; one where they
 * only moved within the note is none. A merge is one only if it differs in this from each of its
 * parents. A version that is no text is left out.
 *
 * <p>For one thread at a time, except {@link #close()}, which any thread may call and which ends
 * the search. It must be closed.
 */
public final class PastSearch implements AutoCloseable {
  /** How long a search takes at most. */
  public static final Duration TIME = Duration.ofSeconds(10);

  /** The passages that a result shows at most. */
  public static final int MAX_PASSAGES = 20;

  /** Beyond, lines are not told from those that were only reworded. */
  private static final int MAX_PAIRS = 10_000;

  /**
   * @param results at most so many
   * @param time at most so long, from the start; the version that is being read is still finished
   */
  public record Limits(int results, Duration time) {
    public Limits {
      if (results < 1 || time.isNegative()) {
        throw new IllegalArgumentException("not a limit");
      }
    }

    public static Limits of(HistoryPreferences preferences) {
      return new Limits(preferences.searchResults(), TIME);
    }
  }

  /** What became of the words. */
  public enum Turn {
    ADDED,
    REMOVED
  }

  /**
   * A line with the words.
   *
   * @param start its offset in the text of the version
   * @param line without its end
   * @param words where they are in {@code line}, one range or more
   */
  public record Passage(int start, String line, List<Span> words) {
    public Passage {
      words = List.copyOf(words);
    }

    /** Without the text. */
    @Override
    public String toString() {
      return "Passage[" + start + "]";
    }
  }

  /**
   * A version in which the words came or went.
   *
   * @param commit the one that added or removed them
   * @param file the note under the name that it had, which may be that of no file any more
   * @param version the one that has the passages: that of the commit if the words were added, the
   *     one before if they were removed
   * @param occurrences how many more or fewer there are, 1 or more
   * @param passages the lines that came or went with the words, in their order; at least one, at
   *     most {@link #MAX_PASSAGES}
   */
  public record Found(
      Commit commit,
      Turn turn,
      Path file,
      NotePlace.InCommit version,
      int occurrences,
      List<Passage> passages) {
    public Found {
      passages = List.copyOf(passages);
    }

    /** Without the name of the file and the text. */
    @Override
    public String toString() {
      return "Found[" + commit + ", " + turn + "]";
    }
  }

  private record Look(Commit commit, Change change) {}

  /** A version of a note, and the lines that have the words. */
  private record Version(NotePlace.InCommit place, List<Passage> passages) {
    int occurrences() {
      return passages.stream().mapToInt(passage -> passage.words().size()).sum();
    }
  }

  private final Repository repository;
  private final WorkspaceFiles files;
  private final Pattern words;
  private final Limits limits;
  private final long begun = System.nanoTime();
  private final Listing<CommitChanges> commits;
  private final Deque<Look> left = new ArrayDeque<>();
  private int given;
  private boolean done;
  private Optional<Listing.Stop> stopped = Optional.empty();

  private PastSearch(
      Repository repository,
      WorkspaceFiles files,
      String words,
      Repository.Letters letters,
      Limits limits)
      throws GitException {
    this.repository = repository;
    this.files = files;
    // Without UNICODE_CASE, as git: the letters of ASCII only.
    this.words =
        Pattern.compile(
            words,
            Pattern.LITERAL
                | (letters == Repository.Letters.ANY_CASE ? Pattern.CASE_INSENSITIVE : 0));
    this.limits = limits;
    // The results are counted here: a commit may give several, or none.
    this.commits =
        repository.mentions(words, letters, Optional.empty(), Integer.MAX_VALUE, limits.time());
  }

  /**
   * Starts a search in the files of the workspace, its archives included.
   *
   * @param words not blank, on one line; spaces around them do not count
   * @throws IllegalArgumentException if the words are not so
   */
  public static PastSearch of(
      Repository repository,
      String words,
      SearchPreferences letters,
      WorkspaceSettings workspace,
      Limits limits)
      throws GitException {
    String wanted = words.strip();
    if (wanted.isEmpty() || wanted.chars().anyMatch(c -> c == '\n' || c == '\r' || c == 0)) {
      throw new IllegalArgumentException("not words to look for");
    }
    boolean exact =
        letters.letterCase() == LetterCase.EXACT
            || letters.letterCase() == LetterCase.SMART
                && wanted.codePoints().anyMatch(Character::isUpperCase);
    return new PastSearch(
        repository,
        new WorkspaceFiles(repository.top(), repository.top(), workspace),
        wanted,
        exact ? Repository.Letters.EXACT : Repository.Letters.ANY_CASE,
        limits);
  }

  /** Waits for the next version; empty at the end, and from then on. */
  public Optional<Found> next() throws GitException {
    while (!done) {
      if (given == limits.results()) {
        end(Optional.of(Listing.Stop.COUNT));
      } else if (System.nanoTime() - begun >= limits.time().toNanos()) {
        end(Optional.of(Listing.Stop.TIME));
      } else if (left.isEmpty()) {
        Optional<CommitChanges> commit = commits.next();
        if (commit.isEmpty()) {
          end(commits.stopped());
        } else {
          for (Change change : commit.get().changes()) {
            left.add(new Look(commit.get().commit(), change));
          }
        }
      } else {
        Optional<Found> found = look(left.removeFirst());
        if (found.isPresent()) {
          given++;
          return found;
        }
      }
    }
    return Optional.empty();
  }

  /** All that is left. */
  public List<Found> rest() throws GitException {
    List<Found> all = new ArrayList<>();
    for (Optional<Found> one = next(); one.isPresent(); one = next()) {
      all.add(one.get());
    }
    return all;
  }

  /**
   * Why the search ended before the whole history was looked at; empty while it goes on and if
   * there is nothing more. There may be more in either case, not surely.
   */
  public Optional<Listing.Stop> stopped() {
    return stopped;
  }

  private void end(Optional<Listing.Stop> reason) {
    done = true;
    stopped = reason;
    left.clear();
    commits.close();
  }

  @Override
  public void close() {
    commits.close();
  }

  private Optional<Found> look(Look look) throws GitException {
    Commit commit = look.commit();
    Change change = look.change();
    String formerPath = change.formerPath().orElse(change.path());
    Optional<Path> file = files.inWorkspace(change.path());
    Optional<Version> after = version(commit.id(), change.path());
    if (file.isEmpty() || after.isEmpty()) {
      return Optional.empty();
    }
    Optional<Version> before = Optional.empty();
    for (String parent : commit.parents()) {
      Optional<Version> one = version(parent, formerPath);
      if (one.isEmpty() || one.get().occurrences() == after.get().occurrences()) {
        return Optional.empty();
      }
      before = before.or(() -> one);
    }
    Version former =
        before.orElseGet(
            () -> new Version(new NotePlace.InCommit(commit.id(), formerPath), List.of()));
    int more = after.get().occurrences() - former.occurrences();
    if (more == 0) {
      return Optional.empty();
    }
    Version has = more > 0 ? after.get() : former;
    Version hasNot = more > 0 ? former : after.get();
    return Optional.of(
        new Found(
            commit,
            more > 0 ? Turn.ADDED : Turn.REMOVED,
            more > 0 ? file.get() : files.inWorkspace(formerPath).orElse(file.get()),
            has.place(),
            Math.abs(more),
            onlyIn(has.passages(), hasNot.passages()).stream().limit(MAX_PASSAGES).toList()));
  }

  /** Reads a version; without a passage if the commit has no such file, empty if it is no text. */
  private Optional<Version> version(String commit, String path) throws GitException {
    NotePlace.InCommit place = new NotePlace.InCommit(commit, path);
    return switch (repository.text(commit, path)) {
      case TextContent.Found(var source) -> Optional.of(new Version(place, passages(source)));
      case TextContent.Absent _ -> Optional.of(new Version(place, List.of()));
      case TextContent.NotText _, TextContent.TooLarge _ -> Optional.empty();
    };
  }

  private List<Passage> passages(SourceText source) {
    List<Passage> passages = new ArrayList<>();
    Matcher matcher = words.matcher(source.text());
    int at = 0;
    while (matcher.find(at)) {
      int line = source.positionAt(matcher.start()).line();
      int start = source.lineStart(line);
      int end = source.lineContentEnd(line);
      List<Span> spans = new ArrayList<>();
      do {
        spans.add(new Span(matcher.start() - start, matcher.end() - start));
      } while (matcher.find() && matcher.start() < end);
      passages.add(new Passage(start, source.text().substring(start, end), spans));
      at = source.lineEnd(line);
    }
    return passages;
  }

  /**
   * The lines that only one version has, without those that the other one has in other words. Since
   * a line is left out only for one with as many occurrences or more, and the first version has
   * more in all, there is always one left.
   */
  private static List<Passage> onlyIn(List<Passage> has, List<Passage> hasNot) {
    List<Passage> ours = without(has, hasNot);
    List<Passage> theirs = without(hasNot, has);
    if ((long) ours.size() * theirs.size() > MAX_PAIRS) {
      return ours;
    }
    for (Passage other : theirs) {
      Optional<Passage> nearest = Optional.empty();
      int most = -1;
      for (Passage one : ours) {
        int likeness = likeness(one.line(), other.line());
        if (one.words().size() <= other.words().size() && likeness > most) {
          nearest = Optional.of(one);
          most = likeness;
        }
      }
      nearest.ifPresent(ours::remove);
    }
    return ours;
  }

  /** The lines of a version, each of the other one taken away once. */
  private static List<Passage> without(List<Passage> some, List<Passage> others) {
    Map<String, Integer> lines = new HashMap<>();
    others.forEach(other -> lines.merge(other.line(), 1, Integer::sum));
    List<Passage> left = new ArrayList<>();
    for (Passage one : some) {
      if (lines.getOrDefault(one.line(), 0) > 0) {
        lines.merge(one.line(), -1, Integer::sum);
      } else {
        left.add(one);
      }
    }
    return left;
  }

  /** How many characters two lines share at their two ends. */
  private static int likeness(String one, String other) {
    int shorter = Math.min(one.length(), other.length());
    int start = 0;
    while (start < shorter && one.charAt(start) == other.charAt(start)) {
      start++;
    }
    int end = 0;
    while (end < shorter - start
        && one.charAt(one.length() - 1 - end) == other.charAt(other.length() - 1 - end)) {
      end++;
    }
    return start + end;
  }
}
