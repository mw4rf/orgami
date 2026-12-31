package orgami.engine.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.LineAge;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.text.SourceText;

/**
 * Which commit last changed each line of a text, as stretches of lines of the same age.
 *
 * <p>Invariant: the stretches follow each other from line 0 to the last one, none is empty, and two
 * next to each other are of different ages. An empty text has none.
 *
 * @param stretches in the order of the text
 */
public record TextAge(List<Stretch> stretches) {
  /** How often the branch may go on to another commit while it is read. */
  private static final int ATTEMPTS = 3;

  /**
   * Lines next to each other that the same commit last changed.
   *
   * @param line the first one, from 0
   * @param count how many, at least 1
   * @param age empty if they are not committed yet
   */
  public record Stretch(int line, int count, Optional<LineAge> age) {
    public Stretch {
      Objects.requireNonNull(age);
      if (line < 0 || count < 1) {
        throw new IllegalArgumentException("no lines");
      }
    }
  }

  public TextAge {
    stretches = List.copyOf(stretches);
  }

  /**
   * Asks git for the age of the lines of the last commit, and gives it to the lines of a text that
   * are those of the commit. The others are not committed yet, and so is the whole text if the last
   * commit does not have the file, or has bytes that are no text in its place. A line that only
   * ends otherwise is the same: git may change that when it writes a file.
   *
   * <p>Waits for git: not for the thread of the interface.
   *
   * @param file as {@link Repository} takes it
   * @param today the text of the file now, which may not be saved
   */
  public static TextAge of(Repository repository, Path file, SourceText today) throws GitException {
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      Optional<String> head = repository.head();
      Optional<List<LineAge>> ages = head.isEmpty() ? Optional.empty() : repository.ages(file);
      if (ages.isEmpty()) {
        return of(Collections.nCopies(today.lineCount(), Optional.empty()));
      }
      TextContent committed = committed(repository, file, head.get());
      // The lines were asked of the branch, the text of the commit.
      if (repository.head().equals(head)) {
        return committed instanceof TextContent.Found(SourceText source)
            ? of(ages(today, source, ages.get()))
            : of(Collections.nCopies(today.lineCount(), Optional.empty()));
      }
    }
    throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
  }

  private static TextContent committed(Repository repository, Path file, String head)
      throws GitException {
    // The newest version has the name that git knows the file by.
    try (Listing<FileVersion> versions = repository.versions(file)) {
      Optional<FileVersion> newest = versions.next();
      return newest.isEmpty()
          ? new TextContent.Absent()
          : repository.text(head, newest.get().path());
    }
  }

  private static List<Optional<LineAge>> ages(
      SourceText today, SourceText committed, List<LineAge> known) throws GitException {
    if (known.size() != committed.lineCount()) {
      throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
    }
    List<Optional<LineAge>> ages =
        new ArrayList<>(Collections.nCopies(today.lineCount(), Optional.empty()));
    int old = 0;
    for (LineDiff.Line line : LineDiff.between(plain(committed), plain(today)).lines()) {
      switch (line.kind()) {
        case KEPT -> ages.set(line.number(), Optional.of(known.get(old++)));
        case REMOVED -> old++;
        case ADDED -> {}
      }
    }
    return ages;
  }

  /** The same lines, each with a line feed alone. */
  private static SourceText plain(SourceText text) {
    return text.text().indexOf('\r') < 0 ? text : SourceText.of(text.text().replace("\r\n", "\n"));
  }

  private static TextAge of(List<Optional<LineAge>> ages) {
    List<Stretch> stretches = new ArrayList<>();
    int start = 0;
    for (int line = 1; line <= ages.size(); line++) {
      if (line == ages.size() || !ages.get(line).equals(ages.get(start))) {
        stretches.add(new Stretch(start, line - start, ages.get(start)));
        start = line;
      }
    }
    return new TextAge(stretches);
  }
}
