package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.note.NewNoteSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.FileOutline;
import orgami.store.FileLook;

/** The three things that {@code notes.daily.tasks} makes of a task in the note of a day. */
@ExtendWith(HeadlessFx.class)
class DayTasksTest {
  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000002");
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
  private static final String NO_ID = "[ids]\nensure = \"never\"\n[log]\ndone = \"none\"\n";
  private static final String TASK = "* 09:00 Hens\n* Heron\nText\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
  }

  @AfterEach
  void close() {
    if (note != null) {
      note.close();
    }
    files.close();
  }

  private void open(String tasks) {
    open(tasks, "", Language.ENGLISH);
  }

  private void open(String tasks, String more, Language language) {
    note =
        new NoteWindow(
            files,
            "* One\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
            NO_ID + "[notes.daily]\ntasks = \"" + tasks + "\"\n" + more,
            language);
    HeadlessFx.run(() -> note.workbench.notebook().setIdentifiers(() -> NEW));
  }

  /** Another day than today: the day of the note counts. */
  private Path yesterday() {
    return files.root().resolve("journal").resolve(TODAY.minusDays(1) + ".org");
  }

  private Path today() {
    return files.root().resolve("journal").resolve(TODAY + ".org");
  }

  private void awaitText(Path file, String expected) {
    HeadlessFx.waitUntil("text", () -> FileLook.isThere(file) && files.read(file).equals(expected));
  }

  private void edit(Path file, int caret) {
    FileOutline outline = note.session.stateProperty().get().content().outline(file).orElseThrow();
    HeadlessFx.run(() -> {
      note.workbench.edit(Passage.wholeFile(outline));
      note.editor().moveTo(caret);
      note.editor().requestFocus();
    });
    HeadlessFx.awaitLayout(note.scene);
  }

  // --- schedule ----------------------------------------------------------------

  @Test
  void aStateGivenInTheEditorSchedulesForTheDayOfTheNote() {
    files.write("journal/2026-12-01.org", TASK);
    open("schedule");
    edit(yesterday(), TASK.indexOf("Heron"));
    note.run(CommandId.CYCLE_STATE);
    String scheduled = "* 09:00 Hens\n* TODO Heron\nSCHEDULED: <2026-12-01 Tue>\nText\n";
    assertEquals(scheduled, note.text());
    // It is a text as another: one undo takes it back, and nothing is written before the save.
    assertEquals(TASK, files.read(yesterday()));
    HeadlessFx.run(() -> note.editor().undo());
    assertEquals(TASK, note.text());
    note.run(CommandId.CYCLE_STATE);
    note.run(CommandId.SAVE);
    note.awaitSaved();
    assertEquals(scheduled, files.read(yesterday()));

    // The date is there: nothing more is written.
    note.run(CommandId.CYCLE_STATE);
    assertEquals(scheduled.replace("TODO", "DONE"), note.text());
  }

  @ParameterizedTest
  @ValueSource(strings = {"off", "show"})
  void otherwiseAStateIsAStateOnly(String tasks) {
    files.write("journal/2026-12-01.org", TASK);
    open(tasks);
    edit(yesterday(), TASK.indexOf("Heron"));
    note.run(CommandId.CYCLE_STATE);
    assertEquals(TASK.replace("Heron", "TODO Heron"), note.text());
  }

  /** Neither another file nor a text that is typed is concerned. */
  @Test
  void onlyACommandInTheNoteOfADaySchedules() {
    files.write("journal/2026-12-01.org", TASK);
    files.write("other.org", TASK);
    open("schedule");
    edit(files.root().resolve("other.org"), TASK.indexOf("Heron"));
    note.run(CommandId.CYCLE_STATE);
    assertEquals(TASK.replace("Heron", "TODO Heron"), note.text());
    note.run(CommandId.SAVE);
    note.awaitSaved();

    edit(yesterday(), TASK.indexOf("Heron"));
    note.typeKeys("TODO ");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    assertEquals(TASK.replace("Heron", "TODO Heron"), files.read(yesterday()));
  }

  @Test
  void aTaskAddedToTheNoteIsScheduled() {
    files.write("journal/2026-12-02.org", TASK);
    open("schedule", "entry = \"* TODO {HH}:{mm} {text}\"\n", Language.ENGLISH);
    note.run(CommandId.ADD_TO_DAILY_NOTE);
    HeadlessFx.waitUntil(
        "sheet", () -> note.scene.getRoot().lookup(".note-sheet") instanceof NewNoteSheet);
    HeadlessFx.run(
        () -> ((NewNoteSheet) note.scene.getRoot().lookup(".note-sheet")).title().setText("Eggs"));
    note.press("notes.add.create");
    awaitText(today(), TASK + "* TODO 09:30 Eggs\nSCHEDULED: <2026-12-02 Wed>\n");
  }

  private void capture(String title) {
    HeadlessFx.waitUntil("enabled", () -> note.isEnabled(CommandId.CAPTURE_HERE));
    note.run(CommandId.CAPTURE_HERE);
    HeadlessFx.run(() -> {
      note.workbench.captures().sheet().title().requestFocus();
      note.workbench.captures().sheet().title().setText(title);
    });
    HeadlessFx.waitUntil(
        "lines", () -> !note.workbench.captures().sheet().lines().lines().isEmpty());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !note.window.sheets().openProperty().get());
  }

  @Test
  void aTaskCapturedInTheNoteIsScheduledUnlessItHasADate() {
    files.write("journal/2026-12-01.org", TASK);
    open("schedule");
    note.select("Heron");
    capture("TODO Eggs");
    String first = TASK + "** TODO Eggs\nSCHEDULED: <2026-12-01 Tue>\n";
    awaitText(yesterday(), first);
    note.select("Heron");
    capture("Milk");
    awaitText(yesterday(), first.replace("Text\n", "Text\n** Milk\n"));
  }

  // --- show --------------------------------------------------------------------

  private AgendaListView agenda() {
    return note.workbench.dayPage().agenda().list();
  }

  private void awaitEntries(String... titles) {
    HeadlessFx.waitUntil(
        "agenda",
        () ->
            agenda().statusProperty().get() == AgendaListView.Status.READY
                && rows().stream().map(EntryRow::plainTitle).toList().equals(List.of(titles)));
  }

  private List<EntryRow> rows() {
    return fx(() ->
        agenda().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList());
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void theOpenTasksOfTheNoteAreOnItsDayUntilTheyAreDone(Language language) {
    String text = "* TODO Heron\n* DONE Hens\n* Eggs\n* TODO Milk\nSCHEDULED: <2027-01-04 Mon>\n";
    files.write("journal/2026-12-02.org", text);
    open("show", "", language);
    note.run(CommandId.SHOW_DAY_NOTE);
    awaitEntries("Heron");
    var mark = rows().getFirst().dates().getLast();
    assertEquals(language == Language.FRENCH ? "Note, Aujourd’hui" : "Note, Today", mark.text());
    assertTrue(
        mark.description()
            .startsWith(language == Language.FRENCH ? "Dans la note du " : "In the note of "));
    assertTrue(mark.stamp().isEmpty());
    assertEquals(text, files.read(today()));
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("day-tasks-" + language.name().toLowerCase(Locale.ROOT), note.scene);

    files.write("journal/2026-12-02.org", text.replace("TODO Heron", "DONE Heron"));
    files.refresh(note.session, today());
    awaitEntries();
    files.write(
        "journal/2026-12-02.org", text.replace("Heron\n", "Heron\nDEADLINE: <2027-02-01 Mon>\n"));
    files.refresh(note.session, today());
    HeadlessFx.waitUntil(
        "read",
        () ->
            note.session
                .stateProperty()
                .get()
                .content()
                .outline(today())
                .orElseThrow()
                .entries()
                .getFirst()
                .entry()
                .planning()
                .isPresent());
    awaitEntries();
  }

  @Test
  void byDefaultTheyAreOnNoDay() {
    files.write("journal/2026-12-02.org", "* TODO Heron\n* TODO Eggs <2026-12-02 Wed>\n");
    open("off");
    note.run(CommandId.SHOW_DAY_NOTE);
    awaitEntries("Eggs <2026-12-02 Wed>");
  }
}
