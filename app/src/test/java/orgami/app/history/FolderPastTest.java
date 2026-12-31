package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.session.HistoryAccess;
import orgami.app.testing.TestRepositories;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.Listing;
import orgami.engine.git.ProcessStarter;
import orgami.engine.history.PastSearch;
import orgami.engine.history.VersionId;
import orgami.engine.history.VersionsStory;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.settings.SettingsReader;
import orgami.store.BackupReader;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;

/** What git knows of a folder, on the clones of the story. */
class FolderPastTest {
  @TempDir private Path directory;
  private VersionsStory story;
  private ProcessStarter starter;
  private final List<FolderPast> opened = new ArrayList<>();

  @BeforeEach
  void prepare() throws IOException {
    story = new VersionsStory(Files.createDirectories(directory.resolve("story")));
    Path isolated = Files.createDirectories(directory.resolve("isolated"));
    starter = new TestRepositories(isolated, isolated.resolve("here"), "* Nothing\n").starter();
  }

  @AfterEach
  void close() {
    opened.forEach(FolderPast::close);
    story.close();
  }

  private FolderPast past(Path... roots) {
    WorkspaceSettings one = VersionsStory.workspace(roots[0]);
    WorkspaceSettings settings =
        new WorkspaceSettings(
            List.of(roots), one.include(), one.exclude(), one.archives(), one.maxFileSize());
    SettingsReader reader = VersionsStory.settings();
    BackupReader vault =
        new BackupReader(Workspace.open(settings, reader::syntax, Runnable::run), Optional.empty());
    FolderPast past =
        new FolderPast(
            new PastFolder(
                new HistoryAccess(
                    where -> new GitProcess(starter, where, GitEnvironment.inherited()), vault),
                settings));
    opened.add(past);
    return past;
  }

  private static List<FolderPast.Hit> find(FolderPast past, String words, int most)
      throws GitException {
    List<FolderPast.Hit> hits = new ArrayList<>();
    try (FolderPast.Search search =
        past.search(
            words, SearchPreferences.DEFAULTS, new PastSearch.Limits(most, PastSearch.TIME))) {
      for (Optional<FolderPast.Hit> hit = search.next(); hit.isPresent(); hit = search.next()) {
        hits.add(hit.get());
      }
      assertEquals(
          hits.size() == most ? Optional.of(Listing.Stop.COUNT) : Optional.empty(),
          search.stopped());
    }
    return hits;
  }

  @Test
  void everyVersionThatIsFoundIsOneOfTheBarOfItsNote() throws Exception {
    FolderPast past = past(story.here);
    assertEquals(Optional.empty(), past.open());
    // Taken out by the 9th commit from the text of the 3rd one, which had put it in.
    for (FolderPast.Hit hit : find(past, VersionsStory.WORD, 10)) {
      PastTarget.InNote found = assertInstanceOf(PastTarget.InNote.class, past.target(hit));
      assertEquals(story.here.resolve("notes/garden.org"), found.file());
      assertEquals(new VersionId.Commit(story.id(3), "notes/garden.org"), found.version());
    }
    // The first text of a note that was deleted and made again.
    List<FolderPast.Hit> again = find(past, "The first time", 10);
    assertEquals(2, again.size());
    for (FolderPast.Hit hit : again) {
      PastTarget.InNote found = assertInstanceOf(PastTarget.InNote.class, past.target(hit));
      assertEquals(new VersionId.Commit(story.id(1), "notes/again.org"), found.version());
    }
  }

  /** A text that came back is not taken for the version that had it before. */
  @Test
  void theSameTextTwiceIsTwoVersions() throws Exception {
    VersionsStory.write(story.here, "notes/garden.org", VersionsStory.GARDEN_WITH_PASSAGE);
    String back = story.commit(story.here, VersionsStory.at(5, 8), "back");
    FolderPast past = past(story.here);
    past.open();
    List<VersionId> versions = new ArrayList<>();
    for (FolderPast.Hit hit : find(past, VersionsStory.WORD, 10)) {
      versions.add(assertInstanceOf(PastTarget.InNote.class, past.target(hit)).version());
    }
    VersionId first = new VersionId.Commit(story.id(3), "notes/garden.org");
    assertEquals(List.of(new VersionId.Commit(back, "notes/garden.org"), first, first), versions);
  }

  @Test
  void severalRepositoriesAreOnePast() throws Exception {
    // The same history twice: two folders, and a third one inside the first.
    VersionsStory.write(story.there, "notes/late.org", "The wheelbarrow is back.\n");
    story.commit(story.there, VersionsStory.at(6, 8), "late");
    FolderPast past = past(story.here, story.there, story.here.resolve("notes"));
    assertEquals(Optional.empty(), past.open());
    List<FolderPast.Hit> hits = find(past, VersionsStory.WORD, 10);
    assertEquals(5, hits.size());
    assertEquals(story.there.resolve("notes/late.org"), hits.getFirst().found().file());
    for (int i = 1; i < hits.size(); i++) {
      assertTrue(
          !hits.get(i)
              .found()
              .commit()
              .instant()
              .isAfter(hits.get(i - 1).found().commit().instant()));
    }
    assertEquals(3, find(past, VersionsStory.WORD, 3).size());
    assertEquals(
        // The other clone has not seen that again.org was made again.
        List.of(
            story.here.resolve("notes/lost.org"),
            story.there.resolve("notes/again.org"),
            story.there.resolve("notes/lost.org")),
        past.deleted().stream().map(one -> one.note().file()).sorted().toList());
  }

  @Test
  void nothingIsReadAfterTheEnd() throws Exception {
    FolderPast past = past(story.here);
    past.open();
    past.close();
    assertEquals(
        GitException.Kind.INTERRUPTED, assertThrows(GitException.class, past::deleted).kind());
    FolderPast late = past(story.here);
    late.close();
    assertEquals(
        GitException.Kind.INTERRUPTED, assertThrows(GitException.class, late::open).kind());
  }

  @Test
  void nothingThatIsPrintedHasANameOrAText() throws Exception {
    FolderPast past = past(story.here);
    past.open();
    FolderPast.Hit hit = find(past, VersionsStory.WORD, 10).getFirst();
    String printed =
        hit + " " + past.target(hit) + " " + past.deleted() + " " + past.read(hit.place());
    for (String name : List.of("garden", "lost", "shed", "story")) {
      assertTrue(!printed.contains(name), name);
    }
  }
}
