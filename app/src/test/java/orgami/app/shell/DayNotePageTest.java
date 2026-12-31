package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.MiniMonth;
import orgami.app.controls.SideColumn;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.EditorPreferences.Keymap;
import orgami.store.FileLook;

/** The page of the note of a day: its note, its agenda, and the way from day to day. */
@ExtendWith(HeadlessFx.class)
class DayNotePageTest {
  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000002");
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
  private static final String PLAIN = "[notes]\nfile_id = false\n";
  private static final String TREE = "[notes.daily]\nmode = \"datetree\"\n";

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

  private void open(String text, String settings) {
    open(text, settings, Messages.Language.ENGLISH);
  }

  private void open(String text, String settings, Messages.Language language) {
    note = new NoteWindow(files, text.getBytes(StandardCharsets.UTF_8), settings, language);
    HeadlessFx.run(() -> note.workbench.notebook().setIdentifiers(() -> NEW));
  }

  private Path file(LocalDate day) {
    return files.root().resolve("journal/" + day + ".org");
  }

  private void openPage() {
    note.run(CommandId.SHOW_DAY_NOTE);
    HeadlessFx.waitUntil("page", this::isShown);
    HeadlessFx.awaitLayout(note.scene);
  }

  private boolean isShown() {
    return fx(() -> note.workbench.dayPage().node().getScene() != null);
  }

  private AgendaListView agenda() {
    return note.workbench.dayPage().agenda().list();
  }

  private List<String> entries() {
    return fx(() ->
        agenda().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(item -> ((EntryRow) item).plainTitle())
            .toList());
  }

  private void awaitEntries(String... titles) {
    HeadlessFx.waitUntil(
        "agenda",
        () ->
            agenda().statusProperty().get() == AgendaListView.Status.READY
                && entries().equals(List.of(titles)));
  }

  private void awaitText(String text) {
    HeadlessFx.waitUntil("text", () -> note.text().equals(text));
  }

  private String missing() {
    return note.messages.text("note-editor.missing.title");
  }

  private MiniMonth month() {
    return (MiniMonth) fx(() -> note.scene.getRoot().lookup(".mini-month"));
  }

