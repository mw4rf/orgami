package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.IntStream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.MonthPopover;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalPage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/** The marks of the week of the Journal, the small month and Go to Date (plan/UI.md §3). */
@ExtendWith(HeadlessFx.class)
class JournalWeekTest {
  /** A Wednesday. */
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Entries on Monday, Wednesday, Friday, and on the 16th. Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * TODO Water the plants
      SCHEDULED: <2026-12-02 Wed 14:00>
      * Reading group
      <2026-11-30 Mon 18:30-20:00>
      * Choir
      <2026-12-04 Fri 18:00>
      * Market
      <2026-12-16 Wed 10:15>
      """;

  /** Notes on Tuesday, Wednesday, and on the 17th. Invented. */
  private static final String TREE =
      """
      * 2026
      ** 2026-12 December
      *** 2026-12-01 Tuesday
      The first frost.
      *** 2026-12-02 Wednesday
      Soup, and an early night.
      *** 2026-12-17 Thursday
      Snow.
      """;

  @TempDir private Path directory;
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
    files.today = TODAY;
    files.clock = new SettableClock("2026-12-02T09:40:00", ZoneOffset.UTC);
    files.write("house.org", HOUSE);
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
    for (String day : List.of("2026-12-01", "2026-12-02", "2026-12-17")) {
      files.write("days/" + day + ".org", "#+title: " + day + "\nThe ground was frozen.\n");
    }
  }

  private void open(String notes, double width) {
    files.preferences(
        notes
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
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
    HeadlessFx.show(window.stage(), width, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void openWithFiles() {
    writeNotes();
    open("[notes.daily]\ndirectory = \"days\"\n", 1000);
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

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  /** The days of the row whose cell has a sign, by their place in the week. */
  private List<Integer> signs(String sign) {
    return fx(() -> {
      List<Node> cells = List.copyOf(page().lookupAll(".week-day"));
      return IntStream.range(0, cells.size())
          .filter(i -> cells.get(i).lookup(sign).isVisible())
          .boxed()
          .toList();
    });
  }

  private Node cell(int index) {
    return List.copyOf(page().lookupAll(".week-day")).get(index);
  }

  /** The day whose lines are shown; none for the moment between two days. */
  private LocalDate day() {
    return fx(() -> page().day().map(JournalDay::day).orElse(LocalDate.MIN));
  }

  private MonthPopover popover() {
    HeadlessFx.waitUntil("small month", () -> workbench.smallMonth().isPresent());
    HeadlessFx.awaitLayout(scene);
    return fx(() -> workbench.smallMonth().orElseThrow());
  }

  private boolean isOpen() {
    return fx(() -> scene.lookup(".month-popover") != null);
  }

  private Node dayOfMonth(MonthPopover popover, String name) {
    return popover.lookupAll(".month-day").stream()
        .filter(node -> node.getAccessibleText().contains(name))
        .findFirst()
        .orElseThrow();
  }

  private TextField field(MonthPopover popover) {
    return fx(() -> (TextField) popover.lookup(".text-field"));
  }

  private void type(MonthPopover popover, String text) {
    HeadlessFx.run(() -> field(popover).setText(text));
    HeadlessFx.awaitLayout(scene);
  }

  private String reading(MonthPopover popover) {
    return fx(() -> ((Label) popover.lookup(".date-reading")).getText());
  }

  // --- The marks -------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"files", "datetree", "off"})
  void theWeekHasTheMarksOfItsNotesAndOfItsEntries(String mode) {
    switch (mode) {
      case "files" -> {
        openWithFiles();
      }
      case "datetree" -> {
        files.write("journal.org", TREE);
        open("[notes.daily]\nmode = \"datetree\"\ndatetree_file = \"journal.org\"\n", 1000);
      }
      default -> {
        writeNotes();
        open("[notes.daily]\nmode = \"off\"\ndirectory = \"days\"\n", 1000);
      }
    }
    List<Integer> notes = mode.equals("off") ? List.of() : List.of(1, 2);
    assertEquals(List.of(0, 2, 4), signs(".day-dot"));
    assertEquals(notes, signs(".day-corner"));

    String monday = "Monday 30 November 2026";
    assertTrue(fx(() -> cell(0).getAccessibleText()).endsWith(monday + ", has entries"));
    assertEquals(
        !mode.equals("off"), fx(() -> cell(2).getAccessibleText()).endsWith(", has a note"));
    assertEquals(
        fx(() -> cell(2).getAccessibleText()), fx(() -> page().days().getAccessibleText()));

    // Those of the small month are the same ones, and those of the other weeks.
    HeadlessFx.click(scene, () -> page().monthButton());
    MonthPopover month = popover();
    assertEquals(
        mode.equals("off") ? 0 : 3,
        fx(() -> (int) month.lookupAll(".day-corner").stream().filter(Node::isVisible).count()));
    assertEquals(
        4, fx(() -> (int) month.lookupAll(".day-dot").stream().filter(Node::isVisible).count()));
  }

  /** The entry of the note is that of the text that the page reads, not that of the workspace. */
  @Test
  void theNoteOfADayInADateTreeIsShown() {
    List<String> logged = new CopyOnWriteArrayList<>();
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
              logged.add(record.getLoggerName() + ": " + record.getMessage());
            }
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    Logger root = Logger.getLogger("");
    root.addHandler(handler);
    try {
      files.write("journal.org", TREE);
      open("[notes.daily]\nmode = \"datetree\"\ndatetree_file = \"journal.org\"\n", 1000);
      HeadlessFx.waitUntil("note", () -> says("Soup, and an early night."));
      assertFalse(fx(() -> page().hasFailed()));
      HeadlessFx.run(() -> page().days().requestFocus());
      HeadlessFx.type(KeyCode.LEFT);
      awaitPage();
      HeadlessFx.waitUntil("the day before", () -> says("The first frost."));
      assertFalse(says("Soup, and an early night."));
      // The files are read again, and it is still there.
      files.write("journal.org", TREE.replace("The first frost.", "The first snow."));
      session.refresh();
      HeadlessFx.waitUntil("read again", () -> says("The first snow."));
      assertFalse(fx(() -> page().hasFailed()));
    } finally {
      root.removeHandler(handler);
    }
    assertEquals(List.of(), logged);
  }

  private boolean says(String text) {
    return fx(() ->
        page().pane().lookupAll(".page-flow").stream()
            .filter(EntryWindow::isInSight)
            .flatMap(NoteWindow::all)
            .anyMatch(node -> node instanceof Text words && words.getText().contains(text)));
  }

  @Test
  void theMarksFollowTheFilesAndTheWeek() {
    openWithFiles();
    files.write("days/2026-12-03.org", "#+title: 2026-12-03\n");
    files.write("house.org", HOUSE + "* Fair\n<2026-12-06 Sun>\n");
    session.refresh();
    HeadlessFx.waitUntil("note", () -> signs(".day-corner").equals(List.of(1, 2, 3)));
    HeadlessFx.waitUntil("entry", () -> signs(".day-dot").equals(List.of(0, 2, 4, 6)));

    HeadlessFx.run(() -> page().days().requestFocus());
    HeadlessFx.type(KeyCode.PAGE_DOWN);
    HeadlessFx.type(KeyCode.PAGE_DOWN);
    HeadlessFx.waitUntil("16", () -> day().equals(LocalDate.of(2026, 12, 16)));
    awaitPage();
    assertEquals(List.of(2), signs(".day-dot"));
    assertEquals(List.of(3), signs(".day-corner"));
  }

  @Test
  void theMarksAreToldInFrench() {
    messages = Messages.load(Language.FRENCH);
    openWithFiles();
    String spoken = fx(() -> cell(2).getAccessibleText());
    assertTrue(spoken.endsWith("2026, avec des entrées, avec une note"), spoken);
  }

  // --- The small month -------------------------------------------------------

  @Test
  void aDayOfTheSmallMonthIsShown() {
    openWithFiles();
    HeadlessFx.click(scene, () -> page().monthButton());
    MonthPopover first = popover();
    HeadlessFx.click(
        scene,
        () ->
            first.lookup(".month-header").lookupAll(".icon-button").stream()
                .reduce((_, last) -> last)
                .orElseThrow());
    HeadlessFx.awaitLayout(scene);
    assertTrue(isOpen(), "the month changes in the popover");
    assertEquals(TODAY, day());
    HeadlessFx.click(scene, () -> dayOfMonth(first, "Friday 15 January 2027"));
    HeadlessFx.waitUntil("15", () -> day().equals(LocalDate.of(2027, 1, 15)));
    awaitPage();
    assertFalse(isOpen());

    run(CommandId.SHOW_SMALL_MONTH);
    popover();
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("16", () -> day().equals(LocalDate.of(2027, 1, 16)));
    assertFalse(isOpen());
  }

  @Test
  void theKeyboardStaysInTheMonthAndGoesBackToTheButton() {
    openWithFiles();
    HeadlessFx.run(() -> page().monthButton().requestFocus());
    HeadlessFx.type(KeyCode.SPACE);
    MonthPopover month = popover();
    for (int i = 0; i < 7; i++) {
      assertTrue(fx(() -> isIn(month, scene.getFocusOwner())), "step " + i);
      if (i < 4) {
        HeadlessFx.type(KeyCode.TAB);
      } else {
        HeadlessFx.run(() -> {
          Robot robot = new Robot();
          robot.keyPress(KeyCode.SHIFT);
          robot.keyType(KeyCode.TAB);
          robot.keyRelease(KeyCode.SHIFT);
        });
      }
      HeadlessFx.awaitLayout(scene);
    }
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(isOpen());
    assertEquals(page().monthButton(), fx(scene::getFocusOwner));
    assertEquals(TODAY, day());
  }

  private static boolean isIn(Node ancestor, Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (one == ancestor) {
        return true;
      }
    }
    return false;
  }

  @Test
  void theSmallMonthIsOfTheJournalAlone() {
    openWithFiles();
    run(CommandId.SHOW_AGENDA);
    HeadlessFx.waitUntil("agenda", workbench::isComplete);
    assertTrue(fx(() -> window.commands().get(CommandId.SHOW_SMALL_MONTH).disabled().get()));
    assertFalse(fx(() -> window.commands().get(CommandId.GO_TO_DATE).disabled().get()));
  }

  // --- Go to Date ------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "ENGLISH, tomorrow, 2026-12-03, Tomorrow",
    "ENGLISH, fri, 2026-12-04, Friday 4 December 2026",
    "ENGLISH, 15 mar, 2027-03-15, Monday 15 March 2027",
    "ENGLISH, 2025-02-28, 2025-02-28, Friday 28 February 2025",
    "FRENCH, demain, 2026-12-03, Demain",
    "FRENCH, ven, 2026-12-04, endredi 4 décembre 2026",
    "FRENCH, 15.03., 2027-03-15, undi 15 mars 2027"
  })
  void aTypedDayIsToldThenShown(Language language, String text, LocalDate wanted, String told) {
    messages = Messages.load(language);
    openWithFiles();
    run(CommandId.GO_TO_DATE);
    MonthPopover asked = popover();
    assertEquals(field(asked), fx(scene::getFocusOwner));
    type(asked, text);
    assertTrue(reading(asked).contains(told), reading(asked));
    assertEquals(TODAY, day());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("day", () -> day().equals(wanted));
    assertFalse(isOpen());
  }

  @Test
  void whatIsNoDayIsToldInPlaceAndChangesNothing() {
    openWithFiles();
    run(CommandId.GO_TO_DATE);
    MonthPopover asked = popover();
    for (String text : List.of("", "smarch", "2026-02-30", "14:00", "fri 14:00", "25:99")) {
      type(asked, text);
      assertFalse(reading(asked).isBlank(), text);
      assertEquals(
          !text.isEmpty(),
          fx(() ->
              asked.lookup(".date-reading").getPseudoClassStates().stream()
                  .anyMatch(state -> state.getPseudoClassName().equals("invalid"))),
          text);
      HeadlessFx.type(KeyCode.ENTER);
      HeadlessFx.awaitLayout(scene);
      assertTrue(isOpen(), text);
      assertEquals(TODAY, day());
    }
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(isOpen());
    assertEquals(TODAY, day());
  }

  @Test
  void theKeysOfTheMonthTakeThePlaceOfWhatIsTyped() {
    openWithFiles();
    run(CommandId.GO_TO_DATE);
    MonthPopover asked = popover();
    type(asked, "fri");
    // Over the two buttons of the month.
    HeadlessFx.type(KeyCode.TAB, KeyCode.TAB, KeyCode.TAB, KeyCode.RIGHT);
    HeadlessFx.awaitLayout(scene);
    assertEquals("", fx(() -> field(asked).getText()));
    assertEquals("Saturday 5 December 2026", reading(asked));
    HeadlessFx.type(KeyCode.TAB, KeyCode.ENTER);
    HeadlessFx.waitUntil("5", () -> day().equals(LocalDate.of(2026, 12, 5)));
  }

  @Test
  void aDateIsGoneToFromTheAgendaToo() {
    openWithFiles();
    run(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil("agenda", workbench::isComplete);
    run(CommandId.GO_TO_DATE);
    MonthPopover asked = popover();
    type(asked, "2027-03-15");
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "day", () -> workbench.calendar().date().equals(LocalDate.of(2027, 3, 15)));
    assertFalse(fx(() -> page().getScene() != null), "it is still the agenda");
  }

  // --- Screen readers, and what is to be looked at ---------------------------

  @Test
  void thePopoversHaveTheirNamesTheirKeysAndTheirContrast() {
    openWithFiles();
    AccessibilityAudit audit = new AccessibilityAudit();
    run(CommandId.SHOW_SMALL_MONTH);
    audit("small month", audit, popover());
    HeadlessFx.type(KeyCode.ESCAPE);
    run(CommandId.GO_TO_DATE);
    MonthPopover asked = popover();
    type(asked, "fri");
    audit("go to date", audit, asked);
    type(asked, "smarch");
    audit("go to date, wrong", audit, asked);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.run(() -> page().days().requestFocus());
    HeadlessFx.type(KeyCode.LEFT);
    awaitPage();
    audit("the marks of the week", audit, fx(() -> scene.lookup(".week-row")));
    AccessibilityBaseline.check("journal-week", audit);
  }

  private void audit(String name, AccessibilityAudit audit, Node part) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames(name, part);
      audit.readSizes(name, part);
    });
    audit.measure(name, scene, () -> part);
    audit.walk(name, scene, () -> part);
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "760, FRENCH", "640, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    writeNotes();
    open("[notes.daily]\ndirectory = \"days\"\n", width);
    String name = "journal-week-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
    Snapshots.save(name + "-today", scene);
    HeadlessFx.click(scene, () -> cell(1));
    HeadlessFx.waitUntil("1", () -> day().equals(TODAY.minusDays(1)));
    awaitPage();
    Snapshots.save(name + "-marks", scene);
    HeadlessFx.click(scene, () -> page().monthButton());
    popover();
    Snapshots.save(name + "-month", scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    run(CommandId.GO_TO_DATE);
    MonthPopover asked = popover();
    type(asked, language == Language.FRENCH ? "ven" : "fri");
    Snapshots.save(name + "-date", scene);
    type(asked, "smarch");
    Snapshots.save(name + "-date-wrong", scene);
    assertTrue(fx(() -> page().monthButton() instanceof ButtonBase));
  }
}
