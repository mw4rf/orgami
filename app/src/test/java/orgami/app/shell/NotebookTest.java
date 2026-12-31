package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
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
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.note.LinkSheet;
import orgami.app.note.NewNoteSheet;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.WrittenPath;
import orgami.engine.notes.Note;
import orgami.store.FileLook;

/** Notes, the note of a day, the folder they need and links to them, in the window. */
@ExtendWith(HeadlessFx.class)
class NotebookTest {
  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000002");
  private static final String ID = ":PROPERTIES:\n:ID:       " + NEW + "\n:END:\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow note;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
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
    HeadlessFx.run(() -> {
      note.workbench.notebook().setIdentifiers(() -> NEW);
      note.workbench.links().setIdentifiers(() -> NEW);
    });
  }

  private Path path(String name) {
    return files.root().resolve(name);
  }

  private String today() {
    return note.session.stateProperty().get().today().toString();
  }

  private void awaitEdited(Path file) {
    HeadlessFx.waitUntil(
        "edited", () -> note.editor().passage().filter(one -> one.path().equals(file)).isPresent());
  }

  private <T extends Node> T sheet(String style, Class<T> type) {
    HeadlessFx.waitUntil("sheet", () -> note.scene.getRoot().lookup(style) != null);
    return NoteWindow.fx(() -> type.cast(note.scene.getRoot().lookup(style)));
  }

  private void create(String title) {
    note.run(CommandId.NEW_NOTE);
    NewNoteSheet sheet = sheet(".note-sheet", NewNoteSheet.class);
    HeadlessFx.run(() -> sheet.title().setText(title));
    note.press("notes.new.create");
  }

  private void awaitQuestion(String folder) {
    note.awaitSaid("notes.folder.title", TestWorkspace.shown(folder));
  }

  private boolean isPresent(CommandId id) {
    return NoteWindow.fx(() -> note.window.commands().get(id).present().get());
  }

  /** The folder above cannot be flushed: a note that is said to be written might be lost. */
  @Test
  void noNoteIsMadeInAFolderThatTheDiskMayNotKeep() throws IOException {
    Systems.needPosix("no directory that takes a file and cannot be flushed");
    Path above = Files.createDirectories(path("my/notes")).getParent();
    open("* One\n", "[notes]\nroots = [\"my/notes\"]\n");
    var before = Files.getPosixFilePermissions(above);
    Files.setPosixFilePermissions(
        above, java.nio.file.attribute.PosixFilePermissions.fromString("-wx------"));
    try {
      create("Walk");
      note.awaitSaid("notes.folder.not-kept", TestWorkspace.shown("my/notes"));
    } finally {
      Files.setPosixFilePermissions(above, before);
    }
    assertFalse(Files.exists(path("my/notes/walk.org")));

    create("Walk");
    awaitEdited(path("my/notes/walk.org"));
    HeadlessFx.waitUntil("settled", () -> note.banners().isEmpty());
  }

  /** What was written with a remark of the policy is there, and the remark is told. */
  @Test
  void aRemarkOnANewNoteIsTold() {
    files.write("notes/known.org", "#+title: Known\n");
    var remark = new orgami.store.WritePolicy.Reason("test.remark", "", java.util.Optional.empty());
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith("walk.org")
                    ? new orgami.store.WritePolicy.Answer.Warn(List.of(remark))
                    : new orgami.store.WritePolicy.Answer.Allow();
    open("* One\n", "");
    create("Walk");
    awaitEdited(path("notes/walk.org"));
    HeadlessFx.waitUntil("remark", () -> note.banners().size() == 1);
    Banner banner = note.banners().getFirst();
    assertEquals(Banner.Tone.WARNING, banner.tone());
    assertEquals(
        note.messages.text("write.warning.title", TestWorkspace.shown("notes/walk.org")),
        banner.title());
  }

  // --- New notes -------------------------------------------------------------

  @Test
  void aNewNoteIsItsTemplateAndOpens() {
    files.write("notes/known.org", "#+title: Known\n");
    open(
        "* One\n",
        "[notes]\nnew_note_template = [\"#+title: {title}\", \"#+date: {yyyy}\", \"\"]\n");

    create("Éclair au café");

    Path file = path("notes/eclair-au-cafe.org");
    awaitEdited(file);
    String expected = ID + "#+title: Éclair au café\n#+date: " + today().substring(0, 4) + "\n\n";
    assertEquals(expected, files.read(file));
    assertEquals(expected, note.text());
    assertTrue(NoteWindow.fx(() -> note.editor().passage().orElseThrow().entry().isEmpty()));
  }

  @Test
  void aNoteWithTheSameTitleHasAnotherName() {
    files.write("notes/walk.org", "mine\n");
    open("* One\n", "[notes]\nfile_id = false\n");

    create("Walk");

    awaitEdited(path("notes/walk-2.org"));
    assertEquals("mine\n", files.read(path("notes/walk.org")));
  }

  @Test
  void aTitleThatWindowsReservesHasANameForEverySystem() {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\n", "[notes]\nfile_id = false\n");

    create("Con");

    awaitEdited(path("notes/con_.org"));
    assertEquals("#+title: Con\n", files.read(path("notes/con_.org")));
  }

  @Test
  void aFileThatOrgamiHasNotSeenIsNotWrittenOver() {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\n", "");
    files.write("notes/walk.org", "mine\n");

    create("Walk");

    note.awaitSaid("write.reason.file-exists");
    assertEquals("mine\n", files.read(path("notes/walk.org")));
    assertFalse(NoteWindow.fx(() -> note.editor().passage().isPresent()));
  }

  @Test
  void whatIsTypedIsSavedBeforeTheNoteOpens() {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\nWords.\n", "");
    note.edit("One");
    note.replace("Words", "Other words");

    create("Walk");

    awaitEdited(path("notes/walk.org"));
    note.assertFile("* One\nOther words.\n");
  }

  @Test
  void theUserChoosesAmongSeveralFolders() {
    files.write("log/x.org", "x\n");
    open("* One\n", "[notes]\nroots = [\"notes\", \"log\"]\n");
    note.run(CommandId.NEW_NOTE);
    NewNoteSheet sheet = sheet(".note-sheet", NewNoteSheet.class);
    assertEquals(
        List.of("notes", "log"), NoteWindow.fx(() -> List.copyOf(sheet.folder().getItems())));
    HeadlessFx.run(() -> {
      sheet.title().setText("Walk");
      sheet.folder().getSelectionModel().select(1);
    });
    note.press("notes.new.create");
    awaitEdited(path("log/walk.org"));
  }

  private static final String KINDS =
      "[[notes.kind]]\nname = \"Walk\"\ndirectory = \"walks/long\"\n"
          + "file_name = \"{yyyy}-{slug}.org\"\ntemplate = [\"#+title: To {title}\", \"* Birds\"]\n"
          + "[[notes.kind]]\nname = \"Book\"\n";

  @Test
  void withoutKindsTheSheetAsksForTheTitleOnly() {
    open("* One\n", "");
    note.run(CommandId.NEW_NOTE);
    NewNoteSheet sheet = sheet(".note-sheet", NewNoteSheet.class);
    assertEquals(3, NoteWindow.fx(() -> sheet.getChildren().size()).intValue());
    assertEquals(null, NoteWindow.fx(() -> sheet.kind().getScene()));
  }

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void aNoteOfAKindIsMadeInItsDirectoryAfterTheQuestion(Messages.Language language) {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\n", KINDS, language);
    note.run(CommandId.NEW_NOTE);
    NewNoteSheet sheet = sheet(".note-sheet", NewNoteSheet.class);
    assertEquals(
        List.of("Note", "Walk", "Book"), NoteWindow.fx(() -> List.copyOf(sheet.kind().getItems())));
    HeadlessFx.run(() -> {
      sheet.title().setText("Dam");
      sheet.kind().getSelectionModel().select(1);
    });
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("notes-kind-" + language.name().toLowerCase(Locale.ROOT), note.scene);
    note.press("notes.new.create");
    awaitQuestion("notes/walks/long");
    assertFalse(Files.exists(path("notes/walks")));
    note.press("notes.folder.yes");
    Path file = path("notes/walks/long/" + today().substring(0, 4) + "-dam.org");
    awaitEdited(file);
    assertEquals(ID + "#+title: To Dam\n* Birds\n", files.read(file));
  }

  /** The first kind is what there is without kinds, also when others are declared. */
  @Test
  void aNoteOfNoKindIsAsBefore() {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\n", KINDS);
    create("Dam");
    awaitEdited(path("notes/dam.org"));
    assertEquals(ID + "#+title: Dam\n", files.read(path("notes/dam.org")));
  }

  @Test
  void withoutAFolderForNotesThereIsNothingOfThem() {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\n", "[notes]\nroots = []\n");
    assertFalse(isPresent(CommandId.NEW_NOTE));
    assertFalse(isPresent(CommandId.LINK_TO_NOTE));
    assertTrue(notes().isEmpty());
  }

  @Test
  void aFolderOutsideIsNoFolderForNotes() {
    open("* One\n", "[notes]\nroots = [\"../elsewhere\"]\n");
    assertFalse(isPresent(CommandId.NEW_NOTE));
  }

  // --- The missing folder ----------------------------------------------------

  @Test
  void aMissingFolderIsMadeOnlyIfTheUserAgrees() throws IOException {
    open("* One\n", "[notes]\nroots = [\"my/notes\"]\n");
    Map<Path, String> before = files.disk();

    create("Walk");
    awaitQuestion("my/notes");
    note.press("notes.folder.no");
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(Files.exists(path("my")));
    assertTrue(NoteWindow.fx(() -> note.window.banners().banners().isEmpty()));

    create("Walk");
    awaitQuestion("my/notes");
    note.press("notes.folder.yes");
    awaitEdited(path("my/notes/walk.org"));
    try (Stream<Path> made = Files.walk(files.root())) {
      assertEquals(
          List.of("", "a.org", "my", "my/notes", "my/notes/walk.org"),
          made.map(one -> WrittenPath.of(files.root().relativize(one))).sorted().toList());
    }
    assertTrue(before.size() > 0);
  }

  /** The preferences are another file than when the question came, which stays open. */
  @Test
  void aFolderThatIsNotNamedAnyMoreIsNotMade() {
    open("* One\n", "[notes]\nroots = [\"first\"]\n");
    create("Walk");
    awaitQuestion("first");
    files.preferences(read(files.preferencesFile()).replace("first", "second"));
    note.session.refresh();
    HeadlessFx.waitUntil(
        "preferences",
        () ->
            note.session
                .stateProperty()
                .get()
                .preferences()
                .notes()
                .roots()
                .equals(List.of("second")));
    note.press("notes.folder.yes");

    note.awaitSaid(
        "notes.folder.failed", "first", note.messages.text("notes.folder.reason.not-named"));
    assertFalse(Files.exists(path("first")));
    assertFalse(Files.exists(path("second")));
    assertEquals(
        List.of(Banner.Tone.REFUSAL),
        NoteWindow.fx(() -> note.window.banners().banners().stream().map(Banner::tone).toList()));

    // It goes with the note that is written after all.
    files.preferences(read(files.preferencesFile()).replace("second", "first"));
    note.session.refresh();
    HeadlessFx.waitUntil(
        "named again",
        () ->
            note.session
                .stateProperty()
                .get()
                .preferences()
                .notes()
                .roots()
                .equals(List.of("first")));
    create("Walk");
    awaitQuestion("first");
    note.press("notes.folder.yes");
    HeadlessFx.waitUntil("made", () -> FileLook.isThere(path("first")));
    HeadlessFx.waitUntil(
        "settled", () -> NoteWindow.fx(() -> note.window.banners().banners().isEmpty()));
  }

  @Test
  void aDryRunMakesNoFolderAndAsksNothing() {
    open("* One\n", "[safety]\ndry_run = true\n");
    create("Walk");
    note.awaitSaid("write.reason.directory-not-found");
    assertFalse(Files.exists(path("notes")));
    assertFalse(note.says(note.messages.text("notes.folder.title", "notes")));
  }

  @Test
  void aFolderBehindALinkThatLeadsOutsideIsNotMade() throws IOException {
    Path outside = Files.createDirectory(directory.resolve("outside"));
    open("* One\n", "[notes]\nroots = [\"link/notes\"]\n");
    Systems.link(path("link"), outside);

    create("Walk");
    awaitQuestion("link/notes");
    note.press("notes.folder.yes");

    note.awaitSaid(
        "notes.folder.failed",
        TestWorkspace.shown("link/notes"),
        note.messages.text("notes.folder.reason.symbolic-link"));
    try (Stream<Path> made = Files.list(outside)) {
      assertEquals(0, made.count());
    }
  }

  // --- The note of a day -----------------------------------------------------

  @Test
  void theNoteOfTodayIsMadeOnceThenOpened() {
    open("* One\n", "");
    note.run(CommandId.OPEN_DAILY_NOTE);
    note.press("note-editor.missing.create");
    awaitQuestion("journal");
    note.press("notes.folder.yes");
    Path file = path("journal/" + today() + ".org");
    String expected = ID + "#+title: " + today() + "\n";
    HeadlessFx.waitUntil("note", () -> note.text().equals(expected));
    assertEquals(expected, files.read(file));

    note.press("note-editor.close");
    note.run(CommandId.OPEN_DAILY_NOTE);
    awaitEdited(file);
    assertEquals(expected, files.read(file));
  }

  @Test
  void inADateTreeTheDayIsAHeading() {
    files.write("journal.org", "* 2020\n");
    open("* One\n", "[notes.daily]\nmode = \"datetree\"\n");
    note.run(CommandId.OPEN_DAILY_NOTE);
    assertEquals("* 2020\n", files.read(path("journal.org")));
    note.press("note-editor.missing.create");
    HeadlessFx.waitUntil(
        "day",
        () ->
            note.editor()
                .passage()
                .flatMap(Passage::entry)
                .filter(entry -> entry.title().startsWith(today()))
                .isPresent());
    String text = files.read(path("journal.org"));
    assertTrue(text.startsWith("* 2020\n* " + today().substring(0, 4) + "\n"));
    note.press("note-editor.close");
    assertTrue(NoteWindow.fx(() -> note.workbench.list().list().getScene() != null));
  }

  @Test
  void withoutDailyNotesThereIsNoCommandAndNoControl() {
    open("* One\n", "[notes.daily]\nmode = \"off\"\n");
    assertFalse(isPresent(CommandId.OPEN_DAILY_NOTE));
    note.run(CommandId.GO_TODAY);
    HeadlessFx.awaitLayout(note.scene);
    assertFalse(NoteWindow.fx(() -> NoteWindow.isInSight(note.workbench.dayNote())));
    assertFalse(note.says(note.messages.text("notes.day.title")));
    // It comes with the preference.
    files.preferences(
        Stream.of(read(files.preferencesFile()))
            .findFirst()
            .orElseThrow()
            .replace("\"off\"", "\"file-per-day\""));
    note.session.refresh();
    HeadlessFx.waitUntil("command", () -> isPresent(CommandId.OPEN_DAILY_NOTE));
    HeadlessFx.waitUntil("control", () -> NoteWindow.isInSight(note.workbench.dayNote()));
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @Test
  void theViewOfADayHasItsNote() {
    files.write("journal/x.org", "x\n");
    open("* One\n", "");
    String day = note.session.stateProperty().get().today().toString();
    note.run(CommandId.GO_TODAY);
    note.awaitSaid("notes.day.none");
    assertEquals(
        note.messages.text("notes.day.create"),
        NoteWindow.fx(() -> note.workbench.dayNote().open().getText()));

    HeadlessFx.run(() -> note.workbench.dayNote().open().fire());
    Path file = path("journal/" + day + ".org");
    awaitEdited(file);
    note.press("note-editor.close");
    // The list of the day is there again.
    HeadlessFx.waitUntil("list", () -> NoteWindow.isInSight(note.workbench.dayNote()));
    assertTrue(NoteWindow.fx(() -> note.workbench.list().list().getScene() != null));
    files.write(
        file, (files.read(file) + "\nSaw a heron.\n* Later\n").getBytes(StandardCharsets.UTF_8));
    files.refresh(note.session, file);
    note.run(CommandId.GO_TODAY);
    HeadlessFx.waitUntil(
        "text", () -> note.workbench.dayNote().text().equals("Saw a heron.\nLater"));
    // Other pages have no day.
    note.run(CommandId.SHOW_DIAGNOSTICS);
    assertFalse(NoteWindow.fx(() -> note.workbench.dayNote().isVisible()));
  }

  // --- The notes of periods --------------------------------------------------

  private static final String PERIODS =
      "[notes.weekly]\nmode = \"file\"\n[notes.monthly]\nmode = \"file\"\n"
          + "[notes.yearly]\nmode = \"file\"\n";

  /** The clock of the tests says 2 December 2026. */
  @Test
  void theNoteOfThisWeekIsMadeAfterTheQuestion() {
    open("* One\n", PERIODS);
    note.run(CommandId.OPEN_WEEKLY_NOTE);
    awaitQuestion("journal");
    assertFalse(Files.exists(path("journal")), "not before the answer");
    note.press("notes.folder.yes");
    Path file = path("journal/2026-W49.org");
    awaitEdited(file);
    assertEquals(ID + "#+title: 2026-W49\n", files.read(file));
    note.press("note-editor.close");
    HeadlessFx.waitUntil("sidebar", () -> isInSidebar("Weekly Notes"));
    assertEquals(List.of(), notes(), "closed at first");
    click("Weekly Notes");
    assertEquals(List.of("2026-W49"), notes().stream().map(Row::label).toList());
  }

  @Test
  void withoutNotesOfPeriodsTheirCommandsSayWhy() {
    open("* One\n", "[notes.monthly]\nmode = \"file\"\n");
    assertFalse(note.isEnabled(CommandId.OPEN_WEEKLY_NOTE));
    assertFalse(note.isEnabled(CommandId.OPEN_YEARLY_NOTE));
    assertTrue(note.isEnabled(CommandId.OPEN_MONTHLY_NOTE));
    note.run(CommandId.GO_TODAY);
    HeadlessFx.waitUntil("links", () -> links().equals(List.of("December")));
  }

  @Test
  void aDryRunMakesNoNoteOfAPeriod() throws IOException {
    Files.createDirectories(path("journal"));
    open("* One\n", PERIODS + "[safety]\ndry_run = true\n");
    note.run(CommandId.OPEN_YEARLY_NOTE);
    note.awaitSaid("write.dry-run.title");
    try (Stream<Path> made = Files.list(path("journal"))) {
      assertEquals(0, made.count());
    }
    assertEquals(Optional.empty(), NoteWindow.fx(() -> note.editor().passage()));
  }

  private List<String> links() {
    return NoteWindow.fx(() ->
        note.workbench.dayNote().links().stream()
            .filter(NoteWindow::isInSight)
            .map(link -> link.getText())
            .toList());
  }

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void aDayHasLinksToItsWeekItsMonthAndItsYear(Messages.Language language) {
    boolean english = language == Messages.Language.ENGLISH;
    files.write("journal/2026.org", "#+title: 2026\n");
    open("* One\n", PERIODS + "[notes.daily]\nmode = \"off\"\n", language);
    note.run(CommandId.GO_TODAY);
    List<String> expected =
        english
            ? List.of("Week 49", "December", "2026")
            : List.of("Semaine 49", "D\u00E9cembre", "2026");
    HeadlessFx.waitUntil("links", () -> links().equals(expected));
    assertFalse(NoteWindow.fx(() -> NoteWindow.isInSight(note.workbench.dayNote().open())));
    assertEquals(
        note.messages.text("notes.period.open", "2026"),
        NoteWindow.fx(() -> note.workbench.dayNote().links().get(2).getAccessibleText()));
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("notes-periods-" + language.name().toLowerCase(Locale.ROOT), note.scene);

    HeadlessFx.run(() -> note.workbench.dayNote().links().get(1).fire());
    awaitEdited(path("journal/2026-12.org"));
    assertEquals(ID + "#+title: 2026-12\n", files.read(path("journal/2026-12.org")));
  }

  // --- A line for a day ------------------------------------------------------

  private void add(String text) {
    NewNoteSheet sheet = sheet(".note-sheet", NewNoteSheet.class);
    HeadlessFx.run(() -> sheet.title().setText(text));
    note.press("notes.add.create");
  }

  private void awaitText(Path file, String expected) {
    HeadlessFx.waitUntil("text", () -> FileLook.isThere(file) && files.read(file).equals(expected));
  }

  @Test
  void aLineIsAddedToTheNoteOfTodayWhichIsMadeFirst() {
    open("* One\n", "[ids]\nensure = \"never\"\n");
    note.run(CommandId.ADD_TO_DAILY_NOTE);
    add("Saw a heron");
    awaitQuestion("journal");
    note.press("notes.folder.yes");
    Path file = path("journal/" + today() + ".org");
    String text = ID + "#+title: " + today() + "\n* 09:30 Saw a heron\n";
    awaitText(file, text);
    note.awaitSaid("capture.done", TestWorkspace.shown("journal/" + today() + ".org"));

    note.run(CommandId.GO_TODAY);
    note.press("notes.day.add");
    add("Fed the hens");
    awaitText(file, text + "* 09:30 Fed the hens\n");
  }

  @Test
  void aLineThatIsNotAddedIsStillThere() {
    open("* One\n", "[notes.daily]\nentry_under = \"first-heading\"\n");
    files.write("journal/" + today() + ".org", "No heading\n");
    files.refresh(note.session, path("journal/" + today() + ".org"));
    note.run(CommandId.ADD_TO_DAILY_NOTE);
    add("Saw a heron");
    HeadlessFx.waitUntil("told", () -> !note.banners().isEmpty());
    NewNoteSheet again = sheet(".note-sheet", NewNoteSheet.class);
    assertEquals("Saw a heron", NoteWindow.fx(() -> again.title().getText()));
    assertEquals("No heading\n", files.read(path("journal/" + today() + ".org")));
  }

  @Test
  void aSecondFileForADayIsTold() {
    files.write("journal/2026-12-02.org", "One\n");
    files.write("journal/20261202.org", "Two\n");
    open("* One\n", "[notes.daily]\nalso_named = [\"{yyyy}{MM}{dd}.org\"]\n");
    note.run(CommandId.OPEN_DAILY_NOTE);
    awaitEdited(path("journal/2026-12-02.org"));
    note.awaitSaid(
        "notes.others",
        TestWorkspace.shown("journal/2026-12-02.org"),
        TestWorkspace.shown("journal/20261202.org"));
    assertEquals("Two\n", files.read(path("journal/20261202.org")));
  }

  // --- The sidebar -----------------------------------------------------------

  private List<Row> notes() {
    return NoteWindow.fx(() ->
        note.workbench.sidebar().rows().stream()
            .filter(row -> row.key() instanceof SidebarItem.Note)
            .toList());
  }

  private boolean isInSidebar(String label) {
    return NoteWindow.fx(
        () -> note.workbench.sidebar().rows().stream().anyMatch(row -> row.label().equals(label)));
  }

  private void click(String label) {
    HeadlessFx.awaitLayout(note.scene);
    SidebarLines.click(note.scene, label);
    HeadlessFx.awaitLayout(note.scene);
  }

  @Test
  void theNotesAreInTheirFoldersAndOpenInTheEditor() {
    files.write("notes/1.org", "#+title: zinc\n");
    files.write("notes/deep/2.org", "#+title: Éclair\n");
    files.write("notes/Dam.org", "No title.\n");
    open("* One\n", "");
    assertEquals(List.of("Dam", "zinc"), notes().stream().map(Row::label).toList());
    click("deep");
    assertEquals(List.of("Éclair", "Dam", "zinc"), notes().stream().map(Row::label).toList());

    click("Éclair");
    awaitEdited(path("notes/deep/2.org"));
    note.press("note-editor.close");
    assertTrue(NoteWindow.fx(() -> note.workbench.list().list().getScene() != null));
  }

  /** What it was before the folders. */
  @Test
  void theNotesMayBeInOneList() {
    files.write("notes/1.org", "#+title: zinc\n");
    files.write("notes/deep/2.org", "#+title: Éclair\n");
    open("* One\n", "[ui.sidebar]\nnotes = \"flat\"\n");
    assertEquals(List.of("Éclair", "zinc"), notes().stream().map(Row::label).toList());
    assertTrue(notes().stream().allMatch(row -> row.depth() == 0));
  }

  /** Nothing tells the workspace of it: the window looks when the user comes back to it. */
  @Test
  void aNewFolderWithoutNotesIsSeen() throws IOException {
    files.write("notes/1.org", "One.\n");
    open("* One\n", "");
    Files.createDirectories(path("notes/ideas/old"));
    assertFalse(isInSidebar("ideas"));
    HeadlessFx.run(() -> note.workbench.sidebarActions().lookAgain());
    HeadlessFx.waitUntil("folder", () -> isInSidebar("ideas"));
    click("ideas");
    assertTrue(isInSidebar("old"));
    // A folder without lines is no note.
    click("old");
    assertFalse(note.isEditing());
  }

  // --- Links to notes --------------------------------------------------------

  private void choose(String typed) {
    LinkSheet sheet = sheet(".link-sheet", LinkSheet.class);
    HeadlessFx.run(() -> sheet.field().setText(typed));
    HeadlessFx.waitUntil("notes", () -> !sheet.isSearching());
    HeadlessFx.run(() ->
        sheet
            .field()
            .fireEvent(
                new KeyEvent(
                    KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false)));
  }

  @Test
  void anEntryOfAListIsLinkedToANoteAtTheEndOfItsText() {
    files.write("notes/x.org", ":PROPERTIES:\n:ID: x-1\n:END:\n#+title: Herons\n");
    open("* One\nWords.\n** Two\n", "[ids]\nlink_with_id = true\n");
    note.select("One");

    note.run(CommandId.LINK_TO_NOTE);
    choose("her");

    HeadlessFx.waitUntil("text", () -> note.text().equals("Words.\n[[id:x-1][Herons]]"));
    note.assertFile("* One\nWords.\n** Two\n");
    note.run(CommandId.SAVE);
    note.awaitSaved();
    HeadlessFx.waitUntil(
        "file", () -> files.read(note.file).equals("* One\nWords.\n[[id:x-1][Herons]]\n** Two\n"));
  }

  @Test
  void aNewNoteIsMadeForTheSelectedWords() {
    files.write("notes/x.org", "#+title: Herons\n");
    open("* One\nSaw storks there.\n", "[ids]\nlink_with_id = true\n");
    note.edit("One");
    HeadlessFx.run(() -> {
      int start = note.text().indexOf("storks");
      note.control()
          .select(
              note.control().document().pointAt(start),
              note.control().document().pointAt(start + 6));
    });

    note.run(CommandId.LINK_TO_NOTE);
    choose("Storks of the river");

    HeadlessFx.waitUntil(
        "text", () -> note.text().contains("Saw [[id:" + NEW + "][storks]] there."));
    assertEquals(
        ID + "#+title: Storks of the river\n", files.read(path("notes/storks-of-the-river.org")));
    note.assertFile("* One\nSaw storks there.\n");
  }

  @Test
  void aNewNoteThatIsLinkedHasTheKindThatIsChosen() {
    files.write("notes/walks/long/x.org", "#+title: Herons\n");
    open("* One\nWords.\n", "[ids]\nlink_with_id = true\n" + KINDS);
    note.edit("One");
    note.run(CommandId.LINK_TO_NOTE);
    LinkSheet sheet = sheet(".link-sheet", LinkSheet.class);
    HeadlessFx.run(() -> sheet.field().setText("her"));
    HeadlessFx.waitUntil("notes", () -> !sheet.isSearching());
    // A note that is there has the kind it has.
    assertTrue(NoteWindow.fx(() -> sheet.kind().isDisabled()));
    HeadlessFx.run(() -> sheet.field().setText("Dam"));
    HeadlessFx.waitUntil("new", () -> !sheet.isSearching() && !sheet.kind().isDisabled());
    HeadlessFx.run(() -> sheet.kind().getSelectionModel().select(1));
    HeadlessFx.waitUntil(
        "folder",
        () ->
            !sheet.isSearching()
                && sheet.rows().getFirst().note().equals(TestWorkspace.shown("notes/walks/long")));
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("notes-link-kind", note.scene);
    note.press("link.sheet.insert");
    HeadlessFx.waitUntil("text", () -> note.text().contains("[[id:" + NEW + "][To Dam]]"));
    assertEquals(
        ID + "#+title: To Dam\n* Birds\n",
        files.read(path("notes/walks/long/" + today().substring(0, 4) + "-dam.org")));
  }

  @Test
  void withoutKindsTheSheetOfALinkHasNoneToChoose() {
    open("* One\nWords.\n", "");
    note.edit("One");
    note.run(CommandId.LINK_TO_NOTE);
    LinkSheet sheet = sheet(".link-sheet", LinkSheet.class);
    assertEquals(null, NoteWindow.fx(() -> sheet.kind().getScene()));
  }

  /**
   * Where a backslash separates nothing, a file with one in its name stands for that of Windows.
   */
  @Test
  void whereABackslashSeparatesEitherFormFindsANote() {
    List<Path> roots = List.of(files.root());
    List<Note> notes = List.of(new Note(path("notes\\x.org"), "Herons"));

    assertEquals(notes, NotebookActions.matching("notes/x", notes, roots, "\\").toList());
    assertEquals(notes, NotebookActions.matching("notes\\x", notes, roots, "\\").toList());
    assertEquals(notes, NotebookActions.matching("notes\\x", notes, roots, "/").toList());
    assertEquals(List.of(), NotebookActions.matching("notes/x", notes, roots, "/").toList());
  }

  @Test
  void withoutIdentifiersTheLinkHasThePathOfTheNote() {
    files.write("notes/x.org", "#+title: Herons\n");
    open("* One\nWords.\n", "[ids]\nlink_with_id = false\n");
    note.edit("One");
    HeadlessFx.run(() -> note.editor().moveTo(note.text().indexOf("Words")));
    note.run(CommandId.LINK_TO_NOTE);
    choose("her");
    HeadlessFx.waitUntil("text", () -> note.text().contains("[[file:notes/x.org][Herons]]Words."));
  }

  @Test
  void aNoteThatIsNotMadeIsNotLinked() {
    open("* One\nWords.\n", "");
    note.edit("One");
    note.run(CommandId.LINK_TO_NOTE);
    choose("Storks");
    awaitQuestion("notes");
    note.press("notes.folder.no");
    HeadlessFx.awaitLayout(note.scene);
    assertEquals("Words.\n", note.text());
    assertFalse(Files.exists(path("notes")));
  }

  // --- What it looks like ----------------------------------------------------

  @ParameterizedTest
  @EnumSource(Messages.Language.class)
  void theNotesAreReadable(Messages.Language language) {
    String name = language.name().toLowerCase(Locale.ROOT);
    files.write("notes/1.org", "#+title: Herons of the river\n");
    files.write("notes/2.org", "#+title: Éclairs\n");
    open("* One\n", "", language);
    note.run(CommandId.OPEN_DAILY_NOTE);
    note.press("note-editor.missing.create");
    awaitQuestion("journal");
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("notes-folder-" + name, note.scene);
    note.press("notes.folder.no");
    note.press("note-editor.close");
    note.run(CommandId.GO_TODAY);
    note.awaitSaid("notes.day.none");
    note.run(CommandId.NEW_NOTE);
    sheet(".note-sheet", NewNoteSheet.class);
    HeadlessFx.awaitLayout(note.scene);
    Snapshots.save("notes-new-" + name, note.scene);
    note.press("note.cancel");
    Snapshots.save("notes-day-" + name, note.scene);
    assertEquals(2, notes().size());
  }

  @Test
  void nothingOpensForADayThatThePreferencesRefuse() {
    open("* One\n", "[notes.daily]\ntemplate = [\"* {yyyy}\"]\n");
    note.run(CommandId.OPEN_DAILY_NOTE);
    HeadlessFx.waitUntil("page", () -> note.isEnabled(CommandId.GO_BACK));
    assertTrue(note.says(note.messages.text("notes.refused", "").strip()));
    assertEquals(Optional.empty(), NoteWindow.fx(() -> note.editor().passage()));
  }

  // --- A link to a note that is not there --------------------------------------

  private void followFirstLink() {
    HeadlessFx.run(() -> note.editor().moveTo(note.editor().text().indexOf("[[") + 3));
    note.run(CommandId.FOLLOW_LINK);
  }

  private void openWithLink(String link, String settings) {
    files.write("notes/known.org", "#+title: Known\n");
    open("* One\nSee " + link + " now.\n", settings);
    note.edit("One");
  }

  private void awaitOffer(String file) {
    note.awaitSaid("notes.offer", TestWorkspace.shown(file));
  }

  /**
   * The link gives what the user types in New Note, which makes the file that it is compared to.
   */
  @ParameterizedTest
  @CsvSource({
    "[[file:notes/walk.org]], walk",
    "[[file:notes/walk.org][Walk]], Walk",
    "[[file:notes/walk.org][the way]], walk",
    "[[file:notes/walk.org][*Walk*]], walk",
    "[[file:notes/walk.org::*Dam][Walk]], Walk",
    "file:notes/walk.org, walk",
  })
  void aLinkToANoteThatIsNotThereMakesTheNoteOfNewNote(String link, String title) {
    String settings =
        "[notes]\nnew_note_template = [\"#+title: {title}\", \"#+date: {yyyy}\", \"\"]\n";
    Path walk = path("notes/walk.org");
    openWithLink("[[file:a.org][x]]", settings);
    create(title);
    awaitEdited(walk);
    final String expected = files.read(walk);
    note.close();
    note = null;
    files.close();
    assertDoesNotThrow(() -> Files.delete(walk));

    openWithLink(link, settings);
    HeadlessFx.run(() -> note.editor().moveTo(note.editor().text().indexOf("file:notes") + 2));
    note.run(CommandId.FOLLOW_LINK);
    awaitOffer("notes/walk.org");
    assertFalse(Files.exists(walk));
    note.press("notes.offer.create");
    awaitEdited(walk);
    assertEquals(expected, files.read(walk));

    if (!link.contains("::")) {
      note.press("note-editor.close");
      note.edit("One");
      HeadlessFx.run(() -> note.editor().moveTo(note.editor().text().indexOf("file:notes") + 2));
      note.run(CommandId.FOLLOW_LINK);
      awaitEdited(walk);
      assertTrue(NoteWindow.fx(() -> !note.says(text("notes.offer.create"))));
    }
    assertFalse(Files.exists(path("notes/walk-2.org")));
  }

  private String text(String key) {
    return note.messages.text(key);
  }

  @Test
  void theOfferChangesNothingUntilItIsTakenAndIsThereOnce() {
    openWithLink("[[file:notes/walk.org]] and [[file:notes/other.org]]", "");
    Map<Path, String> before = files.disk();
    followFirstLink();
    awaitOffer("notes/walk.org");
    followFirstLink();
    HeadlessFx.run(() -> note.editor().moveTo(note.editor().text().indexOf("other") + 1));
    note.run(CommandId.FOLLOW_LINK);
    awaitOffer("notes/other.org");
    assertEquals(1, note.banners().size());
    HeadlessFx.run(() ->
        note.window.banners().lookupAll(".icon-button").stream()
            .map(Button.class::cast)
            .forEach(Button::fire));
    HeadlessFx.waitUntil("closed", () -> note.banners().isEmpty());
    assertEquals(before, files.disk());
    assertEquals(Optional.of(note.file), NoteWindow.fx(() -> note.workbench.notes().file()));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[file:walk.org]]",
        "[[file:notes/walk.txt]]",
        "[[file:notes/none/walk.org]]",
        "[[file:notes/.org]]",
        "[[file:notes]]",
        "[[file:../notes/walk.org]]",
        "[[file:notes/known.org::*Nothing]]",
        "[[id:none]]",
      })
  void whatWouldBeNoNoteIsToldAsBefore(String link) {
    openWithLink(link, "");
    Map<Path, String> before = files.disk();
    followFirstLink();
    HeadlessFx.waitUntil(
        "told",
        () -> note.control().lookup(".editor-prompt") instanceof Label label && label.isVisible());
    assertTrue(note.banners().isEmpty());
    assertEquals(before, files.disk());
  }

  @Test
  void aFileThatCameMeanwhileIsNotWrittenOverByTheOffer() {
    openWithLink("[[file:notes/walk.org]]", "");
    followFirstLink();
    awaitOffer("notes/walk.org");
    files.write("notes/walk.org", "mine\n");
    note.press("notes.offer.create");
    note.awaitSaid("write.reason.file-exists");
    assertEquals("mine\n", files.read(path("notes/walk.org")));
    assertEquals(Optional.of(note.file), NoteWindow.fx(() -> note.workbench.notes().file()));
  }

  @Test
  void aDryRunMakesNoNoteOfALink() {
    openWithLink("[[file:notes/walk.org]]", "[safety]\ndry_run = true\n");
    Map<Path, String> before = files.disk();
    followFirstLink();
    awaitOffer("notes/walk.org");
    note.press("notes.offer.create");
    note.awaitSaid("write.dry-run.title");
    assertEquals(before, files.disk());
  }

  /** The directory of a kind may be made, after the question of New Note. */
  @Test
  void aLinkIntoTheFolderOfAKindMakesANoteOfThisKind() {
    openWithLink("[[file:notes/walks/long/dam.org][Dam]]", KINDS);
    followFirstLink();
    awaitOffer("notes/walks/long/dam.org");
    note.press("notes.offer.create");
    awaitQuestion("notes/walks/long");
    note.press("notes.folder.yes");
    Path dam = path("notes/walks/long/dam.org");
    awaitEdited(dam);
    assertEquals(ID + "#+title: To dam\n* Birds\n", files.read(dam));
  }

  // --- A link that has only the name of a note -----------------------------------------------

  @Test
  void aNameLeadsToItsNoteAndToTheFileFirst() {
    Path walk = files.write("notes/walk.org", "#+title: The long walk\n");
    openWithLink("[[The long walk]]", "");
    followFirstLink();
    awaitEdited(walk);
    assertTrue(note.banners().isEmpty());
    note.close();

    open("* One\nSee [[Known]] now.\n* Known\nHere.\n", "");
    note.edit("One");
    followFirstLink();
    HeadlessFx.waitUntil(
        "the heading",
        () ->
            note.editor()
                .passage()
                .filter(one -> one.path().equals(note.file))
                .flatMap(Passage::entry)
                .filter(entry -> entry.title().equals("Known"))
                .isPresent());
  }

  @Test
  void ofSeveralNotesTheOneThatIsTakenIsTold() {
    files.write("notes/a/walk.org", "One.\n");
    files.write("notes/b/walk.org", "Another.\n");
    openWithLink("[[walk]]", "");
    followFirstLink();
    awaitEdited(path("notes/a/walk.org"));
    String told =
        note.messages.text(
            "editor.link.several-notes", "2", "walk", TestWorkspace.shown("notes/a/walk.org"));
    HeadlessFx.waitUntil(
        "told",
        () ->
            NoteWindow.fx(() ->
                note.control().lookup(".editor-prompt") instanceof Label label
                    && told.equals(label.getText())));
  }

  @Test
  void theOfferOfANameMakesTheNoteOfNewNoteAndTheLinkLeadsThere() {
    openWithLink("[[The long walk]]", "[notes]\nfile_id = false\n");
    final String before = files.read(note.file);
    followFirstLink();
    note.awaitSaid("notes.offer", "The long walk");
    Path walk = path("notes/the-long-walk.org");
    assertFalse(Files.exists(walk));
    note.press("notes.offer.create");
    awaitEdited(walk);
    assertEquals("#+title: The long walk\n", files.read(walk));
    assertEquals(before, files.read(note.file));
    note.press("note-editor.close");
    note.edit("One");
    followFirstLink();
    awaitEdited(walk);
    assertFalse(NoteWindow.fx(() -> note.says(text("notes.offer.create"))));
  }

  @Test
  void aDryRunMakesNoNoteOfAName() {
    openWithLink("[[The long walk]]", "[safety]\ndry_run = true\n");
    Map<Path, String> before = files.disk();
    followFirstLink();
    note.awaitSaid("notes.offer", "The long walk");
    note.press("notes.offer.create");
    note.awaitSaid("write.dry-run.title");
    assertEquals(before, files.disk());
  }
}
