package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static orgami.engine.history.VersionsStory.at;
import static orgami.engine.history.VersionsStory.write;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.Repository;
import orgami.engine.history.FolderChanges.Point;
import orgami.engine.history.NoteChanges.Summary;
import orgami.store.WorkspaceSettings;

class FolderChangesTest {
  @TempDir private Path directory;
  private VersionsStory story;
  private Path here;
  private Repository repository;

  @BeforeEach
  void tellTheStory() throws Exception {
    story = new VersionsStory(directory);
    here = story.here;
    repository = story.open(here);
  }

  @AfterEach
  void close() {
    story.close();
  }

  private Point commit(int number) {
    return new Point.Commit(story.id(number));
  }

  private Point now() {
    return new Point.Now(VersionsStory.files(here));
  }

  private FolderChanges between(Point from, Point to) throws Exception {
    return FolderChanges.between(
        repository, from, to, VersionsStory.workspace(here), VersionsStory.settings());
  }

  private String said(FolderChanges changes) {
    return changes.notes().stream()
        .map(note ->
            note.kind()
                + " "
                + name(note.file())
                + note.formerFile().map(former -> " < " + name(former)).orElse(""))
        .collect(Collectors.joining("\n"));
  }

  private String name(Path file) {
    return here.relativize(file).toString().replace('\\', '/');
  }

