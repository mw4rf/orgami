package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalPage;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.CarryOver;
import orgami.engine.journal.EarlierNotes.OpenTask;
import orgami.engine.notes.NoteWriter;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.JournalPreferences.NamedPart;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/** The tasks left in the notes of earlier days, on the page of today (M14-T15). */
@ExtendWith(HeadlessFx.class)
class JournalEarlierTest {
  private static final CommandId ID = CommandId.CARRY_OVER_OPEN_TASKS;

  /** Invented, as all that follows. */
  private static final String MONDAY =
      """
      #+title: 2027-02-01
      Rain all day.
      * TODO Ask who lends a small digger
      The one of last year was too wide for the gate.
      - [ ] Measure the gate
      ** TODO Note the price of a day
      * DONE Sweep the cellar
      * TODO Mend the tap of the garden
      """;

  private static final String TUESDAY =
      """
      #+title: 2027-02-02
      * TODO Return the books of the library
      * TODO Paint the door
      SCHEDULED: <2027-02-09 Tue>
      """;

  private static final String TODAY =
      """
      #+title: 2027-02-03
      Frost on the panes this morning.

      * Evening
      Soup, and an early night.
      """;

  private static final String WORK =
      "* TODO Compare the quotes of the painters\nSCHEDULED: <2027-02-03 Wed>\n";

  private static final String DIGGER = "Ask who lends a small digger";
  private static final String TAP = "Mend the tap of the garden";
  private static final String BOOKS = "Return the books of the library";

  @TempDir private Path directory;

  /** Roots before that of the files. */
  private String roots = "";

  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = JournalDays.TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    files.write("work.org", WORK);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void writeNotes() {
    files.write("days/2027-02-01.org", MONDAY);
    files.write("days/2027-02-02.org", TUESDAY);
    files.write("days/2027-02-03.org", TODAY);
  }

  /**
   * @param daily what the table of the notes of the days has, but for their folder
   */
  private void open(double width, String daily, String settings) {
    files.preferences(
        settings
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + daily
            + "[workspace]\nroots = ["
            + roots
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + EntryWindow.ALL);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.run(() -> window.stage().setMinWidth(0));
    HeadlessFx.show(window.stage(), width, 940);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    if (!roots.isEmpty()) {
      // The window tells of the missing folder first.
      press("Continue");
    }
    awaitPage();
  }

  private void open() {
    open(1000, "", "");
  }

