package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitProcess;
import orgami.engine.git.History;
import orgami.engine.git.LineAge;
import orgami.engine.git.Repository;
import orgami.engine.sync.Repositories;
import orgami.orgcore.text.SourceText;

/** Asks the real git, on temporary repositories. */
class TextAgeTest {
  private static final long START = History.START;

  @TempDir private Path directory;
  private Repositories repositories;
  private Path made;
  private Optional<Repository> repository = Optional.empty();

  @BeforeEach
  void makeRepository() throws Exception {
    repositories = new Repositories(directory);
    made =
        new History()
            .commit(START, "0", "old.org", "* One\na\nb\nc\nd\n")
            .commit(START + 1, "1", "old.org", "* One\na\nB\nC\nd\n")
            .commit(START + 2, "2", "old.org", null, "new.org", "* One\na\nB\nC\nd\n")
            .commit(START + 3, "3", "new.org", "* One\na\nB\nC\nd\ne")
            .writeTo(repositories, "made");
  }

  @AfterEach
  void close() {
    repository.ifPresent(Repository::close);
  }

  @Test
  void isWhatTheCommitsMade() throws Exception {
    assertEquals(
        List.of(stretch(0, 2, 3), stretch(2, 2, 2), stretch(4, 1, 3), stretch(5, 1, 0)),
        ages("new.org", "* One\na\nB\nC\nd\ne"));
  }

  @Test
  void linesThatDifferFromTheHeadAreNotCommitted() throws Exception {
    assertEquals(
        List.of(
            fresh(0, 1),
            stretch(1, 2, 3),
            fresh(3, 2),
            stretch(5, 1, 2),
            stretch(6, 1, 3),
            stretch(7, 1, 0)),
        ages("new.org", "new\n* One\na\nx\ny\nC\nd\ne"));
    // A line that went leaves its neighbours their ages.
    assertEquals(
        List.of(stretch(0, 1, 3), stretch(1, 2, 2), stretch(3, 1, 3)),
        ages("new.org", "* One\nB\nC\nd\n"));
  }

  @Test
  void anotherEndOfTheLinesIsNoChange() throws Exception {
    assertEquals(
        List.of(stretch(0, 2, 3), stretch(2, 2, 2), stretch(4, 1, 3), stretch(5, 1, 0)),
        ages("new.org", "* One\r\na\r\nB\r\nC\r\nd\r\ne"));
  }

  @Test
  void aFileThatTheHeadDoesNotHaveIsNotCommitted() throws Exception {
    assertEquals(List.of(fresh(0, 2)), ages("none.org", "a\nb\n"));
    assertEquals(List.of(fresh(0, 2)), ages("old.org", "a\nb\n"));
    assertEquals(List.of(), ages("new.org", ""));

    Path empty = repositories.directory.resolve("empty");
    repositories.git(repositories.directory, "init", "--quiet", empty.toString());
    made = empty;
    assertEquals(List.of(fresh(0, 1)), ages("new.org", "a\n"));
  }

  private List<TextAge.Stretch> ages(String file, String today) throws Exception {
    close();
    Repository found =
        assertInstanceOf(
                Repository.Search.Found.class,
                Repository.find(at -> new GitProcess(repositories::startAny, at), made))
            .repository();
    repository = Optional.of(found);
    return TextAge.of(found, made.resolve(file), SourceText.of(today)).stretches();
  }

  private static TextAge.Stretch fresh(int line, int count) {
    return new TextAge.Stretch(line, count, Optional.empty());
  }

  /**
   * @param back how many commits before the last one
   */
  private TextAge.Stretch stretch(int line, int count, int back) throws IOException {
    String commit = repositories.git(made, "rev-parse", "HEAD~" + back);
    return new TextAge.Stretch(
        line, count, Optional.of(new LineAge(commit, Instant.ofEpochSecond(START + 3 - back))));
  }
}
