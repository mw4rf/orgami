package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NewNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.PreferencesResult;

/** The recipes of docs/emacs.md, with files as org-roam and org-journal make them. */
class EmacsDailyNotesTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate DAY = LocalDate.of(2024, 2, 9);
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 9, 6, 50, 7);
  private static final String ID = "11111111-1111-4111-8111-000000000001";
  private static final String DRAWER = ":PROPERTIES:\n:ID:       " + ID + "\n:END:\n";
  private static final String FIRST = "22222222-2222-4222-8222-000000000002";

  private final Preferences roam = recipe("With org-roam dailies");
  private final Preferences journal = recipe("With org-journal");

  private static Preferences recipe(String title) {
    String page;
    try {
      page =
          Files.readString(
              Path.of(System.getProperty("orgami.repository.directory"), "docs/emacs.md"));
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    Matcher found = Pattern.compile("(?s)### " + title + "\n.*?```toml\n(.*?)```").matcher(page);
    assertTrue(found.find(), title);
    PreferencesResult read = new PreferencesReader().read(found.group(1));
    assertEquals(List.of(), read.problems(), title);
    return read.preferences();
  }

  private static NoteWriter writer(Preferences preferences) {
    return new NoteWriter(preferences, () -> ID, NOW);
  }

  private static DailyNote daily(Preferences preferences, WorkspaceIndex index) {
    return writer(preferences).daily(index, List.of(ROOT), DAY).orElseThrow();
  }

  private static String made(Preferences preferences, String name) {
    DailyNote.Missing note =
        assertInstanceOf(DailyNote.Missing.class, daily(preferences, WorkspaceIndex.EMPTY));
    assertEquals(ROOT.resolve(name), note.file());
    return assertInstanceOf(CreateFile.class, note.operation()).text();
  }

  /** Adds a line as the window does, through the gate, and returns the new text. */
  private static String added(Preferences preferences, String text) {
    var operation = writer(preferences).entry(" Saw a heron ", DAY);
    var result = Harness.run(operation, Harness.file(preferences, text), -1, preferences, NOW);
    return assertInstanceOf(Harness.Result.Written.class, result).after().text();
  }

  @Test
  void anOrgRoamDailyIsMadeAsItsTemplateSays() {
    assertEquals(
        ":PROPERTIES:\n:ID:       "
            + ID
            + "\n:CREATED:  [2024-02-09 Fri 06:50]\n:END:\n"
            + "#+title: 2024-02-09\n#+filetags: :journal:\n",
        made(roam, "daily/2024-02-09.org"));
  }

  @Test
  void anOrgJournalFileIsMadeAsItsTemplateSays() {
    assertEquals("* 09/02/2024\n" + DRAWER, made(journal, "journal/20240209.org"));
  }

  @Test
  void aLineGoesToTheEndOfAnOrgRoamDaily() {
    String text =
        ":PROPERTIES:\n:ID:       "
            + FIRST
            + "\n:CREATED:  [2024-02-09 Fri 05:10]\n:END:\n"
            + "#+title: 2024-02-09\n#+filetags: :journal:\n"
            + "* 05:10 Fed the hens\nThree eggs.\n** Later\n";
    assertEquals(text + "* 06:50 Saw a heron\n", added(roam, text));
  }

  /** The heading after the first one shows that the line is not put at the end of the file. */
  @Test
  void aLineGoesUnderTheHeadingOfAnOrgJournalFile() {
    String day =
        "* 09/02/2024\n:PROPERTIES:\n:ID:       "
            + FIRST
            + "\n:END:\n** 05:10 Fed the hens\nThree eggs.\n";
    String line = "** 06:50 Saw a heron\n";
    assertEquals(day + line, added(journal, day));
    assertEquals(day + line + "* Other\n", added(journal, day + "* Other\n"));
    assertEquals("* 09/02/2024\n" + line, added(journal, "* 09/02/2024\n"));
  }

  @Test
  void withoutAHeadingThereIsNoPlaceUnderIt() {
    var operation = writer(journal).entry("x", DAY);
    assertEquals(
        new Harness.Result.Unwritten(new Outcome.Refused(Refusal.TARGET_NOT_FOUND, 0)),
        Harness.run(operation, Harness.file(journal, "#+title: x\n"), -1, journal, NOW));
  }

  @Test
  void anOrgRoamNoteIsNamedByItsTimeAndTitle() {
    Preferences preferences = recipe("With org-roam notes");
    NewNote.Planned note =
        assertInstanceOf(
            NewNote.Planned.class,
            writer(preferences)
                .note("L'\u00E9t\u00E9 -- of the Herons!", ROOT.resolve("notes"), List.of(), DAY));
    assertEquals(ROOT.resolve("notes/20240209065007-l_ete_of_the_herons.org"), note.file());
    assertEquals(
        ":PROPERTIES:\n:ID:       " + ID + "\n:END:\n#+title: L'\u00E9t\u00E9 -- of the Herons!\n",
        note.operation().text());
  }

  /** The files of both programs may be there: the name of a new one wins, both are told. */
  @Test
  void otherNamesAreFoundAndToldAndNeverGiven() {
    Preferences both =
        orgami.engine.Files.preferences(
            "notes.daily = { directory = \"daily\", also_named = [\"{yyyy}{MM}{dd}.org\"] }");
    Path own = ROOT.resolve("daily/2024-02-09.org");
    Path other = ROOT.resolve("daily/20240209.org");
    assertEquals(new DailyNote.InFile(other), daily(both, index(other)));
    assertEquals(List.of(), writer(both).others(index(other), List.of(ROOT), DAY));
    assertEquals(new DailyNote.InFile(own), daily(both, index(other, own)));
    assertEquals(List.of(other), writer(both).others(index(other, own), List.of(ROOT), DAY));
    assertEquals(
        own, assertInstanceOf(DailyNote.Missing.class, daily(both, WorkspaceIndex.EMPTY)).file());
    // The text says nothing of the day.
    Path misnamed = ROOT.resolve("daily/9-feb.org");
    assertInstanceOf(DailyNote.Missing.class, daily(both, index(misnamed)));
  }

  private static WorkspaceIndex index(Path... files) {
    return WorkspaceIndex.of(
        List.of(files).stream()
            .map(file ->
                FileIndex.of(
                    orgami.engine.Files.file(file.toString(), "", "#+title: 2024-02-09\n")))
            .toList());
  }

  /** A heading that is a date in a date tree keeps its lines below it. */
  @Test
  void inADateTreeTheLineGoesUnderItsDay() {
    Preferences tree = orgami.engine.Files.preferences("notes.daily.mode = \"datetree\"\n");
    String text = "* 2024\n** 2024-02 February\n*** 2024-02-09 Friday\n*** 2024-02-10 Saturday\n";
    assertEquals(text.replace("Friday\n", "Friday\n**** 06:50 Saw a heron\n"), added(tree, text));
  }

  @Test
  void identifiersFollowThePreference() {
    Preferences never =
        orgami.engine.Files.preferences(
            "ids.ensure = \"never\"\nnotes.daily.entry = \"* {text} at {now}\"\n");
    assertEquals(
        Optional.of("Saw a heron at [2024-02-09 Fri 06:50]"),
        Optional.of(writer(never).entry("Saw a heron", DAY).entry().title()));
    assertEquals(List.of(), writer(never).entry("x", DAY).entry().properties());
    String text = "* 09/02/2024\n** 05:10 Fed the hens\n";
    Preferences created =
        orgami.engine.Files.preferences(
            "ids.ensure = \"created\"\nnotes.daily.entry_under = \"first-heading\"\n");
    assertEquals(text + "** 06:50 Saw a heron\n" + DRAWER, added(created, text));
  }
}