  private void openWithNotes() {
    writeNotes();
    open();
    awaitEnabled();
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private void awaitPage() {
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private Command command(CommandId id) {
    return fx(() -> window.commands().get(id));
  }

  private boolean disabled(CommandId id) {
    return fx(() -> command(id).disabled().get());
  }

  private void awaitEnabled() {
    HeadlessFx.waitUntil("enabled", () -> !disabled(ID));
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !disabled(id));
    HeadlessFx.run(() -> command(id).run());
    HeadlessFx.awaitLayout(scene);
  }

  /** The titles of the lines of the part; nothing if it is not there. */
  private List<String> left() {
    return fx(() ->
        page().day().flatMap(day -> day.part(NamedPart.EARLIER_NOTES)).stream()
            .flatMap(part -> part.entries().stream())
            .map(line -> line.entry().title())
            .toList());
  }

  private void awaitLeft(String... titles) {
    HeadlessFx.waitUntil("left", () -> left().equals(List.of(titles)));
    awaitPage();
  }

  private Node line(String title) {
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .filter(node -> ((Text) node.lookup(".journal-row-title")).getText().equals(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no line " + title)));
  }

  private void openLine(String title) {
    HeadlessFx.click(scene, () -> line(title).lookup(".journal-row-title"));
    HeadlessFx.waitUntil("open", () -> fx(() -> line(title).lookup(".open-line") != null));
    awaitPage();
  }

  private Optional<Button> button(String text) {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(EntryWindow::isInSight)
            .filter(button -> text.equals(button.getText()))
            .findFirst());
  }

  private void press(String text) {
    HeadlessFx.waitUntil(text, () -> button(text).filter(one -> !one.isDisabled()).isPresent());
    Button button = button(text).orElseThrow();
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(scene);
  }

  /** What the sheet says, once it is there. */
  private List<String> sheet() {
    HeadlessFx.waitUntil("sheet", () -> fx(() -> window.sheets().openProperty().get()));
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        EntryWindow.all(scene.getRoot().lookup(".sheet-title").getParent())
            .filter(Label.class::isInstance)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private String banners() {
    return fx(() ->
        window.banners().banners().stream()
            .map(one -> one.title() + " / " + one.about() + " / " + one.text())
            .collect(Collectors.joining("\n")));
  }

  /** Every Org file, with its text. */
  private Map<Path, String> texts() {
    try (Stream<Path> paths = Files.walk(files.root())) {
      Map<Path, String> found = new TreeMap<>();
      paths
          .filter(file -> file.toString().endsWith(".org"))
          .forEach(file -> found.put(file, files.read(file)));
      return found;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Whether the files are these; a write under way, whose temporary file comes and goes, is not
   * yet.
   */
  private boolean onDisk(Map<Path, String> wanted) {
    try {
      return texts().equals(wanted);
    } catch (UncheckedIOException e) {
      return false;
    }
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private void awaitDisk(Map<Path, String> wanted) {
    HeadlessFx.waitUntil("files", () -> onDisk(wanted));
    HeadlessFx.waitUntil("idle", () -> !disabled(CommandId.CAPTURE));
    awaitPage();
  }

  private void undo(Map<Path, String> wanted) {
    run(CommandId.UNDO);
    awaitDisk(wanted);
    HeadlessFx.waitUntil("one step", () -> disabled(CommandId.UNDO));
  }

  /** What is read on the page of the note. */
  private String shown() {
    return fx(() ->
        EntryWindow.all(page().pane())
            .filter(EntryWindow::isInSight)
            .map(node ->
                switch (node) {
                  case Label label -> label.getText();
                  case Text text -> text.getText();
                  default -> "";
                })
            .collect(Collectors.joining("\n")));
  }

  // --- All of them -----------------------------------------------------------

  private static final String CARRIED =
      """
      * TODO Ask who lends a small digger
      The one of last year was too wide for the gate.
      - [ ] Measure the gate
      ** TODO Note the price of a day
      * TODO Mend the tap of the garden
      * TODO Return the books of the library
      """;

  @Test
  void theTasksGoToTheNoteInSightAndOneUndoBringsAllBack() {
    openWithNotes();
    Map<Path, String> before = texts();
    awaitLeft(DIGGER, TAP, BOOKS);
    assertEquals(
        List.of("1 Feb", "1 Feb", "2 Feb"),
        fx(() ->
            List.of(DIGGER, TAP, BOOKS).stream()
                .map(title -> ((Label) line(title).lookup(".journal-row-sign")).getText())
                .toList()));
    press("Carry Over");
    assertEquals(
        List.of(
            "Move 3 open tasks to the note of today?",
            DIGGER + "\n" + TAP + "\n" + BOOKS,
            "From the notes of 2 days, the oldest from Monday 1 February 2027. What is under a task"
                + " goes with it."),
        sheet());
    assertEquals(before, texts());
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("moved", () -> read("days/2027-02-02.org").indexOf("Return") < 0);
    awaitLeft();
    assertEquals(TODAY + CARRIED, read("days/2027-02-03.org"));
    assertEquals(
        "#+title: 2027-02-01\nRain all day.\n* DONE Sweep the cellar\n",
        read("days/2027-02-01.org"));
    HeadlessFx.waitUntil("in sight", () -> shown().contains(BOOKS));
    assertTrue(shown().contains(DIGGER));
    assertTrue(button("Carry Over").isEmpty(), "the part is gone, and its action");
    HeadlessFx.waitUntil("nothing left", () -> disabled(ID));
    assertEquals(
        "The notes of the 30 days before today have no open task without a date",
        fx(() -> command(ID).disabledReason().orElseThrow()));
    assertFalse(fx(() -> scene.getFocusOwner() == null), "the keyboard is somewhere");

    undo(before);
    awaitLeft(DIGGER, TAP, BOOKS);
    HeadlessFx.waitUntil("not in sight", () -> !shown().contains(BOOKS));
    awaitEnabled();
  }

  @Test
  void nothingIsWrittenIfTheUserDoesNotAgree() {
    openWithNotes();
    Map<Path, String> before = texts();
    run(ID);
    sheet();
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !fx(() -> window.sheets().openProperty().get()));
    awaitEnabled();
    assertEquals(before, texts());
    assertTrue(disabled(CommandId.UNDO));
  }

  @Test
  void aMissingNoteIsCreatedAndStaysAfterUndo() {
    writeNotes();
    Path note = files.root().resolve("days/2027-02-03.org");
    assertTrue(note.toFile().delete());
    open();
    Map<Path, String> before = new TreeMap<>(texts());
    awaitLeft(DIGGER, TAP, BOOKS);
    run(ID);
    assertTrue(
        sheet().getLast().contains("\nToday has no note yet: orgami creates it first."),
        sheet().toString());
    type(KeyCode.ENTER);
    awaitLeft();
    String made = files.read(note);
    assertTrue(made.endsWith(CARRIED), made);
    String created = made.substring(0, made.length() - CARRIED.length());
    assertFalse(created.isEmpty());
    HeadlessFx.waitUntil("in sight", () -> shown().contains(BOOKS));
    before.put(note, created);
    undo(before);
    awaitLeft(DIGGER, TAP, BOOKS);
  }

  /** What is typed in the note is saved first, and is there after the tasks have come and gone. */
  @Test
  void aNoteThatIsWrittenIsSavedAndLeftFirst() {
    openWithNotes();
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil(
        "editor", () -> fx(() -> workbench.notes().editor().focusedProperty().get()));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      var editor = workbench.notes().editor();
      editor.moveTo(editor.text().indexOf("Soup"));
    });
    type(KeyCode.X);
    String typed = TODAY.replace("Soup", "xSoup");
    run(ID);
    sheet();
    HeadlessFx.waitUntil("saved", () -> read("days/2027-02-03.org").equals(typed));
    assertFalse(fx(() -> page().pane().isEditor()));
    type(KeyCode.ENTER);
    awaitLeft();
    assertEquals(typed + CARRIED, read("days/2027-02-03.org"));
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> read("days/2027-02-03.org").equals(typed));
  }

  @Test
  void aDateTreeIsANoteLikeTheOthers() {
    String tree =
        """
        * 2027
        ** 2027-02 February
        *** 2027-02-01 Monday
        **** TODO Ask who lends a small digger
        ***** TODO Note the price of a day
        *** 2027-02-02 Tuesday
        **** TODO Return the books of the library
        *** 2027-02-03 Wednesday
        **** Evening
        """;
    files.write("tree.org", tree);
    open(1000, "mode = \"datetree\"\ndatetree_file = \"tree.org\"\n", "");
    Map<Path, String> before = texts();
    awaitLeft(DIGGER, BOOKS);
    press("Carry Over");
    sheet();
    type(KeyCode.ENTER);
    awaitLeft();
    assertEquals(
        """
        * 2027
        ** 2027-02 February
        *** 2027-02-01 Monday
        *** 2027-02-02 Tuesday
        *** 2027-02-03 Wednesday
        **** Evening
        **** TODO Ask who lends a small digger
        ***** TODO Note the price of a day
        **** TODO Return the books of the library
        """,
        read("tree.org"));
    HeadlessFx.waitUntil("in sight", () -> shown().contains(BOOKS));
    undo(before);
    awaitLeft(DIGGER, BOOKS);
  }

  /** The record that the file of today wants of what comes to it is asked for once. */
  @Test
  void theNoteOfARefileIsAskedFor() {
    writeNotes();
    open(1000, "", "[log]\nrefile = \"note\"\n");
    awaitLeft(DIGGER, TAP, BOOKS);
    Map<Path, String> before = texts();
    run(ID);
    sheet();
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("note", () -> noteSheet().isPresent());
    HeadlessFx.awaitLayout(scene);
    assertEquals(before, texts());
    HeadlessFx.run(() -> noteSheet().orElseThrow().text().setText("late"));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitLeft();
    String note = read("days/2027-02-03.org");
    assertEquals(3, note.split("Refiled on", -1).length - 1, note);
    assertEquals(3, note.split("late\n", -1).length - 1, note);
    undo(before);
  }

  private Optional<NoteSheet> noteSheet() {
    return EntryWindow.all(scene.getRoot())
        .filter(NoteSheet.class::isInstance)
        .map(NoteSheet.class::cast)
        .findFirst();
  }

  // --- One of them -----------------------------------------------------------

  /** What the engine makes of the files for one task. */
  private Map<Path, String> byEngine(String title) {
    SessionState state = session.stateProperty().get();
    EntryInfo task =
        state.content().index().files().stream()
            .flatMap(file -> file.outline().entries().stream())
            .filter(entry -> entry.title().equals(title))
            .findFirst()
            .orElseThrow();
    CarryOver command =
        assertInstanceOf(
                CarryOver.Planned.Ready.class,
                CarryOver.of(
                    state.preferences(),
                    new NoteWriter(
                        state.preferences(),
                        () -> "none",
                        JournalDays.TODAY.atStartOfDay(),
                        DateNames.ENGLISH),
                    state.content().index(),
                    state.content().roots(),
                    JournalDays.TODAY,
                    List.of(new OpenTask(task, JournalDays.TODAY.minusDays(2))),
                    new NoteInput.Unasked()))
            .command();
    Map<Path, String> texts = new TreeMap<>(texts());
    SettingsReader reader = new SettingsReader(state.preferences());
    for (CarryOver.Step step : command.steps()) {
      for (CarryOver.Write write : step.writes(List.of())) {
        OrgFile file = reader.read(write.file(), SourceText.of(texts.get(write.file())));
        OptionalInt place =
            write.entry().isEmpty()
                ? OptionalInt.empty()
                : OptionalInt.of(task.file().document().allEntries().indexOf(task.entry()));
        Outcome outcome =
            write
                .operation()
                .plan(
                    new Situation(
                        file, place, state.preferences(), JournalDays.TODAY.atStartOfDay()));
        texts.put(
            write.file(),
            assertInstanceOf(Outcome.Planned.class, outcome)
                .plan()
                .apply(file.document().source())
                .text()
                .text());
      }
    }
    return texts;
  }

  @Test
  void oneTaskGoesWithWhatIsUnderItAsTheEngineMovesIt() {
    openWithNotes();
    Map<Path, String> before = new TreeMap<>(texts());
    Map<Path, String> expected = byEngine(DIGGER);
    openLine(DIGGER);
    press("To the Note of Today");
    awaitDisk(expected);
    assertEquals(
        TODAY + CARRIED.substring(0, CARRIED.indexOf("* TODO Mend")), read("days/2027-02-03.org"));
    awaitLeft(TAP, BOOKS);
    undo(before);
    awaitLeft(DIGGER, TAP, BOOKS);
  }

  @Test
  void aTaskThatIsDoneOrScheduledLeavesThePart() {
    openWithNotes();
    awaitLeft(DIGGER, TAP, BOOKS);
    HeadlessFx.click(scene, () -> line(TAP).lookup(".day-mark"));
    awaitLeft(DIGGER, BOOKS);
    assertTrue(read("days/2027-02-01.org").contains("* DONE Mend the tap"), "where it is");

    openLine(BOOKS);
    run(CommandId.SCHEDULE);
    HeadlessFx.waitUntil("popover", () -> dateField().isPresent());
    HeadlessFx.run(() -> {
      dateField().orElseThrow().requestFocus();
      dateField().orElseThrow().setText("2027-02-04");
    });
    HeadlessFx.awaitLayout(scene);
    press("Set Date");
    awaitLeft(DIGGER);
    assertTrue(
        read("days/2027-02-02.org")
            .contains("* TODO Return the books of the library\nSCHEDULED: <2027-02-04 Thu>\n"),
        read("days/2027-02-02.org"));
  }

  private Optional<TextField> dateField() {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(TextField.class::isInstance)
            .map(TextField.class::cast)
            .filter(field -> "Date and time, typed".equals(field.getAccessibleText()))
            .findFirst());
  }

  // --- What stands in the way ------------------------------------------------

  /** The task changes while the sheet is there. */
  @Test
  void aTaskThatHasChangedRefusesAllAndNamesItsFile() {
    openWithNotes();
    run(ID);
    sheet();
    files.edit(files.root().resolve("days/2027-02-02.org"), "the books", "the three books");
    Map<Path, String> before = texts();
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("told", () -> !banners().isEmpty());
    assertTrue(banners().contains(Path.of("days", "2027-02-02.org").toString()), banners());
    assertTrue(banners().contains("The entry is no longer there."), banners());
    HeadlessFx.waitUntil("idle", () -> !disabled(CommandId.CAPTURE));
    assertEquals(before, texts());
    assertTrue(disabled(CommandId.UNDO));
  }

  /** The file is closed to writing while the sheet is there. */
  @Test
  void aFileThatCannotBeWrittenRefusesAllAndIsNamed() {
    openWithNotes();
    Map<Path, String> before = texts();
    run(ID);
    sheet();
    Path monday = files.root().resolve("days/2027-02-01.org");
    assertTrue(monday.toFile().setWritable(false));
    try {
      type(KeyCode.ENTER);
      HeadlessFx.waitUntil("told", () -> !banners().isEmpty());
      assertTrue(banners().contains("2027-02-01.org"), banners());
      assertEquals(before, texts());
      assertTrue(disabled(CommandId.UNDO));
    } finally {
      assertTrue(monday.toFile().setWritable(true));
    }
  }

  /** A file that is known to be locked is left out, and the sheet names it. */
  @Test
  void whatIsInALockedFileStaysAndIsTold() {
    writeNotes();
    Path tuesday = files.root().resolve("days/2027-02-02.org");
    assertTrue(tuesday.toFile().setWritable(false));
    try {
      open();
      awaitLeft(DIGGER, TAP, BOOKS);
      run(ID);
      assertEquals("Move 2 open tasks to the note of today?", sheet().getFirst());
      assertTrue(
          sheet()
              .getLast()
              .endsWith(
                  "\nOne more stays where it is, in a file that cannot be written: "
                      + Path.of("days", "2027-02-02.org")),
          sheet().toString());
      type(KeyCode.ENTER);
      awaitLeft(BOOKS);
      openLine(BOOKS);
      assertTrue(button("To the Note of Today").orElseThrow().isDisabled());
      HeadlessFx.waitUntil("disabled", () -> disabled(ID));
      assertTrue(button("Carry Over").orElseThrow().isDisabled());
      assertTrue(fx(() -> command(ID).disabledReason().orElseThrow()).contains("2027-02-02.org"));
    } finally {
      assertTrue(tuesday.toFile().setWritable(true));
    }
  }

  private void awaitReason(String start) {
    HeadlessFx.waitUntil(
        start,
        () -> disabled(ID) && fx(() -> command(ID).disabledReason().orElse("")).startsWith(start));
  }

  @Test
  void aLockedNoteOfTodayDisablesTheMove() {
    writeNotes();
    Path today = files.root().resolve("days/2027-02-03.org");
    assertTrue(today.toFile().setWritable(false));
    try {
      open();
      awaitReason("The note of today, " + Path.of("days", "2027-02-03.org") + ", cannot be");
      awaitLeft(DIGGER, TAP, BOOKS);
      assertTrue(button("Carry Over").orElseThrow().isDisabled());
      openLine(TAP);
      assertTrue(button("To the Note of Today").orElseThrow().isDisabled());
    } finally {
      assertTrue(today.toFile().setWritable(true));
    }
  }

  @Test
  void withoutTheOfferThereIsNoPartAndNoCommand() {
    writeNotes();
    open(1000, "carry_over = \"off\"\n", "");
    awaitReason("The preferences leave these tasks where they are");
    awaitLeft();
  }

  @Test
  void withoutNotesOfTheDaysThereIsNoPartAndNoCommand() {
    writeNotes();
    open(1000, "mode = \"off\"\n", "");
    awaitReason("The preferences want no notes for the days");
    awaitLeft();
  }

  // --- The folder of a month --------------------------------------------------

  private static final String MONTHS = "file_name = \"{yyyy}-{MM}/{dd}.org\"\n";
  private static final String SEEDS = "* TODO Order the seeds\nThe early ones.\n";

  /** The last day of a month has a task, and the new month has no folder yet. */
  private void openMonths(String settings) {
    files.write("days/2027-01/30.org", "Rain.\n" + SEEDS);
    open(1000, MONTHS, settings);
    awaitLeft("Order the seeds");
  }

  private Path february() {
    return files.root().resolve("days/2027-02");
  }

  @Test
  void theFolderOfANewMonthIsCreatedWithTheNoteAndBothStayAfterUndo() {
    openMonths("");
    Map<Path, String> before = new TreeMap<>(texts());
    press("Carry Over");
    assertTrue(
        sheet()
            .getLast()
            .contains(
                "\nToday has no note yet, nor the folder “"
                    + Path.of("days", "2027-02")
                    + "” for it: orgami creates both first."),
        sheet().toString());
    assertFalse(Files.exists(february()), "only once the user agrees");
    type(KeyCode.ENTER);
    awaitLeft();
    Path note = february().resolve("03.org");
    String made = files.read(note);
    assertTrue(made.endsWith(SEEDS), made);
    assertEquals("Rain.\n", read("days/2027-01/30.org"));
    HeadlessFx.waitUntil("in sight", () -> shown().contains("Order the seeds"));
    before.put(note, made.substring(0, made.length() - SEEDS.length()));
    undo(before);
    awaitLeft("Order the seeds");
    assertTrue(Files.isDirectory(february()));
  }

  /** Without a sheet of the move, the folder is asked for as for every new note. */
  @Test
  void oneTaskAsksForTheFolder() {
    openMonths("");
    Map<Path, String> before = texts();
    openLine("Order the seeds");
    press("To the Note of Today");
    assertEquals(
        messages.text("notes.folder.title", Path.of("days", "2027-02").toString()),
        sheet().getFirst());
    press(messages.text("notes.folder.no"));
    HeadlessFx.waitUntil("closed", () -> !fx(() -> window.sheets().openProperty().get()));
    assertFalse(Files.exists(february()));
    assertEquals(before, texts());

    press("To the Note of Today");
    sheet();
    press(messages.text("notes.folder.yes"));
    awaitLeft();
    assertTrue(files.read(february().resolve("03.org")).endsWith(SEEDS));
  }

  /** What is refused after the folder leaves it empty, and the next attempt goes on from there. */
  @Test
  void aRefusalAfterTheFolderLeavesNothingHalfMade() {
    openMonths("");
    run(ID);
    sheet();
    files.edit(files.root().resolve("days/2027-01/30.org"), "The early", "The late");
    Map<Path, String> before = texts();
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("told", () -> !banners().isEmpty());
    assertTrue(banners().contains(Path.of("days", "2027-01", "30.org").toString()), banners());
    HeadlessFx.waitUntil("idle", () -> !disabled(CommandId.CAPTURE));
    assertEquals(before, texts());
    assertTrue(disabled(CommandId.UNDO));

    session.refresh();
    awaitLeft("Order the seeds");
    run(ID);
    sheet();
    type(KeyCode.ENTER);
    awaitLeft();
    assertTrue(files.read(february().resolve("03.org")).endsWith("The late ones.\n"));
  }

  @Test
  void aDryRunCreatesNoFolder() {
    openMonths("[safety]\ndry_run = true\n");
    Map<Path, String> before = texts();
    run(ID);
    sheet();
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("told", () -> !banners().isEmpty());
    assertTrue(banners().contains(messages.text("write.reason.directory-not-found")), banners());
    assertFalse(Files.exists(february()));
    assertEquals(before, texts());
  }

  @Test
  void aFolderThatCannotBeWrittenDisablesTheMove() {
    files.write("days/2027-01/30.org", SEEDS);
    Path days = files.root().resolve("days");
    assertTrue(days.toFile().setWritable(false));
    try {
      open(1000, MONTHS, "");
      awaitReason("The note of today cannot be created in the folder “days”");
      awaitLeft("Order the seeds");
      assertTrue(button("Carry Over").orElseThrow().isDisabled());
    } finally {
      assertTrue(days.toFile().setWritable(true));
    }
  }

  /** A root that is not there is as the user has it: orgami does not create it. */
  @Test
  void aMissingRootIsNamedAndNotMade() {
    Path gone = files.root().resolveSibling("gone");
    files.write("days/2027-02-01.org", MONDAY);
    roots = TestWorkspace.quoted(gone) + ", ";
    open();
    awaitReason("The folder “gone”, where the note of today goes, does not exist");
    awaitLeft();
    assertFalse(Files.exists(gone));
  }

  @Test
  void aNoteOlderThanTheDaysThatCountIsLeftAlone() {
    writeNotes();
    open(1000, "carry_over_days = 1\n", "");
    awaitLeft(BOOKS);
  }

  @Test
  void aDryRunShowsWhatWouldBeWritten() {
    writeNotes();
    open(1000, "", "[safety]\ndry_run = true\n");
    awaitLeft(DIGGER, TAP, BOOKS);
    Map<Path, String> before = texts();
    awaitEnabled();
    assertTrue(button("Carry Over").orElseThrow().isDisabled(), "as To Today");
    run(ID);
    sheet();
    type(KeyCode.ENTER);
    // The tasks of each day are added and taken away.
    HeadlessFx.waitUntil(
        "pages",
        () ->
            fx(() ->
                scene.getRoot().lookupAll(".sheet").stream()
                    .filter(ChangeSheet.class::isInstance)
                    .anyMatch(sheet -> ((ChangeSheet) sheet).pages().size() == 4)));
    assertEquals(before, texts());
  }

  // --- The day ---------------------------------------------------------------

  @Test
  void onlyTodayHasThePart() {
    openWithNotes();
    awaitLeft(DIGGER, TAP, BOOKS);
    for (KeyCode way : List.of(KeyCode.LEFT, KeyCode.RIGHT)) {
      HeadlessFx.run(() -> page().days().requestFocus());
      type(way);
      awaitPage();
      assertEquals(List.of(), left());
      // The menu of the note of another day has nothing to carry over.
      HeadlessFx.run(workbench::carryOverToShownDay);
      HeadlessFx.awaitLayout(scene);
      assertFalse(fx(() -> window.sheets().openProperty().get()));
      run(CommandId.GO_TODAY);
      awaitLeft(DIGGER, TAP, BOOKS);
    }
    HeadlessFx.run(workbench::carryOverToShownDay);
    assertEquals("Move 3 open tasks to the note of today?", sheet().getFirst());
  }

  /** The band of the month and the panel read what the Journal reads, and have no action. */
  @Test
  void theAgendaListsTheTasksToo() {
    openWithNotes();
    awaitLeft(DIGGER, TAP, BOOKS);
    run(CommandId.SHOW_AGENDA);
    run(CommandId.SHOW_DAY);
    HeadlessFx.waitUntil(
        "panel", () -> workbench.isComplete() && inAgenda(workbench.agendaView().lines()));
    run(CommandId.SHOW_MONTH);
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(JournalDays.TODAY);
      workbench.calendar().requestFocus();
    });
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "band",
        () ->
            workbench.isComplete()
                && inAgenda(workbench.openedBand().flatMap(band -> band.lines())));
    HeadlessFx.awaitLayout(scene);
    assertTrue(button("Carry Over").isEmpty());
  }

  private static boolean inAgenda(Optional<JournalDay> day) {
    return day.flatMap(one -> one.part(NamedPart.EARLIER_NOTES)).stream()
        .flatMap(part -> part.entries().stream())
        .map(line -> line.entry().title())
        .toList()
        .equals(List.of(DIGGER, TAP, BOOKS));
  }

  private MenuItem ofMenu() {
    return fx(() ->
        ((MenuButton) scene.lookup(".journal-note-menu"))
            .getItems().stream()
                .filter(item -> item.getText().startsWith("Carry Over Open Tasks…"))
                .findFirst()
                .orElseThrow());
  }

  @Test
  void theMenuOfTheNoteHasTheCommandOnTodayOnly() {
    openWithNotes();
    awaitLeft(DIGGER, TAP, BOOKS);
    MenuItem item = ofMenu();
    assertTrue(fx(item::isVisible));
    assertFalse(fx(item::isDisable));
    assertEquals("Carry Over Open Tasks…", fx(item::getText));
    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.LEFT);
    awaitPage();
    HeadlessFx.waitUntil("not on another day", () -> !fx(item::isVisible));
    run(CommandId.GO_TODAY);
    awaitLeft(DIGGER, TAP, BOOKS);
    HeadlessFx.waitUntil("today", () -> fx(item::isVisible));
    HeadlessFx.run(item::fire);
    assertEquals("Move 3 open tasks to the note of today?", sheet().getFirst());
    type(KeyCode.ENTER);
    awaitLeft();
    HeadlessFx.waitUntil("nothing left", () -> fx(item::isDisable));
    assertEquals(
        "Carry Over Open Tasks…\nThe notes of the 30 days before today have no open task without a"
            + " date",
        fx(item::getText));
    HeadlessFx.run(() -> ((MenuButton) scene.lookup(".journal-note-menu")).show());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-earlier-menu", fx(() -> item.getParentPopup().getScene()));
    HeadlessFx.run(() -> ((MenuButton) scene.lookup(".journal-note-menu")).hide());
  }

  // --- The keyboard and the audit --------------------------------------------

  private String focused() {
    return fx(() -> scene.getFocusOwner() instanceof Button button ? button.getText() : "");
  }

  @Test
  void theKeyboardAloneMovesOneThenAll() {
    openWithNotes();
    awaitLeft(DIGGER, TAP, BOOKS);
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.END, KeyCode.RIGHT, KeyCode.TAB);
    for (int i = 0; i < 10 && !focused().equals("To the Note of Today"); i++) {
      type(KeyCode.TAB);
    }
    assertEquals("To the Note of Today", focused());
    type(KeyCode.ENTER);
    awaitLeft(DIGGER, TAP);
    assertTrue(fx(() -> page().lookup(".journal-rows").isFocused()), "the lines have the keyboard");
    run(ID);
    sheet();
    type(KeyCode.ENTER);
    awaitLeft();
    assertTrue(read("days/2027-02-03.org").contains(TAP));
  }

  @Test
  void thePartAndItsSheetAreWellSaid() {
    AccessibilityAudit audit = new AccessibilityAudit();
    openWithNotes();
    openLine(DIGGER);
    HeadlessFx.run(() -> {
      audit.readNames("earlier notes", scene.getRoot());
      audit.readSizes("earlier notes", scene.getRoot());
    });
    audit.measure("earlier notes", scene, scene::getRoot);
    run(ID);
    sheet();
    HeadlessFx.run(
        () -> audit.readNames("carry over", scene.getRoot().lookup(".sheet-title").getParent()));
    AccessibilityBaseline.check("journal-earlier", audit);
  }

  // --- To be looked at -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "1000, FRENCH", "760, ENGLISH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    writeNotes();
    open(width, "", "");
    awaitEnabled();
    awaitLeft(DIGGER, TAP, BOOKS);
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    Snapshots.save("journal-earlier-part" + end, scene);
    // Without room beside the name, the action is under it.
    assertEquals(
        1,
        fx(() ->
            page().lookupAll(".day-column-title").stream()
                .map(node -> Math.round(((Label) node).getHeight()))
                .distinct()
                .count()),
        "the name of a part is on one line");
    openLine(DIGGER);
    HeadlessFx.waitUntil(
        "text",
        () ->
            fx(() ->
                page().lookup(".open-line-text") instanceof Label text
                    && text.getText().startsWith("The one")));
    HeadlessFx.run(
        () -> page().reveal(button(messages.text("journal.earlier.to-note")).orElseThrow()));
    awaitPage();
    Snapshots.save("journal-earlier-open" + end, scene);
    press(messages.text("journal.earlier.carry-over"));
    sheet();
    Snapshots.save("journal-earlier-sheet" + end, scene);
    type(KeyCode.ENTER);
    awaitLeft();
    HeadlessFx.waitUntil("in sight", () -> shown().contains(BOOKS));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-earlier-after" + end, scene);
  }
}