  private Map<Path, String> org() {
    try (Stream<Path> all = Files.walk(files.root())) {
      return all.collect(
          Collectors.toMap(
              path -> path, path -> Files.isRegularFile(path) ? files.read(path) : ""));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- Looking and typing ------------------------------------------------------

  @Test
  void lookingAtDaysCreatesNothing() {
    open("* One\n", PLAIN);
    Map<Path, String> before = org();
    long backups = note.backups();
    openPage();
    assertTrue(note.says(missing()));
    assertEquals("", note.text());
    assertTrue(fx(() -> note.editor().focusedProperty().get()), "ready to type");
    note.run(CommandId.GO_FORWARD);
    note.run(CommandId.GO_BACK);
    note.run(CommandId.GO_BACK);
    note.run(CommandId.OPEN_DAILY_NOTE);
    HeadlessFx.run(note.workbench.notes()::leaveWindow);
    note.press("note-editor.close");
    assertFalse(isShown());
    assertEquals(before, org());
    assertEquals(backups, note.backups());
    assertEquals(List.of(), note.banners());
  }

  @Test
  void whatIsTypedCreatesTheNoteAndIsBelowItsTemplate() {
    files.write("journal/x.org", "x\n");
    open("* One\n", "");
    openPage();
    note.typeKeys("Saw a heron");
    String made = ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n#+title: 2026-12-02\n";
    awaitText(made + "Saw a heron");
    assertEquals(made, files.read(file(TODAY)));
    assertFalse(note.says(missing()));
    // The caret is still behind what was typed.
    note.typeKeys(" there.");
    assertEquals(made + "Saw a heron there.", note.text());
    note.run(CommandId.SAVE);
    note.awaitSaved();
    assertEquals(made + "Saw a heron there.\n", files.read(file(TODAY)));
    // To undo what is typed never undoes the template.
    HeadlessFx.run(() -> {
      while (note.editor().canUndo()) {
        note.editor().undo();
      }
    });
    assertTrue(note.text().startsWith(made));
  }

  /** {@code {EEEE}} and {@code {MMMM}} are in the language in which the window shows dates. */
  @ParameterizedTest
  @CsvSource({"ENGLISH, Wednesday 2 December", "FRENCH, mercredi 2 décembre"})
  void theNamesOfTheTemplateAreInOfTheWindow(Messages.Language language, String title) {
    files.write("journal/x.org", "x\n");
    open(
        "* One\n",
        PLAIN + "[notes.daily]\ntemplate = [\"#+title: {EEEE} {d} {MMMM}\"]\n",
        language);
    openPage();
    note.typeKeys("Rain");
    awaitText("#+title: " + title + "\nRain");
  }

  @Test
  void inADateTreeTheNoteIsTheHeadingOfTheDay() {
    files.write("journal.org", "* 2020\r\n");
    open("* One\n", TREE);
    openPage();
    assertTrue(note.says(missing()));
    assertEquals("* 2020\r\n", files.read(files.root().resolve("journal.org")));
    note.typeKeys("Rain");
    HeadlessFx.waitUntil("made", () -> !note.says(missing()));
    assertEquals("Rain", note.text());
    note.run(CommandId.SAVE);
    note.awaitSaved();
    String text = files.read(files.root().resolve("journal.org"));
    assertTrue(text.startsWith("* 2020\r\n* 2026\r\n"));
    assertTrue(text.endsWith("*** 2026-12-02 Wednesday\r\nRain\r\n"));
    HeadlessFx.waitUntil("mark", () -> month().noted().equals(Set.of(TODAY)));
    note.run(CommandId.GO_FORWARD);
    assertTrue(note.says(missing()));
    note.run(CommandId.GO_BACK);
    awaitText("Rain\r\n");
  }

  /** The question comes with the first letter; without the folder the text stays. */
  @Test
  void withoutItsFolderWhatIsTypedIsKept() {
    open("* One\n", PLAIN);
    openPage();
    note.typeKeys("Rain");
    note.awaitSaid("notes.folder.title", "journal");
    assertFalse(Files.exists(files.root().resolve("journal")));
    note.press("notes.folder.no");
    note.typeKeys("y");
    HeadlessFx.awaitLayout(note.scene);
    assertEquals("Rainy", note.text());
    assertFalse(note.says(note.messages.text("notes.folder.title", "journal")), "asked once");

    // Leaving would lose it.
    note.run(CommandId.GO_FORWARD);
    note.awaitSaid("note-editor.leave.missing");
    note.press("note-editor.leave.keep");
    assertEquals("Rainy", note.text());
    assertEquals(TODAY, fx(() -> month().cursor()));

    // To save it is to ask for the note.
    note.run(CommandId.SAVE);
    note.press("notes.folder.yes");
    HeadlessFx.waitUntil("file", () -> FileLook.isThere(file(TODAY)));
    note.awaitSaved();
    assertEquals("#+title: 2026-12-02\nRainy\n", files.read(file(TODAY)));

    // Given up, the page is that of the day still.
    note.run(CommandId.GO_FORWARD);
    assertEquals("", note.text());
  }

  @Test
  void whatIsGivenUpLeavesNothing() {
    open("* One\n", PLAIN);
    openPage();
    note.typeKeys("Rain");
    note.press("notes.folder.no");
    note.run(CommandId.GO_FORWARD);
    note.press("note-editor.leave.discard");
    HeadlessFx.waitUntil("next", () -> month().cursor().equals(TODAY.plusDays(1)));
    assertEquals("", note.text());
    note.run(CommandId.GO_BACK);
    assertEquals("", note.text());
    assertFalse(Files.exists(files.root().resolve("journal")));
  }

  @Test
  void aDryRunCreatesNothingForWhatIsTyped() {
    files.write("journal/x.org", "x\n");
    open("* One\n", PLAIN + "[safety]\ndry_run = true\n");
    openPage();
    note.typeKeys("Rain");
    HeadlessFx.awaitLayout(note.scene);
    note.run(CommandId.GO_FORWARD);
    note.awaitSaid("note-editor.leave.dry-run");
    note.press("note-editor.leave.keep");
    note.press("note-editor.missing.create");
    note.awaitSaid("write.dry-run.title");
    assertFalse(Files.exists(file(TODAY)));
  }

  @Test
  void aNoteMadeElsewhereIsTakenWithWhatIsTyped() {
    files.write("journal/x.org", "x\n");
    open("* One\n", PLAIN + "[safety]\ndry_run = true\n");
    openPage();
    note.typeKeys("Rain");
    files.write("journal/2026-12-02.org", "Theirs");
    files.refresh(note.session, file(TODAY));
    awaitText("Theirs\nRain");
    assertTrue(fx(() -> note.editor().isModified()));
    assertEquals("Theirs", files.read(file(TODAY)));
  }

  @Test
  void aNoteThatIsTakenAwayIsMissingAgain() throws IOException {
    files.write("journal/2026-12-02.org", "Rain\n");
    open("* One\n", PLAIN);
    openPage();
    awaitText("Rain\n");
    Files.delete(file(TODAY));
    files.refresh(note.session, file(TODAY));
    HeadlessFx.waitUntil("missing", () -> note.says(missing()));
    assertEquals("", note.text());
  }

  // --- The editor ----------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void theKeysAreThoseOfTheEditor(Keymap keymap) {
    files.write("journal/x.org", "x\n");
    open(
        "* One\n",
        PLAIN + "[editor]\nkeymap = \"" + keymap.name().toLowerCase(Locale.ROOT) + "\"\n");
    openPage();
    boolean vim = keymap == Keymap.VIM;
    note.typeKeys(vim ? "iab" : "ab");
    awaitText("#+title: 2026-12-02\nab");
    if (keymap == Keymap.EMACS) {
      note.control(KeyCode.A);
      note.typeKeys("c");
      assertEquals("#+title: 2026-12-02\ncab", note.text());
    } else {
      // Still in the mode in which it was typed.
      note.typeKeys("c");
      assertEquals("#+title: 2026-12-02\nabc", note.text());
    }
  }

  @Test
  void aConflictIsThatOfTheEditor() {
    files.write("journal/2026-12-02.org", "Rain\n");
    open("* One\n", PLAIN);
    openPage();
    note.replace("Rain", "Snow");
    files.edit(file(TODAY), "Rain", "Wind");
    files.refresh(note.session, file(TODAY));
    note.awaitSaid("note-editor.conflict.title");
    note.run(CommandId.GO_FORWARD);
    note.awaitSaid("note-editor.leave.changed");
    note.press("note-editor.leave.keep");
    assertEquals("Snow\n", note.text());
    assertEquals(TODAY, fx(() -> month().cursor()));
    note.press("note-editor.conflict.discard");
    awaitText("Wind\n");
  }

  // --- The agenda ----------------------------------------------------------------

  @Test
  void theAgendaFollowsTheFilesAndFillsTheInspector() {
    files.write("journal/2026-12-02.org", "Rain\n");
    open(
        "* TODO Walk\nSCHEDULED: <2026-12-02 Wed>\n* TODO Read\nSCHEDULED: <2026-12-03 Thu>\n",
        PLAIN);
    openPage();
    awaitEntries("Walk");
    files.edit(note.file, "2026-12-03 Thu", "2026-12-02 Wed");
    files.refresh(note.session, note.file);
    awaitEntries("Walk", "Read");

    note.replace("Rain", "Snow");
    HeadlessFx.run(() -> {
      agenda().requestFocus();
      assertTrue(agenda().select(row -> row.plainTitle().equals("Read")));
    });
    note.awaitInspector("Read");
    // What is typed is saved: the entries may be in the note.
    note.awaitSaved();
    assertEquals("Snow\n", files.read(file(TODAY)));
    note.run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("done", () -> files.read(note.file).contains("* DONE Read"));

    // Back in the text, commands are for it again.
    HeadlessFx.run(() -> note.editor().requestFocus());
    HeadlessFx.waitUntil("note", () -> note.workbench.selectedEntriesProperty().get().isEmpty());
    assertFalse(note.isEnabled(CommandId.MARK_DONE));
  }

  @Test
  void anEntryOpenedFromTheAgendaClosesOnThePage() {
    open("* TODO Walk\nSCHEDULED: <2026-12-02 Wed>\nWords.\n", PLAIN);
    openPage();
    awaitEntries("Walk");
    HeadlessFx.run(() -> {
      agenda().requestFocus();
      agenda().select(row -> row.plainTitle().equals("Walk"));
    });
    note.awaitInspector("Walk");
    note.run(CommandId.OPEN_IN_EDITOR);
    awaitText("Words.\n");
    assertFalse(isShown());
    note.press("note-editor.close");
    HeadlessFx.waitUntil("page", this::isShown);
    assertEquals("", note.text());
    assertTrue(note.says(missing()));
  }

  // --- From day to day -------------------------------------------------------------

  @Test
  void anotherDayIsReachedOnceTheTextIsSaved() {
    files.write("journal/2026-12-02.org", "Rain\n");
    files.write("journal/2026-12-03.org", "Sun\n");
    open("* One\n", PLAIN);
    openPage();
    note.replace("Rain", "Snow");
    note.run(CommandId.GO_FORWARD);
    awaitText("Sun\n");
    assertEquals("Snow\n", files.read(file(TODAY)));
    note.run(CommandId.GO_TODAY);
    awaitText("Snow\n");
    // The calendar is on the day of the page.
    note.run(CommandId.GO_FORWARD);
    awaitText("Sun\n");
    note.run(CommandId.SHOW_WEEK);
    assertEquals(TODAY.plusDays(1), fx(() -> note.workbench.calendar().date()));
    note.run(CommandId.SHOW_DAY_NOTE);
    awaitText("Sun\n");
  }

  @Test
  void aTextThatIsRefusedStays() {
    files.write("journal/2026-12-02.org", "Rain\n");
    open("* One\n", PLAIN);
    openPage();
    note.replace("Rain", "#+begin_src");
    note.run(CommandId.GO_FORWARD);
    note.awaitSaid("note-editor.leave.title");
    note.press("note-editor.leave.keep");
    assertEquals("#+begin_src\n", note.text());
    assertEquals(TODAY, fx(() -> month().cursor()));
    assertEquals("Rain\n", files.read(file(TODAY)));
  }

  private Node cell(LocalDate day) {
    HeadlessFx.awaitLayout(note.scene);
    return fx(() ->
        month().lookupAll(".month-day").stream()
            .filter(node -> node.getAccessibleText().contains(day.getDayOfMonth() + " December"))
            .findFirst()
            .orElseThrow());
  }

  private boolean isTurned(LocalDate day) {
    return fx(() -> cell(day).lookup(".day-corner").isVisible());
  }

  @Test
  void theMonthMarksTheNotesAndGoesToThem() {
    files.write("journal/2026-12-15.org", "Ice\n");
    open("* One\n", PLAIN);
    openPage();
    HeadlessFx.waitUntil("mark", () -> month().noted().equals(Set.of(TODAY.plusDays(13))));
    Node cell = cell(TODAY.plusDays(13));
    assertTrue(fx(() -> cell.lookup(".day-corner").isVisible()));
    assertFalse(fx(() -> cell.lookup(".day-dot").isVisible()));
    assertTrue(
        fx(() -> cell.getAccessibleText()).endsWith(note.messages.text("month.day-with-note", "")));
    HeadlessFx.click(cell);
    awaitText("Ice\n");
    assertTrue(isShown());

    // Another month has its own.
    note.run(CommandId.GO_TODAY);
    for (int i = 0; i < 2; i++) {
      HeadlessFx.run(() -> month().goTo(TODAY.minusMonths(2)));
    }
    HeadlessFx.waitUntil("no mark", () -> month().noted().isEmpty());
  }

  @Test
  void withoutDailyNotesThereIsNoPageAndNoMark() {
    files.write("journal/2026-12-15.org", "Ice\n");
    open("* One\n", "[notes.daily]\nmode = \"off\"\n");
    assertFalse(fx(() -> note.window.commands().get(CommandId.SHOW_DAY_NOTE).present().get()));
    assertFalse(note.says(note.messages.text("header.view.show-day-note")));
    HeadlessFx.typeShortcut(KeyCode.DIGIT6);
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(isShown());
    assertEquals(Set.of(), fx(() -> month().noted()));
  }

  @Test
  void thePageGoesWithThePreference() {
    files.write("journal/2026-12-02.org", "Rain\n");
    open("* One\n", PLAIN);
    openPage();
    HeadlessFx.waitUntil("mark", () -> !month().noted().isEmpty());
    files.preferences(files.read(files.preferencesFile()) + "\n[notes.daily]\nmode = \"off\"\n");
    note.session.refresh();
    HeadlessFx.waitUntil("list of the day", () -> !isShown() && month().noted().isEmpty());
    assertFalse(fx(() -> note.editor().passage().isPresent()));
  }

  @Test
  void theNoteOfTheWeekOpensFromThePageAndClosesOnIt() {
    files.write("journal/2026-W49.org", "Week\n");
    open("* One\n", PLAIN + "[notes.weekly]\nmode = \"file\"\n");
    openPage();
    var periods = note.workbench.dayPage().periods();
    HeadlessFx.waitUntil("link", () -> periods.links().size() == 1);
    HeadlessFx.run(() -> periods.links().getFirst().fire());
    awaitText("Week\n");
    note.press("note-editor.close");
    HeadlessFx.waitUntil("page", this::isShown);
    assertTrue(note.says(missing()));
  }

  // --- The keyboard ------------------------------------------------------------------

  private boolean isIn(Node parent) {
    return fx(() ->
        Stream.iterate(note.scene.getFocusOwner(), node -> node != null, Node::getParent)
            .anyMatch(node -> node == parent));
  }

  @Test
  void thePageIsReachedAndUsedWithKeysAlone() {
    files.write("journal/x.org", "x\n");
    open("* TODO Walk\nSCHEDULED: <2026-12-02 Wed>\n", PLAIN);
    HeadlessFx.typeShortcut(KeyCode.DIGIT6);
    HeadlessFx.waitUntil("page", this::isShown);
    awaitEntries("Walk");
    note.typeKeys("Rain");
    awaitText("#+title: 2026-12-02\nRain");
    // Tab is a key of the text; with Control it leaves it.
    note.control(KeyCode.TAB);
    for (int i = 0; i < 5 && !isIn(agenda()); i++) {
      HeadlessFx.type(KeyCode.TAB);
      HeadlessFx.awaitLayout(note.scene);
    }
    assertTrue(isIn(agenda()));
    HeadlessFx.type(KeyCode.DOWN);
    note.awaitInspector("Walk");
    note.awaitSaved();
  }

  @Test
  void theColumnIsNarrowedWithTheArrows() {
    open("* One\n", PLAIN);
    // The page has the list beside the note only with room for both.
    HeadlessFx.run(() -> note.window.stage().setWidth(1480));
    openPage();
    SideColumn page = (SideColumn) note.workbench.dayPage().node();
    HeadlessFx.awaitLayout(note.scene);
    double before = fx(() -> agenda().getWidth());
    HeadlessFx.run(() ->
        page.divider()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "", "", KeyCode.RIGHT, false, false, false, false)));
    HeadlessFx.awaitLayout(note.scene);
    assertTrue(fx(() -> agenda().getWidth()) < before);
  }

  // --- What it looks like ----------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void thePageIsReadable(Messages.Language language) {
    String name = language.name().toLowerCase(Locale.ROOT);
    files.write(
        "journal/2026-12-02.org",
        "#+title: 2026-12-02\nSaw a heron by the river.\n\n* Later\n- [ ] Mend the fence\n");
    files.write("journal/2026-12-15.org", "Ice\n");
    open(
        "* TODO Walk to the river\nSCHEDULED: <2026-12-02 Wed 10:00>\n"
            + "* TODO Read\nDEADLINE: <2026-12-02 Wed>\n",
        PLAIN
            + "[notes.weekly]\nmode = \"file\"\n[notes.monthly]\nmode = \"file\"\n"
            + "[notes.yearly]\nmode = \"file\"\n",
        language);
    openPage();
    HeadlessFx.waitUntil("agenda", () -> entries().size() == 2);
    HeadlessFx.waitUntil("marks", () -> month().noted().size() == 2);
    HeadlessFx.waitUntil("links", () -> note.workbench.dayPage().periods().links().size() == 3);
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("day-page-" + name, note.scene);
    // The text keeps to its place, however little there is.
    assertTrue(
        fx(() -> {
          Node page = note.workbench.dayPage().node();
          return note.workbench.notes().node().localToScene(0, 0).getX()
              >= page.localToScene(0, 0).getX();
        }));
    HeadlessFx.run(() -> note.window.stage().setWidth(1480));
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("day-page-wide-" + name, note.scene);
    note.run(CommandId.GO_FORWARD);
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("day-page-missing-" + name, note.scene);
  }
}