  private static ChangedNote note(FolderChanges changes, String name) {
    return changes.notes().stream()
        .filter(note -> note.file().endsWith(name))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void theWholeStoryIsOneListOfNotes() throws Exception {
    FolderChanges changes = between(commit(1), commit(12));
    assertEquals(
        """
        CHANGED agenda.org
        CHANGED notes/again.org
        RENAMED notes/project.org < notes/plan.org
        CHANGED old.org_archive\
        """,
        said(changes));
    assertEquals(
        new Summary(2, 1, 0, 0, 0, 0),
        note(changes, "agenda.org").changes().orElseThrow().summary());
    ChangedNote renamed = note(changes, "project.org");
    assertEquals(new NotePlace.InCommit(story.id(1), "notes/plan.org"), renamed.before());
    assertEquals(new NotePlace.InCommit(story.id(12), "notes/project.org"), renamed.after());
    assertEquals(1, renamed.changes().orElseThrow().added().size());
    assertEquals(List.of(), renamed.changes().orElseThrow().removed());
  }

  @Test
  void whatTheOtherMachineBrought() throws Exception {
    FolderChanges changes = between(commit(7), commit(10));
    assertEquals("CHANGED notes/garden.org\nDELETED notes/lost.org", said(changes));
    ChangedNote deleted = note(changes, "lost.org");
    assertEquals(new NotePlace.Nothing(), deleted.after());
    assertEquals(VersionsStory.LOST, deleted.changes().orElseThrow().earlierText());
  }

  @Test
  void anInstantIsTheLastCommitBeforeIt() throws Exception {
    assertEquals("MADE notes/lost.org", said(between(new Point.At(at(1, 10)), commit(5))));
    assertEquals("", said(between(new Point.At(at(2, 0)), new Point.At(at(3, 0)))));
    assertEquals(
        """
        MADE agenda.org
        MADE notes/again.org
        MADE notes/garden.org
        MADE notes/plan.org
        MADE old.org_archive\
        """,
        said(between(new Point.At(at(0, 0)), new Point.At(at(0, 9)))));
  }

  @Test
  void onlyFilesOfTheWorkspaceAreNotes() throws Exception {
    WorkspaceSettings withoutArchives =
        new WorkspaceSettings(
            List.of(here), List.of("**/*.org"), List.of("**/again.org"), List.of(), 1 << 20);
    FolderChanges changes =
        FolderChanges.between(
            repository, commit(1), commit(12), withoutArchives, VersionsStory.settings());
    assertEquals("CHANGED agenda.org\nRENAMED notes/project.org < notes/plan.org", said(changes));

    Files.createDirectories(here.resolve("private"));
    Files.move(here.resolve("notes/garden.org"), here.resolve("private/garden.org"));
    String gone = story.commit(here, at(5, 8), "hidden");
    assertEquals("DELETED notes/garden.org", said(between(commit(12), new Point.Commit(gone))));
    assertEquals("MADE notes/garden.org", said(between(new Point.Commit(gone), commit(12))));
  }

  // Now

  @Test
  void nothingChangedSinceTheLastCommit() throws Exception {
    assertEquals("", said(between(commit(12), now())));
    assertEquals(said(between(commit(1), commit(12))), said(between(commit(1), now())));
    Point now = now();
    assertThrows(IllegalArgumentException.class, () -> between(now, commit(1)));
  }

  @Test
  void whatIsNotCommittedCounts() throws Exception {
    write(here, "agenda.org", "* DONE Water the plants\n");
    write(here, "notes/new.org", "* New\n");
    Files.delete(here.resolve("notes/garden.org"));
    write(here, "readme.txt", "three\n");
    FolderChanges changes = between(commit(12), now());
    assertEquals("CHANGED agenda.org\nDELETED notes/garden.org\nMADE notes/new.org", said(changes));
    assertEquals(
        new Summary(0, 0, 2, 0, 0, 0),
        note(changes, "agenda.org").changes().orElseThrow().summary());
    // Once it is committed, a change made since goes on top of it.
    Point all = new Point.Commit(story.commit(here, at(5, 8), "all"));
    assertEquals("", said(between(all, now())));
    write(here, "notes/new.org", "* New\nText.\n");
    assertEquals("CHANGED notes/new.org", said(between(all, now())));
    assertEquals(
        "CHANGED agenda.org\nDELETED notes/garden.org\nMADE notes/new.org",
        said(between(commit(12), now())));
  }

  @Test
  void aNoteRenamedAndNotCommittedIsOneNote() throws Exception {
    // As it was, and with one line more than before.
    Files.move(here.resolve("notes/garden.org"), here.resolve("notes/yard.org"));
    Files.delete(here.resolve("notes/project.org"));
    write(
        here,
        "notes/works.org",
        "#+TITLE: Plan\n\nFirst the fence.\nThen the gate.\nThen the path.\nThen rest.\n");
    write(here, "notes/other.org", "* Of its own\n");
    assertEquals(
        """
        MADE notes/other.org
        RENAMED notes/works.org < notes/project.org
        RENAMED notes/yard.org < notes/garden.org\
        """,
        said(between(commit(12), now())));
    // The commits renamed it once already.
    ChangedNote twice = note(between(commit(1), now()), "works.org");
    assertEquals(Optional.of(here.resolve("notes/plan.org")), twice.formerFile());
    assertEquals(
        "#+TITLE: Plan\n\nFirst the fence.\nThen the gate.\n",
        twice.changes().orElseThrow().earlierText());
  }

  @Test
  void whatIsAgainAsItWasDidNotChange() throws Exception {
    // Taken out by the ninth commit, and put back now.
    write(here, "notes/garden.org", VersionsStory.GARDEN_WITH_PASSAGE);
    assertFalse(said(between(commit(8), now())).contains("garden"));
    assertEquals("CHANGED notes/garden.org", said(between(commit(12), now())));
    // Made by the fifth, deleted by the eighth, made again now.
    write(here, "notes/lost.org", VersionsStory.LOST);
    assertFalse(said(between(commit(5), now())).contains("lost"));
    // Made after the first and deleted now: it was at neither moment.
    write(here, "notes/brief.org", "* Brief\n");
    story.commit(here, at(5, 8), "brief");
    Files.delete(here.resolve("notes/brief.org"));
    assertFalse(said(between(commit(12), now())).contains("brief"));
  }

  @Test
  void aNoteThatIsNoTextIsListedAndNotCompared() throws Exception {
    Files.write(here.resolve("notes/garden.org"), new byte[] {'*', ' ', (byte) 0xff, '\n'});
    ChangedNote note = note(between(commit(12), now()), "garden.org");
    assertEquals(Optional.empty(), note.changes());
    Point bad = new Point.Commit(story.commit(here, at(5, 8), "bad"));
    assertEquals(Optional.empty(), note(between(commit(12), bad), "garden.org").changes());
  }

  @Test
  void aRepositoryWithoutACommitHasNothingButNewNotes() throws Exception {
    Path empty = Files.createDirectory(story.here.resolveSibling("empty"));
    story.git(empty, "init", "--quiet", "--initial-branch=main");
    write(empty, "a.org", "* A\n");
    FolderChanges changes =
        FolderChanges.between(
            story.open(empty),
            new Point.At(at(9, 0)),
            new Point.Now(VersionsStory.files(empty)),
            VersionsStory.workspace(empty),
            VersionsStory.settings());
    assertEquals(1, changes.notes().size());
    assertEquals(ChangedNote.Kind.MADE, changes.notes().getFirst().kind());
  }

  @Test
  void lookingWritesNothing() throws Exception {
    write(here, "agenda.org", "* Other\n");
    byte[] index = Files.readAllBytes(here.resolve(".git/index"));
    String before = status();
    for (ChangedNote note : between(commit(1), now()).notes()) {
      note.changes();
    }
    assertArrayEquals(index, Files.readAllBytes(here.resolve(".git/index")));
    assertEquals(before, status());
  }

  private String status() throws IOException {
    return story.git(here, "--no-optional-locks", "status", "--porcelain");
  }
}
