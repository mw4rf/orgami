package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.engine.history.VersionsStory.at;
import static orgami.engine.history.VersionsStory.write;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.git.GitException;
import orgami.engine.history.DayChanges.DoneEntry;

class DayChangesTest {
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

  private DayChanges day(int day, ZoneId zone) throws Exception {
    return DayChanges.of(
        story.open(here),
        VersionsStory.FIRST_DAY.plusDays(day),
        zone,
        VersionsStory.workspace(here),
        VersionsStory.settings());
  }

  private DayChanges day(int day) throws Exception {
    return day(day, ZoneOffset.UTC);
  }

  private List<String> notes(DayChanges changes) {
    return changes.notes().stream()
        .map(note -> note.kind() + " " + here.relativize(note.file()).toString().replace('\\', '/'))
        .toList();
  }

  private static List<String> done(DayChanges changes) {
    return changes.done().stream().map(DoneEntry::title).toList();
  }

  private static ChangedNote note(DayChanges changes, String name) {
    return changes.notes().stream()
        .filter(note -> note.file().endsWith(name))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void eachDayHasItsNotes() throws Exception {
    assertEquals(
        List.of(
            "MADE agenda.org",
            "MADE notes/again.org",
            "MADE notes/garden.org",
            "MADE notes/plan.org",
            "MADE old.org_archive"),
        notes(day(0)));
    assertEquals(
        List.of(
            "DELETED notes/again.org",
            "CHANGED notes/garden.org",
            "MADE notes/lost.org",
            "RENAMED notes/project.org"),
        notes(day(1)));
    assertTrue(day(2).isEmpty());
    assertEquals(
        List.of("MADE notes/again.org", "CHANGED notes/garden.org", "DELETED notes/lost.org"),
        notes(day(3)));
    DayChanges last = day(4);
    assertEquals(List.of("CHANGED agenda.org", "CHANGED old.org_archive"), notes(last));
    assertEquals(List.of("Call the plumber"), done(last));
    DoneEntry entry = last.done().getFirst();
    assertEquals(1, entry.entry());
    assertEquals(24, entry.heading().start());
    assertEquals(new NotePlace.InCommit(story.id(11), "agenda.org"), entry.note().after());
  }

  /** From the last version before the day to the last one of the day. */
  @Test
  void theVersionsOfADayAreItsEnds() throws Exception {
    write(here, "agenda.org", "* TODO Buy seeds\n* TODO Rest\n");
    story.commit(here, at(5, 8), "one");
    write(here, "agenda.org", "* DONE Buy seeds\n* TODO Rest\n");
    String two = story.commit(here, at(5, 9), "two");
    write(here, "agenda.org", "* DONE Buy seeds\n* TODO Rest\nLong.\n");
    String last = story.commit(here, at(5, 23), "three");
    write(here, "agenda.org", "* DONE Buy seeds\n* DONE Rest\nLong.\n");
    story.commit(here, at(6, 0), "the next day");

    DayChanges day = day(5);
    ChangedNote agenda = note(day, "agenda.org");
    assertEquals(new NotePlace.InCommit(story.id(12), "agenda.org"), agenda.before());
    assertEquals(new NotePlace.InCommit(last, "agenda.org"), agenda.after());
    assertEquals(List.of("Buy seeds"), done(day));
    // One hour further east the last commit of the day is of the next one.
    ZoneId east = ZoneOffset.ofHours(1);
    assertEquals(List.of("Buy seeds"), done(day(5, east)));
    ChangedNote inTheEast = note(day(6, east), "agenda.org");
    assertEquals(new NotePlace.InCommit(two, "agenda.org"), inTheEast.before());
    assertEquals(new NotePlace.InCommit(last, "agenda.org"), note(day(6), "agenda.org").before());
    assertEquals(List.of("Rest"), done(day(6)));
  }

  /** What was deleted is the note as it was then, not as the day began. */
  @Test
  void theLastVersionOfADeletedNoteIsTheOneThatWasDeleted() throws Exception {
    write(here, "agenda.org", "* DONE Buy seeds\n");
    String changed = story.commit(here, at(5, 8), "changed");
    write(here, "notes/other.org", "* Other\n");
    String between = story.commit(here, at(5, 9), "another note");
    Files.delete(here.resolve("agenda.org"));
    story.commit(here, at(5, 10), "deleted");

    DayChanges day = day(5);
    ChangedNote agenda = note(day, "agenda.org");
    assertEquals(ChangedNote.Kind.DELETED, agenda.kind());
    assertEquals(new NotePlace.InCommit(story.id(12), "agenda.org"), agenda.before());
    assertEquals(new NotePlace.InCommit(between, "agenda.org"), day.last(agenda));
    assertEquals(
        story.git(here, "rev-parse", changed + ":agenda.org"),
        story.git(here, "rev-parse", between + ":agenda.org"));
    ChangedNote other = note(day, "other.org");
    assertEquals(other.after(), day.last(other));
  }

  @Test
  void theSearchForTheCommitsCanBeEnded() throws Exception {
    GitException ended =
        assertThrows(
            GitException.class,
            () ->
                DayChanges.of(
                    story.open(here),
                    VersionsStory.FIRST_DAY,
                    ZoneOffset.UTC,
                    VersionsStory.workspace(here),
                    VersionsStory.settings(),
                    Runnable::run));
    assertEquals(GitException.Kind.INTERRUPTED, ended.kind());
  }

  @Test
  void aNoteRenamedDuringTheDayIsOneNote() throws Exception {
    write(here, "notes/garden.org", VersionsStory.GARDEN + "A pond.\n");
    story.commit(here, at(5, 8), "a pond");
    Files.move(here.resolve("notes/garden.org"), here.resolve("notes/yard.org"));
    story.commit(here, at(5, 9), "renamed");
    write(here, "notes/yard.org", VersionsStory.GARDEN + "A pond.\nA frog.\n");
    story.commit(here, at(5, 10), "a frog");
    // And one that was there for an hour, and one that is as it was.
    write(here, "notes/brief.org", "* Brief\n");
    write(here, "agenda.org", "* Other\n");
    String before = Files.readString(here.resolve("notes/again.org"));
    write(here, "notes/again.org", "* Other\n");
    story.commit(here, at(5, 11), "brief");
    Files.delete(here.resolve("notes/brief.org"));
    write(here, "notes/again.org", before);
    story.commit(here, at(5, 12), "gone");

    DayChanges day = day(5);
    assertEquals(List.of("CHANGED agenda.org", "RENAMED notes/yard.org"), notes(day));
    ChangedNote yard = note(day, "yard.org");
    assertEquals(new NotePlace.InCommit(story.id(12), "notes/garden.org"), yard.before());
    assertEquals(1, yard.changes().orElseThrow().added().size());
  }

  /** The two clones change the agenda on one day, and it is put together on the next one. */
  @Test
  void whatTwoMachinesDidTheSameDayIsThere() throws Exception {
    Path there = story.there;
    story.git(there, "pull", "--quiet", "--ff-only");
    String text =
        """
        * DONE Water the plants
        * TODO One
        a
        b
        c
        * TODO Two
        """;
    write(there, "agenda.org", text);
    String base = story.commit(there, at(5, 8), "a base");
    story.git(there, "push", "--quiet");
    story.git(here, "pull", "--quiet", "--ff-only");
    write(here, "agenda.org", text.replace("TODO One", "DONE One"));
    story.commit(here, at(6, 8), "one");
    write(there, "agenda.org", text.replace("TODO Two", "DONE Two"));
    String two = story.commit(there, at(6, 9), "two");
    story.git(there, "push", "--quiet");
    story.git(here, "fetch", "--quiet");
    story.dated(here, at(7, 8), "merge", "--quiet", "--no-edit", "origin/main");

    DayChanges day = day(6);
    assertEquals(List.of("CHANGED agenda.org"), notes(day));
    // Never one machine against the other: that would take back what the first one did.
    assertEquals(new NotePlace.InCommit(base, "agenda.org"), day.notes().getFirst().before());
    assertEquals(new NotePlace.InCommit(two, "agenda.org"), day.notes().getFirst().after());
    assertEquals(List.of("Two", "One"), done(day));
  }
}
