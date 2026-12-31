package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.model.RefileTargets.Target;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;

/** Which headings are offered to entries that move. */
@ExtendWith(HeadlessFx.class)
class RefileTargetsTest {
  private static final String TEXT = "* A\n** Walk [1/2]\nText.\n*** Child\n** Other\n* B\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    file = files.write("a.org", TEXT);
    files.write("b.org", "* C\n** D\n");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private SessionState open(String settings) {
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
    session = files.open();
    return session.stateProperty().get();
  }

  private SelectedEntry entry(SessionState state, String name, int place) {
    return new SelectedEntry(
        state.content().outline(files.root().resolve(name)).orElseThrow().entries().get(place));
  }

  private static List<String> names(SessionState state, SelectedEntry... entries) {
    return CompletableFuture.supplyAsync(() ->
            RefileTargets.of(state.content(), state.preferences().refile(), Arrays.asList(entries)))
        .join()
        .matching("", List.of())
        .stream()
        .map(Target::name)
        .toList();
  }

  private static final String EVERYWHERE =
      "[refile]\ntargets = [{ scope = \"workspace\", max_level = 3 }]\n";

  /**
   * Where a backslash separates nothing, a file with one in its name stands for that of Windows.
   */
  @Test
  void whereABackslashSeparatesEitherFormFindsAHeading() {
    files.write("sub\\c.org", "* E\n");
    SessionState state = open(EVERYWHERE);

    RefileTargets windows = targets(state, "\\");
    assertEquals(1, windows.matching("sub/c", List.of()).size());
    assertEquals(1, windows.matching("sub\\c", List.of()).size());
    RefileTargets other = targets(state, "/");
    assertEquals(List.of(), other.matching("sub/c", List.of()));
    assertEquals(1, other.matching("sub\\c", List.of()).size());
  }

  private static RefileTargets targets(SessionState state, String separator) {
    return CompletableFuture.supplyAsync(() ->
            RefileTargets.of(state.content(), state.preferences().refile(), List.of(), separator))
        .join();
  }

  /** The entry was read before; the headings are those of now. */
  @Test
  void theEntryIsLeftOutAfterItsFileWasReadAgain() {
    SessionState before = open(EVERYWHERE);
    SelectedEntry walk = entry(before, "a.org", 1);
    files.edit(file, "* B\n", "* B\nWritten since.\n");
    SessionState after = files.refresh(session, file);
    EntryInfo now = after.content().outline(file).orElseThrow().entries().get(1);
    assertNotSame(walk.info(), now);
    assertEquals(
        List.of("a.org › A", "a.org › A › Other", "a.org › B", "b.org › C", "b.org › C › D"),
        names(after, walk));
  }

  @Test
  void whatSeveralEntriesContainIsLeftOut() {
    SessionState state = open(EVERYWHERE);
    assertEquals(
        List.of("a.org › A", "a.org › A › Other", "a.org › B", "b.org › C"),
        names(state, entry(state, "a.org", 1), entry(state, "b.org", 1)));
  }

  /** What is shown is also what a search looks at. */
  @Test
  void thePreferencesSayWhatIsShownOfAHeading() {
    SessionState path = open(EVERYWHERE + "show_path = \"path\"\n");
    assertEquals(
        List.of("A", "A › Walk [1/2]", "A › Walk [1/2] › Child", "A › Other", "B", "C", "C › D"),
        names(path));
    assertEquals(List.of(), targets(path, "/").matching("b.org", List.of()));
    session.close();

    SessionState title = open(EVERYWHERE + "show_path = \"title\"\n");
    assertEquals(List.of("A", "Walk [1/2]", "Child", "Other", "B", "C", "D"), names(title));
  }

  @Test
  void headingsThatAreDoneAreLeftOutIfThePreferencesSayIt() {
    files.write("b.org", "#+TODO: OPEN | SHUT\n* SHUT C\n** D\n* OPEN E\n");
    assertEquals(
        List.of("b.org › C", "b.org › C › D", "b.org › E"),
        names(open(EVERYWHERE)).stream().filter(name -> name.startsWith("b")).toList());
    session.close();
    assertEquals(
        List.of("b.org › C › D", "b.org › E"),
        names(open(EVERYWHERE + "done_headings = false\n")).stream()
            .filter(name -> name.startsWith("b"))
            .toList());
  }

  /** Without preferences, the first level of the files that the entries are in. */
  @Test
  void eachOfTheirFilesHasItsHeadings() {
    SessionState state = open("");
    assertEquals(List.of("a.org › A", "a.org › B"), names(state, entry(state, "a.org", 1)));
    assertEquals(
        List.of("a.org › A", "a.org › B", "b.org › C"),
        names(state, entry(state, "a.org", 1), entry(state, "b.org", 1)));
  }
}
