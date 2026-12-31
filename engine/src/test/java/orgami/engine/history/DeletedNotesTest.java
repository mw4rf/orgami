package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static orgami.engine.history.VersionsStory.at;
import static orgami.engine.history.VersionsStory.write;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.TextContent;
import orgami.engine.history.DeletedNotes.DeletedNote;

class DeletedNotesTest {
  @TempDir private Path directory;
  private VersionsStory story;
  private Path here;

  @BeforeEach
  void tellTheStory() throws Exception {
    story = new VersionsStory(directory);
    here = story.here;
  }

  @AfterEach
  void close() {
    story.close();
  }

  private List<DeletedNote> deleted() throws Exception {
    return DeletedNotes.of(story.open(here), VersionsStory.workspace(here));
  }

  /** Neither the note that was renamed, nor the one that was made again. */
  @Test
  void onlyTheNoteThatIsGoneIsListed() throws Exception {
    List<DeletedNote> notes = deleted();
    assertEquals(1, notes.size());
    DeletedNote lost = notes.getFirst();
    assertEquals(here.resolve("notes/lost.org"), lost.file());
    assertEquals(story.id(8), lost.commit().id());
    assertEquals(at(3, 9), lost.commit().instant());
    assertEquals(new NotePlace.InCommit(story.id(6), "notes/lost.org"), lost.last());
    assertEquals(
        VersionsStory.LOST,
        assertInstanceOf(
                TextContent.Found.class,
                story.open(here).text(lost.last().commit(), lost.last().path()))
            .source()
            .text());
  }

  @Test
  void theLastDeletionOfEachComesFirst() throws Exception {
    write(here, "notes/lost.org", "* Back\n");
    assertEquals(List.of(), deleted());
    String back = story.commit(here, at(5, 8), "back");
    Files.delete(here.resolve("notes/lost.org"));
    String again = story.commit(here, at(5, 9), "and gone");
    Files.delete(here.resolve("old.org_archive"));
    Files.delete(here.resolve("readme.txt"));
    String more = story.commit(here, at(5, 10), "more");
    // Not committed yet.
    Files.delete(here.resolve("agenda.org"));

    List<DeletedNote> notes = deleted();
    assertEquals(
        List.of(here.resolve("old.org_archive"), here.resolve("notes/lost.org")),
        notes.stream().map(DeletedNote::file).toList());
    assertEquals(List.of(more, again), notes.stream().map(note -> note.commit().id()).toList());
    assertEquals(back, notes.getLast().last().commit());
  }

  @Test
  void aWorkspaceElsewhereHasNone() throws Exception {
    assertEquals(
        List.of(), DeletedNotes.of(story.open(here), VersionsStory.workspace(story.there)));
  }
}
