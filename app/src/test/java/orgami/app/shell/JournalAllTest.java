package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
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
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.DayStream;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PageRequest;
import orgami.app.journal.SearchKind;
import orgami.app.model.Filter;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Measures;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

/** The level All of the Journal, and the search among its notes (plan/UI.md §3, Journal). */
@ExtendWith(HeadlessFx.class)
class JournalAllTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 3);
  private static final String FILES = "[notes.daily]\ndirectory = \"days\"\n";
  private static final String TREE =
      "[notes.daily]\nmode = \"datetree\"\ndatetree_file = \"journal.org\"\n";

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * DONE Review of the drawings
      CLOSED: [2027-02-02 Tue 09:40] SCHEDULED: <2027-02-02 Tue 09:00>
      :LOGBOOK:
      CLOCK: [2027-02-02 Tue 09:00]--[2027-02-02 Tue 09:40] =>  0:40
      :END:
      * TODO Call the lantern maker
      SCHEDULED: <2027-02-02 Tue 14:00>
      * TODO Paint the lantern
      SCHEDULED: <2027-02-03 Wed>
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
    files.clock = new SettableClock("2027-02-03T11:26:00", ZoneOffset.UTC);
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

  /** Notes of a dozen days over three months, today with one if it is wanted. */
  private void writeNotes(boolean today) {
    note("2026-12-18", "Snow on the hill, and *nobody* on the road.\n");
    note("2026-12-24", "The lamp in the window. See [[file:../house.org][the house]].\n");
    note("2027-01-04", "Back at the bench.\n* The vice\nIt wants oil.\n** Parts\n- [ ] A spring\n");
    note("2027-01-15", "A long letter to write.\n\n" + "The words come slowly. ".repeat(30) + "\n");
    note("2027-01-28", "The ice holds.\n- [X] Skates\n- [ ] Thermos\n");
    note(
        "2027-02-01",
        "Rain all morning.\n* The boat\n- [ ] Sand the hull\n- [X] Buy varnish\n"
            + "* Reading\nA chapter on knots, with a drawing of each.\n");
    note("2027-02-02", "The lantern maker has an old zinc one.\n- [ ] Ask for the price\n");
    if (today) {
      note("2027-02-03", "Frost on the lawn again.\n- [ ] Fetch the lantern\n");
    }
  }

  private void note(String day, String text) {
    files.write("days/" + day + ".org", "#+title: " + day + "\n" + text);
  }

  private static String tree() {
    return """
    * 2027
    ** 2027-01 January
    *** 2027-01-28 Thursday
    The ice holds.
    ** 2027-02 February
    *** 2027-02-01 Monday
    Rain all morning.
    **** The boat
    - [ ] Sand the hull
    *** 2027-02-02 Tuesday
    The lantern maker has an old zinc one.
    *** 2027-02-03 Wednesday
    Frost on the lawn again.
    * Shelf
    A lantern that is in no day.
    """;
  }

  private void open(String notes, double width, WindowState state) {
    files.preferences(
        notes
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
    session = files.session(Optional.empty());
    show(width, state);
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void show(double width, WindowState state) {
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, 700);
    scene = fx(() -> window.stage().getScene());
  }

  private void openAll(String notes) {
    open(notes, 1000, WindowState.DEFAULT);
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private DayStream stream() {
    return page().stream();
  }

  private void awaitPage() {
    for (int i = 0; i < 3; i++) {
      HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private List<LocalDate> dates() {
    return fx(() -> stream().datesProperty().get());
  }

  private Optional<LocalDate> inSight() {
    return fx(() -> stream().dayProperty().get());
  }

  private static Stream<Node> all(Node node) {
    return EntryWindow.all(node);
  }

  private static Node words(Node in, String text) {
    return all(in)
        .filter(node -> node instanceof Text words && words.getText().contains(text))
        .findFirst()
        .orElseThrow();
  }

  private boolean says(Node in, String text) {
    return fx(() ->
        all(in).anyMatch(node -> node instanceof Text words && words.getText().contains(text)));
  }

  /** The date of a day that has its node. */
  private Node head(LocalDate day) {
    String name =
        day.getDayOfMonth() + day.format(DateTimeFormatter.ofPattern(" MMMM yyyy", Locale.ENGLISH));
    return stream().lookupAll(".stream-day").stream()
        .filter(node -> node.getAccessibleText().contains(" " + name))
        .findFirst()
        .orElseThrow();
  }

  private double top(LocalDate day) {
    return fx(
        () -> stream().sceneToLocal(head(day).localToScene(head(day).getLayoutBounds())).getMinY());
  }

  private Node box(Node in, String name) {
    return all(in)
        .filter(node -> node.getStyleClass().contains("page-box"))
        .filter(node -> node.getAccessibleText() != null && node.getAccessibleText().contains(name))
        .findFirst()
        .orElseThrow();
  }

  private void scrollTo(LocalDate day) {
    HeadlessFx.run(() -> stream().scrollTo(day));
    awaitPage();
  }

  // --- The days ----------------------------------------------------------------

  @Test
  void everyDayWithANoteIsShownWithItsDateItsCountAndItsNote() {
    writeNotes(true);
    openAll(FILES);
    assertEquals(8, dates().size());
    assertEquals(TODAY, dates().getFirst());
    assertEquals(LocalDate.of(2026, 12, 18), dates().getLast());
    assertEquals(Optional.of(TODAY), inSight());
    assertTrue(says(stream(), "Frost on the lawn again."));
    assertTrue(says(stream(), "The lantern maker has an old zinc one."));
    String yesterday = fx(() -> head(TODAY.minusDays(1)).getAccessibleText());
    assertTrue(yesterday.contains("Tuesday 2 February 2027"), yesterday);
    assertTrue(yesterday.endsWith("1 of 2 done, 40 minutes clocked"), yesterday);
    assertEquals(8, fx(() -> stream().queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT)));
  }

  @Test
  void theOldestDayComesFirstIfThePreferencesWantIt() {
    writeNotes(false);
    openAll(FILES + "[ui.journal]\nstream_order = \"oldest-first\"\n");
    assertEquals(LocalDate.of(2026, 12, 18), dates().getFirst());
    assertEquals(TODAY, dates().getLast());
    assertEquals(Optional.of(TODAY), inSight());
    assertTrue(says(stream(), messages.text("journal.days.nothing")));
  }

  @Test
  void todayIsThereWithoutANoteAndLeadsToItsPageWithoutWriting() {
    writeNotes(false);
    openAll(FILES);
    Map<Path, String> before = files.disk();
    assertEquals(TODAY, dates().getFirst());
    HeadlessFx.click(scene, () -> stream().lookup(".stream-line"));
    awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals(TODAY, fx(() -> page().day().orElseThrow().day()));
    assertEquals(before, files.disk());
  }

  @Test
  void theDaysOfADateTreeAreShown() {
    files.write("journal.org", tree());
    openAll(TREE);
    assertEquals(4, dates().size());
    assertTrue(says(stream(), "The ice holds."));
    assertTrue(says(stream(), "Rain all morning."));
    assertFalse(says(stream(), "in no day"));
    HeadlessFx.click(scene, () -> words(stream(), "zinc one"));
    awaitWriting();
    assertEquals(TODAY.minusDays(1), fx(() -> page().day().orElseThrow().day()));
    assertTrue(caretText().startsWith("lantern maker") || caretLine().contains("lantern maker"));
  }

  /** Bounded, as under the note of a week: the days that are given, with a note or without. */
  @ParameterizedTest
  @ValueSource(strings = {"newest-first", "oldest-first"})
  void theDaysOfAPeriodAreShownOnTheirOwn(String order) {
    writeNotes(true);
    open(FILES + "[ui.journal]\nstream_order = \"" + order + "\"\n", 1000, WindowState.DEFAULT);
    List<String> asked = new ArrayList<>();
    DayStream week =
        fx(() ->
            new DayStream(
                TestWorkspace.background(),
                messages,
                () -> TODAY.atTime(11, 26),
                new DayStream.Owner() {
                  @Override
                  public void open(LocalDate day) {
                    asked.add("open " + day);
                  }

                  @Override
                  public void request(LocalDate day, Path file, PageRequest request) {
                    asked.add(request.getClass().getSimpleName() + " " + day);
                  }
                }));
    List<LocalDate> days = TODAY.minusDays(2).datesUntil(TODAY.plusDays(5)).toList();
    Scene own = Snapshots.show(fx(() -> new StackPane(week)), 600, 900);
    HeadlessFx.run(() -> week.show(session.stateProperty().get(), Filter.NONE, days));
    HeadlessFx.waitUntil("week", week::isReady);
    HeadlessFx.awaitLayout(own);
    HeadlessFx.waitUntil("notes", week::isReady);
    HeadlessFx.awaitLayout(own);
    assertEquals(
        order.equals("newest-first") ? days.reversed() : days,
        fx(() -> week.datesProperty().get()));
    assertEquals(7, fx(() -> week.lookupAll(".stream-day").size()));
    assertEquals(4, fx(() -> week.lookupAll(".stream-line").size()));
    HeadlessFx.click(own, () -> words(week, "Frost on the lawn"));
    assertEquals(List.of("Edit " + TODAY), asked);
  }

  // --- What is done in the row ---------------------------------------------------

  @Test
  void aBoxCheckedInTheRowWritesTheBytesThatItWritesInTheDay() {
    writeNotes(true);
    openAll(FILES);
    Path yesterday = files.root().resolve("days/2027-02-02.org");
    byte[] before = NoteWindow.bytes(yesterday);
    HeadlessFx.click(scene, () -> box(stream(), "Ask for the price"));
    HeadlessFx.waitUntil("written", () -> files.read(yesterday).contains("- [X] Ask"));
    byte[] inRow = NoteWindow.bytes(yesterday);
    awaitKnown(yesterday, "- [X] Ask");
    assertEquals(JournalLevel.ALL, fx(() -> page().level()));

    files.write(yesterday, before);
    session.refresh();
    awaitKnown(yesterday, "- [ ] Ask");
    awaitPage();
    HeadlessFx.click(scene, () -> head(TODAY.minusDays(1)).lookup(".stream-day-date"));
    awaitPage();
    HeadlessFx.waitUntil("note", () -> says(page().pane(), "zinc one"));
    HeadlessFx.click(scene, () -> box(page().pane(), "Ask for the price"));
    HeadlessFx.waitUntil("written", () -> files.read(yesterday).contains("- [X] Ask"));
    assertArrayEquals(NoteWindow.bytes(yesterday), inRow);
  }

  /** Waits until the application has read a text again. */
  private void awaitKnown(Path file, String text) {
    TestWorkspace.await(
        session,
        state ->
            state
                .content()
                .outline(file)
                .orElseThrow()
                .file()
                .document()
                .source()
                .text()
                .contains(text));
  }

  private void awaitWriting() {
    HeadlessFx.waitUntil("editor", () -> workbench.notes().isOpen() && workbench.isComplete());
    HeadlessFx.awaitLayout(scene);
  }

  /** What follows the caret in the file. */
  private String caretText() {
    return fx(() -> {
      Path file = workbench.notes().file().orElseThrow();
      return files.read(file).substring(workbench.notes().editor().caretInFile());
    });
  }

  private String caretLine() {
    return fx(() -> {
      String text = files.read(workbench.notes().file().orElseThrow());
      int caret = workbench.notes().editor().caretInFile();
      return text.substring(text.lastIndexOf('\n', caret - 1) + 1, text.indexOf('\n', caret));
    });
  }

  @Test
  void aClickInATextLandsThereInTheWrittenNoteAndThePlaceIsKept() {
    writeNotes(true);
    openAll(FILES);
    LocalDate day = LocalDate.of(2027, 1, 28);
    scrollTo(day);
    HeadlessFx.run(() -> stream().requestFocus());
    HeadlessFx.type(KeyCode.DOWN);
    awaitPage();
    double before = top(LocalDate.of(2027, 1, 15));
    HeadlessFx.click(scene, () -> words(stream(), "The ice holds."));
    awaitWriting();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals(day, fx(() -> page().day().orElseThrow().day()));
    assertEquals("The ice holds.", caretLine());
    assertFalse(caretText().startsWith("The ice"), "in the middle of the text");

    run(CommandId.PLACE_BACK);
    awaitPage();
    assertEquals(JournalLevel.ALL, fx(() -> page().level()));
    assertEquals(before, top(LocalDate.of(2027, 1, 15)));
    run(CommandId.PLACE_FORWARD);
    awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals(day, fx(() -> page().day().orElseThrow().day()));
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
    assertEquals(before, top(LocalDate.of(2027, 1, 15)));

    // The tab of the Journal keeps the level too.
    run(CommandId.SHOW_AGENDA);
    run(CommandId.SHOW_JOURNAL);
    awaitPage();
    assertEquals(before, top(LocalDate.of(2027, 1, 15)));
  }

  private boolean isEnabled(CommandId id) {
    return fx(() -> !window.commands().get(id).disabled().get());
  }

  private void assertAt(JournalLevel level, LocalDate day) {
    awaitPage();
    assertEquals(level, fx(() -> page().level()));
    assertEquals(
        day,
        level == JournalLevel.ALL
            ? inSight().orElseThrow()
            : fx(() -> page().day().orElseThrow().day()));
  }

  @Test
  void backAndForwardGoThroughTheLevels() {
    writeNotes(true);
    open(FILES, 1000, WindowState.DEFAULT);
    assertFalse(isEnabled(CommandId.PLACE_BACK));
    run(CommandId.SHOW_JOURNAL_ALL);
    assertAt(JournalLevel.ALL, TODAY);
    // To scroll is no step, and the place goes along.
    HeadlessFx.type(KeyCode.END);
    awaitPage();
    LocalDate scrolled = inSight().orElseThrow();
    assertTrue(scrolled.isBefore(TODAY));
    // To go to a day is one.
    LocalDate asked = LocalDate.of(2027, 2, 1);
    HeadlessFx.run(() -> page().scrollTo(asked));
    assertAt(JournalLevel.ALL, asked);
    HeadlessFx.click(scene, () -> head(asked).lookup(".stream-day-date"));
    assertAt(JournalLevel.DAY, asked);
    assertFalse(isEnabled(CommandId.PLACE_FORWARD));

    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.ALL, asked);
    assertTrue(fx(() -> stream().isFocused()), "the keyboard is in what is shown");
    // Another state of the files is no place.
    note("2027-01-20", "One more day.\n");
    session.refresh();
    HeadlessFx.waitUntil("another day", () -> stream().datesProperty().get().size() == 9);
    awaitPage();
    assertTrue(isEnabled(CommandId.PLACE_FORWARD));
    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.ALL, scrolled);
    run(CommandId.PLACE_BACK);
    assertAt(JournalLevel.DAY, TODAY);
    assertFalse(isEnabled(CommandId.PLACE_BACK));
    assertEquals("day", fx(() -> window.state()).journal().level());

    run(CommandId.PLACE_FORWARD);
    assertAt(JournalLevel.ALL, scrolled);
    run(CommandId.PLACE_FORWARD);
    assertAt(JournalLevel.ALL, asked);
    run(CommandId.PLACE_FORWARD);
    assertAt(JournalLevel.DAY, asked);
    assertFalse(isEnabled(CommandId.PLACE_FORWARD));
  }

  @Test
  void theDateAndThePencilLeadToTheDay() {
    writeNotes(true);
    openAll(FILES);
    HeadlessFx.click(scene, () -> head(TODAY.minusDays(1)).lookup(".stream-day-date"));
    awaitPage();
    assertEquals(TODAY.minusDays(1), fx(() -> page().day().orElseThrow().day()));
    assertTrue(fx(() -> workbench.notes().file().isEmpty()), "it is only read");
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
    HeadlessFx.click(scene, () -> head(TODAY.minusDays(1)).lookup(".page-pencil"));
    awaitWriting();
    assertEquals("- [ ] Ask for the price", caretLine());
    assertTrue(caretText().isBlank());
  }

  // --- The keyboard and the months -----------------------------------------------

  private String focused() {
    return fx(() ->
        stream().queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM) instanceof Node node
            ? node.getAccessibleText()
            : "");
  }

  @Test
  void theDaysAreWalkedWithTheKeyboard() {
    writeNotes(true);
    openAll(FILES);
    HeadlessFx.run(() -> stream().requestFocus());
    assertTrue(focused().contains("Wednesday 3 February 2027"), focused());
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(focused().contains("Fetch the lantern"), focused());
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(focused().contains("Tuesday 2 February 2027"), focused());
    HeadlessFx.type(KeyCode.END);
    awaitPage();
    assertTrue(says(stream(), "Snow on the hill"));
    HeadlessFx.type(KeyCode.HOME);
    awaitPage();
    assertEquals(0, top(TODAY));
    for (int i = 0; i < 3 && !focused().contains("Tuesday 2"); i++) {
      HeadlessFx.type(KeyCode.TAB);
    }
    HeadlessFx.type(KeyCode.ENTER);
    awaitWriting();
    assertEquals(TODAY.minusDays(1), fx(() -> page().day().orElseThrow().day()));
  }

  private List<String> months() {
    return fx(() -> page().lookupAll(".week-day").stream().map(Node::getAccessibleText).toList());
  }

  @Test
  void theRowHasTheMonthsWithNotes() {
    writeNotes(true);
    openAll(FILES);
    assertEquals(3, months().size(), months().toString());
    assertTrue(months().getFirst().contains("December 2026"), months().toString());
    HeadlessFx.click(scene, () -> List.copyOf(page().lookupAll(".week-day")).getFirst());
    awaitPage();
    assertEquals(YearMonth.of(2026, 12), YearMonth.from(inSight().orElseThrow()));
    run(CommandId.GO_FORWARD);
    awaitPage();
    assertEquals(YearMonth.of(2027, 1), YearMonth.from(inSight().orElseThrow()));
    run(CommandId.GO_TODAY);
    awaitPage();
    assertEquals(Optional.of(TODAY), inSight());
    assertEquals(JournalLevel.ALL, fx(() -> page().level()));
  }

  private List<String> namesOfMonths() {
    return fx(() ->
        page().lookupAll(".week-day-name").stream()
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  /** Two months of the same name are told apart where the years have no room. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "ENGLISH | Feb ’25,Feb ’26,Oct ’26,Nov ’26,Dec ’26,Jan,Feb | February 2026",
        "FRENCH | Févr. 25,Févr. 26,Oct. 26,Nov. 26,Déc. 26,Janv.,Févr. | Février 2026",
      })
  void aMonthOfAnotherYearSaysItsYear(Language language, String names, String whole) {
    messages = Messages.load(language);
    for (String day :
        List.of(
            "2025-02-03",
            "2026-02-03",
            "2026-10-17",
            "2026-11-08",
            "2026-12-24",
            "2027-01-12",
            "2027-02-03")) {
      note(day, "A line.");
    }
    openAll(FILES);
    assertEquals(List.of(names.split(",")), namesOfMonths());
    assertEquals(whole, months().get(1));
    // The year of the month in sight is the one that goes without saying.
    scrollTo(LocalDate.of(2026, 10, 17));
    assertEquals(names.split(",")[1].replaceAll(" .*", ""), namesOfMonths().get(1));
    assertTrue(namesOfMonths().getLast().contains("27"), namesOfMonths().toString());
    HeadlessFx.run(() -> window.stage().setWidth(1400));
    awaitPage();
    assertEquals(whole, months().get(1));
    assertTrue(namesOfMonths().get(1).endsWith(" 2026"), namesOfMonths().toString());
  }

  @Test
  void theLevelIsChosenInTheRowAndSurvivesARestart() {
    writeNotes(true);
    open(FILES, 1000, WindowState.DEFAULT);
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    HeadlessFx.click(
        scene,
        () ->
            page().lookupAll(".toggle-button").stream()
                .filter(node -> node instanceof ToggleButton one && one.getText().equals("All"))
                .findFirst()
                .orElseThrow());
    awaitPage();
    assertEquals(JournalLevel.ALL, fx(() -> page().level()));
    WindowState left = fx(() -> window.state());
    assertEquals("all", left.journal().level());
    HeadlessFx.run(window.stage()::hide);
    HeadlessFx.run(() -> window = null);

    show(1000, left);
    awaitPage();
    assertEquals(JournalLevel.ALL, fx(() -> page().level()));
    assertTrue(says(stream(), "Frost on the lawn again."));
    run(CommandId.SHOW_JOURNAL_DAY);
    awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals("day", fx(() -> window.state()).journal().level());
  }

  /** The place stays with what is in sight when a day above gets another height. */
  @Test
  void aChangeAboveDoesNotMoveWhatIsInSight() {
    writeNotes(true);
    openAll(FILES);
    LocalDate day = LocalDate.of(2027, 1, 15);
    scrollTo(day);
    double before = top(day);
    note("2027-02-02", "A longer text.\n\n".repeat(40));
    note("2027-01-30", "One more day.\n");
    session.refresh();
    HeadlessFx.waitUntil("another day", () -> stream().datesProperty().get().size() == 9);
    awaitPage();
    assertEquals(before, top(day));
  }

  // --- Many days -------------------------------------------------------------------

  @Test
  void twoThousandDaysScrollWithTheNodesOfThoseInSight() {
    int count = 2_000;
    for (int i = 0; i < count; i++) {
      LocalDate day = TODAY.minusDays(i);
      note(
          day.toString(),
          "The day number "
              + i
              + " began with *rain*, and went on with a walk by the lake. "
              + "Some words more. ".repeat(i * 7 % 23)
              + "\n* Work\n- [ ] A box\n- [X] Another one\n** Later\nA line of text.\n");
    }
    openAll(FILES);
    assertEquals(count, dates().size());
    int[] most = new int[2];
    Runnable alive =
        () -> {
          most[0] = Math.max(most[0], (int) all(stream()).count());
          most[1] = Math.max(most[1], stream().lookupAll(".stream-day").size());
        };
    ScrollBar bar = fx(() -> (ScrollBar) stream().lookup(".scroll-bar"));
    PulseRecorder.Work wheel =
        PulseRecorder.record(
            scene,
            60,
            300,
            _ -> {
              bar.setValue(bar.getValue() + 47);
              alive.run();
            });
    PulseRecorder.Work jumps =
        PulseRecorder.record(
            scene,
            30,
            200,
            pulse -> {
              bar.setValue(bar.getMax() * ((pulse * 37) % 331) / 331);
              alive.run();
            });
    awaitPage();
    HeadlessFx.run(alive);
    Measures measures = new Measures("journal-days-scrolling");
    measures.add("days", count);
    measures.add("nodes at most", most[0]);
    measures.add("dates at most", most[1]);
    measures.add("47 px per pulse", wheel);
    measures.add("anywhere per pulse", jumps);
    measures.write();
    assertTrue(wheel.percentile(0.95) < 16, "47 px per pulse: " + wheel);
    assertTrue(jumps.percentile(0.95) < 16, "anywhere per pulse: " + jumps);
    assertTrue(most[1] >= 2 && most[1] <= 12, most[1] + " dates");
    assertTrue(most[0] <= 800, most[0] + " nodes");
  }

  // --- The search --------------------------------------------------------------------

  private List<String> search(String text) {
    run(CommandId.SEARCH_JOURNAL);
    assertEquals(SearchKind.JOURNAL, fx(() -> workbench.foundPage().kindProperty().get()));
    HeadlessFx.run(() -> {
      workbench.foundPage().field().setText(text);
      workbench.foundPage().field().end();
    });
    HeadlessFx.waitUntil("results", workbench.foundPage()::isReady);
    HeadlessFx.awaitLayout(scene);
    return titles();
  }

  private List<String> titles() {
    return fx(() ->
        workbench.foundPage().list().getItems().stream()
            .map(row ->
                row.entry()
                    .map(EntryInfo::title)
                    .orElseGet(() -> row.file().file().path().getFileName().toString()))
            .toList());
  }

  /** That of the preview, once it has a text. */
  private void clickPencil(String text) {
    HeadlessFx.waitUntil("preview", () -> says(workbench.foundPage().node(), text));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        scene, () -> workbench.foundPage().node().lookup(".found-preview .page-pencil"));
  }

  private void openFirst() {
    HeadlessFx.run(() -> workbench.foundPage().field().requestFocus());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
  }

  @Test
  void theSearchOfTheJournalFindsTheNotesOfDaysAndPeriodsOnly() {
    writeNotes(true);
    files.write("notes/lantern.org", "#+title: The lantern\nA page of the Wiki.\n");
    files.write("weeks/2027-W05.org", "#+title: Week 5\nThe week of the lantern.\n");
    String notes =
        "[notes]\nroots = [\"notes\"]\n"
            + FILES
            + "[notes.weekly]\nmode = \"file\"\ndirectory = \"weeks\"\n"
            + "file_name = \"{xxxx}-W{ww}.org\"\n";
    open(notes, 1000, WindowState.DEFAULT);
    assertEquals(
        List.of("2027-02-02.org", "2027-02-03.org", "2027-W05.org"),
        search("lantern").stream().sorted().toList());
    run(CommandId.SEARCH_NOTES);
    assertEquals(List.of("lantern.org"), titles().stream().filter("lantern.org"::equals).toList());

    // From the journal to the page of its day, whatever the level was.
    run(CommandId.SHOW_JOURNAL_ALL);
    assertEquals(List.of("2027-02-02.org"), search("zinc"));
    openFirst();
    awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals(TODAY.minusDays(1), fx(() -> page().day().orElseThrow().day()));
  }

  /** The days in the order in which they are read, then the periods, each note before its parts. */
  @ParameterizedTest
  @CsvSource({"'', false", "newest-first, false", "oldest-first, true"})
  void theNotesThatAreFoundAreInTheOrderOfTheDays(String order, boolean oldest) {
    note("2027-01-29", "The heron came.");
    note("2027-02-03", "No heron.\n* Pond\nThe heron again.");
    note("2026-12-24", "A heron on the ice.");
    files.write("weeks/2026-W52.org", "#+title: Week 52\nThe week of the heron.\n");
    files.write("weeks/2027-W05.org", "#+title: Week 5\nThe heron.\n");
    files.write("months/2027-01.org", "#+title: January\nThe heron.\n");
    open(
        (order.isEmpty() ? "" : "[ui.journal]\nstream_order = \"" + order + "\"\n")
            + FILES
            + "[notes.weekly]\nmode = \"file\"\ndirectory = \"weeks\"\n"
            + "file_name = \"{xxxx}-W{ww}.org\"\n"
            + "[notes.monthly]\nmode = \"file\"\ndirectory = \"months\"\n",
        1000,
        WindowState.DEFAULT);
    List<String> files = search("heron").stream().filter(name -> name.endsWith(".org")).toList();
    assertEquals(
        oldest
            ? List.of(
                "2026-12-24.org",
                "2027-01-29.org",
                "2027-02-03.org",
                "2026-W52.org",
                "2027-W05.org",
                "2027-01.org")
            : List.of(
                "2027-02-03.org",
                "2027-01-29.org",
                "2026-12-24.org",
                "2027-W05.org",
                "2026-W52.org",
                "2027-01.org"),
        files);
  }

  /** Also where the weeks start on a day whose week has the note of the one before. */
  @ParameterizedTest
  @ValueSource(strings = {"monday", "thursday", "sunday"})
  void aPeriodThatIsFoundIsShownAtItsLevelAndBackReturns(String weekStart) {
    writeNotes(true);
    files.write(
        "weeks/2027-W03.org",
        "#+title: Week 3\nThe first words.\n\n"
            + "A long week.\n\n".repeat(80)
            + "* The quince\nIn blossom.\n");
    open(
        FILES
            + "[notes.weekly]\nmode = \"file\"\ndirectory = \"weeks\"\n"
            + "file_name = \"{xxxx}-W{ww}.org\"\n[agenda]\nweek_start = \""
            + weekStart
            + "\"\n",
        1000,
        WindowState.DEFAULT);
    assertEquals(List.of("The quince"), search("quince"));
    openFirst();
    awaitPage();
    assertEquals(JournalLevel.WEEK, fx(() -> page().level()));
    assertEquals(Optional.of(files.root().resolve("weeks/2027-W03.org")), fx(() -> page().file()));
    assertFalse(fx(() -> workbench.notes().isOpen()), "it is read, not written");
    HeadlessFx.waitUntil("at its place", () -> says(page().pane(), "The quince"));
    run(CommandId.PLACE_BACK);
    awaitPage();
    assertEquals(JournalLevel.DAY, fx(() -> page().level()));
    assertEquals(TODAY, fx(() -> page().day().orElseThrow().day()));
  }

  /** At the level of the period, wherever its notes are. */
  @ParameterizedTest
  @ValueSource(strings = {"weeks", "notes/weeks"})
  void thePencilOfAPeriodThatIsFoundWritesInItsNote(String folder) {
    Path week =
        files.write(
            folder + "/2027-W05.org", "#+title: Week 5\nThe week of the lantern.\n\nThe end.\n");
    open(
        "[notes]\nroots = [\"notes\"]\n"
            + FILES
            + "[notes.weekly]\nmode = \"file\"\ndirectory = \""
            + folder
            + "\"\nfile_name = \"{xxxx}-W{ww}.org\"\n",
        1000,
        WindowState.DEFAULT);
    assertEquals(List.of("2027-W05.org"), search("lantern"));
    clickPencil("The week of the");
    HeadlessFx.waitUntil("editor", () -> workbench.notes().isOpen());
    HeadlessFx.awaitLayout(scene);
    assertEquals(Optional.of(week), fx(() -> workbench.notes().file()));
    assertEquals(JournalLevel.WEEK, fx(() -> page().level()));
    assertTrue(fx(() -> page().pane().isEditor()));
    assertTrue(caretText().isBlank());
  }

  /** Of a date tree, only what was found is opened. */
  @Test
  void thePencilOfAPeriodInADateTreeWritesThere() {
    files.write(
        "journal.org",
        "* 2027\n** 2027-W05\nThe week of the lantern.\n*** 2027-02-02 Tuesday\nRain.\n");
    open(
        TREE + "[notes.weekly]\nmode = \"datetree\"\ndatetree_file = \"journal.org\"\n",
        1000,
        WindowState.DEFAULT);
    assertEquals(List.of("2027-W05"), search("lantern"));
    clickPencil("The week of the");
    HeadlessFx.waitUntil("editor", () -> workbench.notes().isOpen());
    HeadlessFx.awaitLayout(scene);
    assertEquals(JournalLevel.WEEK, fx(() -> page().level()));
    assertTrue(caretText().isBlank());
    assertFalse(fx(() -> workbench.notes().editor().text()).contains("* 2027\n"));
  }

  @Test
  void theSearchOfTheJournalFindsWhatIsInTheDaysOfADateTree() {
    files.write(
        "journal.org",
        tree()
                .replace(
                    "**** The boat", "A long day.\n\n".repeat(80) + "**** The lantern of the boat")
            + "** Lantern oil\n");
    files.write("notes/lantern.org", "#+title: The lantern\nA page of the Wiki.\n");
    open("[notes]\nroots = [\"notes\"]\n" + TREE, 1000, WindowState.DEFAULT);
    List<String> found = search("lantern");
    assertEquals(
        List.of("2027-02-02 Tuesday", "The lantern of the boat"), found.stream().sorted().toList());
    HeadlessFx.run(() ->
        workbench
            .foundPage()
            .list()
            .getSelectionModel()
            .select(found.indexOf("The lantern of the boat")));
    openFirst();
    awaitPage();
    assertEquals(TODAY.minusDays(2), fx(() -> page().day().orElseThrow().day()));
    // Far down, and in sight: the rows out of sight have no nodes.
    HeadlessFx.waitUntil("at its place", () -> says(page().pane(), "The lantern of the boat"));
  }

  /** A tree in an area that is no agenda is searched, and each result is listed once. */
  @Test
  void theDateTreeOfAnAreaWithoutAgendaIsSearched() {
    files.write("private/journal.org", tree().replace("**** The boat", "**** The lantern"));
    open(
        "[notes.daily]\nmode = \"datetree\"\ndatetree_file = \"private/journal.org\"\n"
            + "[[workspace.area]]\nname = \"Private\"\npaths = [\"private/**\"]\nagenda = false\n",
        1000,
        WindowState.DEFAULT);
    assertEquals(
        List.of("2027-02-02 Tuesday", "The lantern"), search("lantern").stream().sorted().toList());
  }

  // --- Screen readers, and what is to be looked at ---------------------------------------

  @Test
  void theDaysHaveTheirNamesTheirKeysAndTheirContrast() {
    writeNotes(true);
    openAll(FILES);
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> {
      audit.readNames("all days", page());
      audit.readSizes("all days", page());
    });
    audit.measure("all days", scene, this::page);
    audit.walk("all days", scene, this::page);
    AccessibilityBaseline.check("journal-all", audit);
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
    writeNotes(true);
    open(FILES, width, WindowState.DEFAULT);
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
    Snapshots.save("journal-all-days" + end, scene);
    search("lantern");
    Snapshots.save("journal-all-search" + end, scene);
    assertFalse(titles().isEmpty());
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void imagesWithoutANoteOfToday(int width, Language language) {
    messages = Messages.load(language);
    writeNotes(false);
    open(FILES, width, WindowState.DEFAULT);
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
    Snapshots.save(
        "journal-all-no-today-" + width + "-" + language.name().toLowerCase(Locale.ROOT), scene);
    assertEquals(TODAY, dates().getFirst());
  }

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void imagesOfADateTree(int width, Language language) {
    messages = Messages.load(language);
    files.write("journal.org", tree());
    open(TREE, width, WindowState.DEFAULT);
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
    Snapshots.save(
        "journal-all-tree-" + width + "-" + language.name().toLowerCase(Locale.ROOT), scene);
    assertEquals(4, dates().size());
  }
}
