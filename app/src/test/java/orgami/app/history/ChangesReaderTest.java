package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.history.ChangesReader.Details;
import orgami.app.history.ChangesReader.Nothing;
import orgami.app.history.ChangesReader.Target;
import orgami.app.testing.HeadlessFx;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.history.ChangedNote;
import orgami.engine.history.VersionId;
import orgami.engine.history.VersionsStory;
import orgami.engine.preferences.Preferences;

@ExtendWith(HeadlessFx.class)
class ChangesReaderTest {
  private static final LocalDate LAST_DAY = VersionsStory.FIRST_DAY.plusDays(4);

  @TempDir private Path directory;
  private VersionsStory story;

  @BeforeEach
  void prepare() throws IOException {
    story = new VersionsStory(directory);
  }

  @AfterEach
  void close() {
    story.close();
  }

  private ChangesReader reader() {
    return new ChangesReader(
        new ChangesFolder(
            where -> new GitProcess(story.starter(), where, GitEnvironment.inherited()),
            story.here,
            VersionsStory.workspace(story.here),
            Preferences.DEFAULTS,
            VersionsStory.files(story.here).files(),
            LAST_DAY,
            ZoneOffset.UTC));
  }

  /** What the listener was given, in order. */
  private static final class Heard implements ChangesReader.Listener {
    final List<ChangedNote> notes = new ArrayList<>();
    final List<Details> details = new ArrayList<>();

    @Override
    public void notes(List<ChangedNote> found) {
      notes.addAll(found);
    }

    @Override
    public void details(int index, Details one) {
      assertEquals(details.size(), index);
      details.add(one);
    }
  }

  private Heard read(ChangesPeriod period, BooleanSupplier cancelled) throws GitException {
    Heard heard = new Heard();
    assertEquals(Optional.empty(), reader().read(period, Optional.empty(), cancelled, heard));
    return heard;
  }

  @Test
  void nothingIsReadOnTheThreadOfTheWindow() {
    ChangesReader reader = reader();
    HeadlessFx.run(() -> {
      assertThrows(
          IllegalStateException.class,
          () -> reader.read(new ChangesPeriod.Today(), Optional.empty(), () -> false, new Heard()));
      assertThrows(
          IllegalStateException.class,
          () -> reader.brought(new Received.Range(story.id(7), story.id(10))));
    });
  }

  @Test
  void noNoteIsReadOnceNobodyWaits() throws GitException {
    Heard heard = read(new ChangesPeriod.SevenDays(), () -> true);
    assertEquals(5, heard.notes.size());
    assertEquals(List.of(), heard.details);
  }

  @Test
  void theEntriesDoneAddedAndMovedHaveTheirTitles() throws IOException, GitException {
    VersionsStory.write(
        story.here, "agenda.org", "* DONE Water the plants\n* DONE Call the plumber\n");
    story.commit(story.here, VersionsStory.at(3, 23), "before");
    VersionsStory.write(
        story.here,
        "agenda.org",
        "* DONE Call [[https://example.org][the plumber]]\n"
            + "* DONE Water the plants\n* TODO New\n");
    Heard heard = read(new ChangesPeriod.Today(), () -> false);
    Details details = heard.details.getFirst();
    assertEquals(List.of("New"), details.added());
    assertEquals(1, details.moved().size());
    assertTrue(details.moved().getFirst().matches("Call the plumber|Water the plants"));
  }

  @Test
  void aNoteThatIsNoTextDoesNotStopTheOthers() throws IOException, GitException {
    Files.write(story.here.resolve("a-bad.org"), new byte[] {'*', ' ', (byte) 0xff, '\n'});
    story.commit(story.here, VersionsStory.at(4, 9), "bad");
    Heard heard = read(new ChangesPeriod.Today(), () -> false);
    assertEquals(3, heard.details.size());
    assertEquals(Details.UNREADABLE, heard.details.getFirst());
    assertEquals(List.of("Call the plumber"), heard.details.get(1).done());
  }

  @Test
  void aNoteThatWasMadeIsComparedWithWhatWasNotThere() throws IOException, GitException {
    VersionsStory.write(story.here, "notes/new.org", "* New\n");
    ChangesPeriod today = new ChangesPeriod.Today();
    ChangedNote note =
        read(today, () -> false).notes.stream()
            .filter(one -> one.file().endsWith("new.org"))
            .findFirst()
            .orElseThrow();
    assertEquals(
        Optional.of(
            new Target.InNote(
                story.here.resolve("notes/new.org"),
                new VersionId.Now(),
                new VersionId.Commit(story.id(10), "notes/new.org"))),
        reader().target(note, today, Optional.empty()));
  }

  /** It changed between the start of the period and its deletion. */
  @Test
  void aDeletedNoteHasTheTextThatItHadLast() throws IOException, GitException {
    VersionsStory.write(story.here, "notes/garden.org", "Changed.\n");
    story.commit(story.here, VersionsStory.at(4, 9), "changed");
    Files.delete(story.here.resolve("notes/garden.org"));
    ChangesPeriod today = new ChangesPeriod.Today();
    ChangedNote note =
        read(today, () -> false).notes.stream()
            .filter(one -> one.kind() == ChangedNote.Kind.DELETED)
            .findFirst()
            .orElseThrow();
    Target.Deleted deleted =
        assertInstanceOf(
            Target.Deleted.class, reader().target(note, today, Optional.empty()).orElseThrow());
    assertEquals("Changed.\n", deleted.last().orElseThrow().file().document().source().text());
  }

  @Test
  void thereIsNoListWithoutAnExchange() throws GitException {
    assertEquals(
        Optional.of(Nothing.NO_EXCHANGE),
        reader()
            .read(new ChangesPeriod.SinceExchange(), Optional.empty(), () -> false, new Heard()));
  }
}
