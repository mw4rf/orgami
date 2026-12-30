package orgami.engine.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PlainText;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.index.WrittenPath;

/**
 * The places that a link can be made to, for a completion list. Immutable, and a pure function of
 * the index; make another one for each index, not on the thread of the interface.
 *
 * <p>Letter case and the accents of Latin letters do not matter. The candidates come in this order:
 * those whose text is what was typed, those that start with it, those in which a word does, those
 * that contain it, then those that contain each of its words. Among equals, the file that will have
 * the link comes first, then headings before files before identifiers, short texts before long
 * ones, and the order of the paths and of the text.
 */
public final class LinkCompletion {
  /** What a candidate is found by. */
  public enum Kind {
    /** The title of an entry. An entry without title is found by its identifier only. */
    HEADING,
    /** The path of a file from the folder of the workspace that has it. Its title finds it too. */
    FILE,
    /** The identifier of an entry or a file. */
    IDENTIFIER
  }

  /**
   * Something to link to, with {@link LinkWriter#toEntry} or {@link LinkWriter#toFile}.
   *
   * @param text what was found: a title, a path or an identifier, as written
   * @param entry nothing for a file as a whole
   */
  public record Candidate(Kind kind, String text, Path file, Optional<EntryInfo> entry) {
    public Candidate {
      Objects.requireNonNull(kind);
      Objects.requireNonNull(text);
      Objects.requireNonNull(file);
      Objects.requireNonNull(entry);
    }

    /** Describes the kind only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Candidate[kind=" + kind + "]";
    }
  }

  /**
   * @param keys the texts that find it, as they are compared; that of the candidate first
   * @param place in the order of the paths and of the text
   */
  private record Known(Candidate candidate, List<String> keys, int place) {}

  /**
   * @param rank 0 for the best
   */
  private record Match(Known known, int rank, boolean elsewhere) {
    static final Comparator<Match> ORDER =
        Comparator.comparingInt(Match::rank)
            .thenComparing(Match::elsewhere)
            .thenComparing(match -> match.known().candidate().kind())
            .thenComparing(match -> match.known().keys().getFirst().length())
            .thenComparing(match -> match.known().place());
  }

  /** The rank of what does not match. */
  private static final int NONE = 5;

  private final List<Known> all;

  private LinkCompletion(List<Known> all) {
    this.all = List.copyOf(all);
  }

  /**
   * @param roots the folders of the workspace, in the form of the paths of the index
   */
  public static LinkCompletion of(WorkspaceIndex index, List<Path> roots) {
    List<Known> all = new ArrayList<>();
    for (FileIndex file : index.files()) {
      FileOutline outline = file.outline();
      Path path = outline.file().path();
      String shown = path(roots, path);
      add(
          all,
          new Candidate(Kind.FILE, shown, path, Optional.empty()),
          // A link is written with slashes, so that they are typed on every system.
          Stream.concat(
              Stream.of(WrittenPath.read(shown, path)).filter(written -> !written.equals(shown)),
              outline.file().settings().title().stream()));
      for (EntryInfo entry : outline.entries()) {
        add(
            all,
            new Candidate(Kind.HEADING, LinkWriter.description(entry), path, Optional.of(entry)),
            Stream.empty());
      }
      file.ids().values().stream()
          .flatMap(List::stream)
          .sorted(Comparator.comparingInt(holder -> holder.span().start()))
          .forEach(holder ->
              add(
                  all,
                  new Candidate(Kind.IDENTIFIER, holder.id(), path, holder.entry()),
                  Stream.empty()));
    }
    return new LinkCompletion(all);
  }

  private static String path(List<Path> roots, Path file) {
    return roots.stream()
        .map(Path::normalize)
        .filter(file::startsWith)
        .map(root -> root.relativize(file).toString())
        .min(Comparator.comparingInt(String::length))
        .orElseGet(() -> file.getFileName().toString());
  }

  private static void add(List<Known> all, Candidate candidate, Stream<String> others) {
    if (!candidate.text().isBlank()) {
      List<String> keys =
          Stream.concat(Stream.of(candidate.text()), others)
              .map(text -> PlainText.of(text).strip())
              .toList();
      all.add(new Known(candidate, keys, all.size()));
    }
  }

  /**
   * Returns the best candidates, the best one first.
   *
   * @param typed after {@code *} there are only headings, after {@code id:} identifiers, and after
   *     {@code file:} files. Without any text, everything is a candidate.
   * @param from the file that will have the link
   * @param limit how many at most
   */
  public List<Candidate> candidates(String typed, Path from, int limit) {
    if (limit < 0) {
      throw new IllegalArgumentException("not a limit: " + limit);
    }
    String text = typed.strip();
    Optional<Kind> only = Optional.empty();
    String lower = text.toLowerCase(Locale.ROOT);
    for (Kind kind : Kind.values()) {
      String prefix =
          switch (kind) {
            case HEADING -> "*";
            case FILE -> "file:";
            case IDENTIFIER -> "id:";
          };
      if (only.isEmpty() && lower.startsWith(prefix)) {
        only = Optional.of(kind);
        text = text.substring(prefix.length()).strip();
      }
    }
    String key = PlainText.of(text);
    List<String> words = Stream.of(key.split("\\s+")).toList();
    // The worst one kept is the first to go.
    PriorityQueue<Match> best = new PriorityQueue<>(Match.ORDER.reversed());
    for (Known known : all) {
      if (only.isPresent() && only.get() != known.candidate().kind()) {
        continue;
      }
      int rank = NONE;
      for (String one : known.keys()) {
        rank = Math.min(rank, rank(one, key, words));
      }
      if (rank < NONE) {
        best.add(new Match(known, rank, !known.candidate().file().equals(from)));
        if (best.size() > limit) {
          best.remove();
        }
      }
    }
    return best.stream().sorted(Match.ORDER).map(match -> match.known().candidate()).toList();
  }

  /** Returns how good a match is, 0 for the best. */
  private static int rank(String text, String typed, List<String> words) {
    if (text.equals(typed)) {
      return 0;
    }
    int found = text.indexOf(typed);
    if (found == 0) {
      return 1;
    }
    boolean contained = found > 0;
    for (; found > 0; found = text.indexOf(typed, found + 1)) {
      if (!Character.isLetterOrDigit(text.codePointBefore(found))) {
        return 2;
      }
    }
    return contained ? 3 : words.stream().allMatch(text::contains) ? 4 : NONE;
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkCompletion[candidates=" + all.size() + "]";
  }
}
