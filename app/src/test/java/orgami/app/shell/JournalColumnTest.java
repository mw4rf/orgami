package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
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
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PageSubject;
import orgami.app.model.Filter;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/** The column of the day in the Journal, by parts (plan/UI.md §3). */
@ExtendWith(HeadlessFx.class)
class JournalColumnTest {
  private static final LocalDate TODAY = JournalDays.TODAY;
  private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current");
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private SettableClock clock;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    files.clock = clock;
    JournalDays.write(files);
  }

  @AfterEach
  void close() {
    hide();
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void hide() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
      window = null;
    }
  }

  private void open(double width, WindowState state) {
    files.preferences(JournalDays.preferences(files, "") + EntryWindow.ALL);
    session = files.session(Optional.empty());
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
      page().setEarlier(JournalDays::earlier);
    });
    // Narrower than a window may be, as the page is beside the other panes.
    HeadlessFx.run(() -> window.stage().setMinWidth(0));
    HeadlessFx.show(window.stage(), width, 940);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void open() {
    open(1000, WindowState.DEFAULT);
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

  private Stream<Node> column(String style) {
    return page().lookupAll(style).stream().filter(EntryWindow::isInSight);
  }

  private static String title(Node line) {
    return ((Text) line.lookup(".journal-row-title")).getText();
  }

  private Node line(String title) {
    return column(".journal-row")
        .filter(node -> title(node).startsWith(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no line " + title));
  }

  private Node head(String name) {
    return column(".day-part-head")
        .filter(node -> ((Label) node.lookup(".day-column-title")).getText().equals(name))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no part " + name));
  }

  private boolean isOpen(String name) {
    return fx(() -> head(name).getAccessibleText()).endsWith(", open");
  }

  /** The names of the parts that are open. */
  private List<String> openParts() {
    return fx(() ->
        column(".day-part-head")
            .map(node -> ((Label) node.lookup(".day-column-title")).getText())
            .filter(name -> head(name).getAccessibleText().endsWith(", open"))
            .toList());
  }

  /** What has the keyboard in the column: the title of a line, or the name of a part. */
  private String current() {
    return fx(() ->
        Stream.concat(
                column(".journal-row")
                    .filter(node -> node.getPseudoClassStates().contains(SELECTED))
                    .map(JournalColumnTest::title),
                column(".day-part-head")
                    .filter(node -> node.getPseudoClassStates().contains(CURRENT))
                    .map(node -> "# " + ((Label) node.lookup(".day-column-title")).getText()))
            .reduce((a, b) -> a + " + " + b)
            .orElse(""));
  }

  /** Folds a part or unfolds it with the keys, as it may be under the edge. */
  private void fold(String name) {
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.HOME, KeyCode.LEFT);
    for (int i = 0; i < 12 && !current().equals("# " + name); i++) {
      type(KeyCode.DOWN);
    }
    assertEquals("# " + name, current());
    type(KeyCode.SPACE);
  }

  private String shown() {
    return fx(() ->
        page()
            .pane()
            .shownProperty()
            .get()
            .map(subject ->
                switch (subject) {
                  case PageSubject.OfEntry(EntryInfo entry) -> entry.title();
                  case PageSubject.OfFile(Path path) -> path.getFileName().toString();
                })
            .orElse(""));
  }

  // --- The parts -------------------------------------------------------------

  @Test
  void theHeadSaysTheDayAndEachPartItsNameAndItsCount() {
    open();
    assertEquals(
        List.of(
            "Schedule",
            "To do",
            "Late",
            "Deadlines ahead",
            "Under way",
            "Earlier notes",
            "Habits",
            "Done",
            "Bench"),
        fx(() -> column(".day-column-title").map(node -> ((Label) node).getText()).toList()));
    assertEquals("Late, 2 lines, open", fx(() -> head("Late").getAccessibleText()));
    assertFalse(isOpen("Done"), "what is done stays out of the way");
    Label summary = fx(() -> (Label) page().lookup(".day-column-summary"));
    assertEquals("1 of 8 done · 50 min clocked", fx(summary::getText));
    assertEquals("1 of 8 done, 50 minutes clocked", fx(summary::getAccessibleText));
    assertEquals(
        "Candlemas · Birthday of Zelda (34)",
        fx(() -> ((Label) page().lookup(".journal-dates")).getText()));
  }

  /** The clock that runs is said by the line, at each minute. */
  @Test
  void theClockThatRunsGoesOnWithTheMinutes() {
    open();
    String report = "Write the report";
    assertEquals("1 h 21", running(report));
    clock.set("2027-02-03T11:27:00");
    HeadlessFx.run(() -> page().showNow());
    assertEquals("1 h 22", running(report));
    assertTrue(
        fx(() -> line(report).getAccessibleText()).contains("Clock running for 1 hour 22 minutes"));
    assertTrue(fx(() -> line("Remind").getAccessibleText()).contains("Scheduled 3 days ago"));
  }

  private String running(String title) {
    return fx(() -> ((Label) line(title).lookup(".journal-row-running")).getText());
  }

  @Test
  void aFoldIsKeptFromOneStartToTheNext() throws Exception {
    open();
    HeadlessFx.click(scene, () -> head("Late"));
    fold("Done");
    awaitPage();
    assertFalse(isOpen("Late"));
    assertTrue(isOpen("Done"));
    assertEquals("Late, 2 lines, folded", fx(() -> head("Late").getAccessibleText()));

    Path data = Files.createDirectory(directory.resolve("kept"));
    WindowState kept = fx(() -> window.state());
    try (StateFile file = new StateFile(data)) {
      file.save(kept);
    }
    WindowState read;
    try (StateFile file = new StateFile(data)) {
      read = file.read();
    }
    assertEquals(Set.of("late", "done"), read.journal().parts());
    hide();
    open(1000, read);
    assertFalse(isOpen("Late"));
    assertTrue(isOpen("Done"));

    // A narrow window has its own folds, which change nothing of those.
    HeadlessFx.run(() -> window.stage().setWidth(560));
    HeadlessFx.awaitLayout(scene);
    awaitPage();
    assertEquals(List.of("Schedule", "To do"), openParts());
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.DOWN, KeyCode.LEFT, KeyCode.LEFT);
    assertEquals(List.of("To do"), openParts());
    assertEquals(Set.of("late", "done"), fx(() -> window.state()).journal().parts());
    HeadlessFx.run(() -> window.stage().setWidth(1000));
    HeadlessFx.awaitLayout(scene);
    awaitPage();
    assertTrue(isOpen("Schedule"));
    assertFalse(isOpen("Late"));
    assertTrue(isOpen("Done"));
  }

  /** On a past day what was done is what there is to see. */
  @Test
  void whatWasDoneIsOpenOnAPastDay() {
    files.write(
        "past.org", "* DONE Rake the leaves\nCLOSED: [2027-02-02 Tue 10:00]\nUnder the oak.\n");
    open();
    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.LEFT);
    awaitPage();
    assertTrue(isOpen("Done"));
    assertEquals("Rake the leaves", fx(() -> title(line("Rake"))));
  }

  // --- The keyboard ----------------------------------------------------------

  @Test
  void theKeysWalkTheLinesAcrossTheParts() {
    open();
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.DOWN);
    assertEquals("Review of the drawings", current());
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("Hand in the plans", current());
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    assertEquals(
        "Remind the notary", current().replaceFirst("Pay the insurance.*", "Remind the notary"));

    // To the head, where the part folds and the other heads are.
    type(KeyCode.LEFT);
    assertEquals("# Late", current());
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
    type(KeyCode.LEFT);
    assertFalse(isOpen("Late"));
    type(KeyCode.DOWN);
    assertEquals("# Deadlines ahead", current());
    type(KeyCode.UP, KeyCode.UP);
    assertEquals("# To do", current());
    type(KeyCode.RIGHT);
    assertTrue(Set.of("Compare the quotes of the painters", "Pay the glazier").contains(current()));

    // The lines of the folded part are passed over.
    type(KeyCode.DOWN, KeyCode.DOWN);
    assertTrue(
        Set.of("Send the statement of the account", "Order the wood").contains(current()),
        current());
    type(KeyCode.UP, KeyCode.UP, KeyCode.LEFT, KeyCode.DOWN, KeyCode.RIGHT);
    assertTrue(isOpen("Late"));
    assertEquals("# Late", current());
    type(KeyCode.SPACE);
    assertFalse(isOpen("Late"));
    type(KeyCode.ESCAPE);
    assertEquals("", current());
    type(KeyCode.END);
    assertEquals("Oil for the bench", current());
    // Letters do nothing.
    type(KeyCode.K);
    assertEquals("Oil for the bench", current());
  }

  @Test
  void aLineThatIsDoneLeavesTheKeyboardWhereItWas() {
    open();
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.HOME);
    for (int i = 0; i < 20 && !current().startsWith("Remind"); i++) {
      type(KeyCode.DOWN);
    }
    List<String> before = titles();
    int at = before.indexOf("Remind the notary");
    type(KeyCode.SPACE);
    HeadlessFx.waitUntil("done", () -> !titles().contains("Remind the notary"));
    awaitPage();
    type(KeyCode.DOWN);
    assertEquals(before.get(at + 1), current());
  }

  private List<String> titles() {
    return fx(() -> column(".journal-row").map(JournalColumnTest::title).toList());
  }

  @Test
  void theColumnIsWellSaid() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open();
    fold("Done");
    awaitPage();
    HeadlessFx.run(() -> {
      audit.readNames("column", scene.getRoot());
      audit.readSizes("column", scene.getRoot());
    });
    audit.measure("column", scene, scene::getRoot);
    audit.walk("column", scene, scene::getRoot);
    AccessibilityBaseline.check("journal-column", audit);
  }

  // --- Files and states ------------------------------------------------------

  @Test
  void theBoxesOfAFileThatCannotBeWrittenAreOutOfUse() {
    Path locked = files.write("locked.org", "* TODO Wind the clock\nSCHEDULED: <2027-02-03 Wed>\n");
    assertTrue(locked.toFile().setWritable(false));
    try {
      open();
      assertTrue(fx(() -> line("Wind the clock").lookup(".day-mark").isDisabled()));
      assertFalse(fx(() -> line("Compare").lookup(".day-mark").isDisabled()));
    } finally {
      assertTrue(locked.toFile().setWritable(true));
    }
  }

  /** Whoever asks for two days in a row gets the second one, and never sees the first. */
  @Test
  void aDayThatIsNotWantedAnyMoreIsDropped() {
    open();
    List<Optional<LocalDate>> seen = new ArrayList<>();
    HeadlessFx.run(() -> {
      page().dayProperty().addListener((_, _, day) -> seen.add(day.map(JournalDay::day)));
      var state = session.stateProperty().get();
      page().show(TODAY.plusDays(1), Filter.NONE, state, Optional.empty());
      page().show(TODAY.plusDays(2), Filter.NONE, state, Optional.empty());
      assertTrue(page().day().isEmpty(), "it is made in the background");
    });
    HeadlessFx.waitUntil("day", () -> page().isReady());
    assertEquals(List.of(Optional.empty(), Optional.of(TODAY.plusDays(2))), fx(() -> seen));
  }

  // --- What others put in the page --------------------------------------------

  @Test
  void anActionStaysAtTheHeadOfItsPart() {
    open();
    int[] pressed = {0};
    Button action = fx(() -> new Button("Try"));
    HeadlessFx.run(() -> {
      action.setOnAction(_ -> pressed[0]++);
      page().setPartAction(NamedPart.LATE, action);
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(scene, () -> action);
    assertEquals(1, pressed[0]);
    assertTrue(isOpen("Late"), "the action is no click on the head");
    files.write("more.org", "* TODO Post the letter\nSCHEDULED: <2027-02-01 Mon>\n");
    session.refresh();
    HeadlessFx.waitUntil("read again", () -> titles().contains("Post the letter"));
    assertSame(head("Late"), fx(() -> action.getParent().getParent().getParent()));
    HeadlessFx.run(() -> page().setPartAction(NamedPart.LATE, null));
    assertEquals(null, fx(action::getParent));
  }

  @Test
  void theOpenLineHasRoomForMoreAndTheNoteForAHead() {
    open();
    HeadlessFx.run(() ->
        page().setUnderLine(line -> Optional.of(new Label("Beneath " + line.entry().title()))));
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.HOME, KeyCode.DOWN);
    assertEquals(0, count("Beneath "), "a line that is only selected shows nothing more");
    type(KeyCode.RIGHT);
    assertEquals(1, count("Beneath "));
    assertEquals(
        1,
        fx(() ->
            line("Visit").lookupAll(".label").stream()
                .filter(node -> node instanceof Label one && one.getText().startsWith("Beneath "))
                .count()));
    Label top = fx(() -> new Label("Head of the note"));
    HeadlessFx.run(() -> page().setNoteHead(top));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> EntryWindow.isInSight(top)));
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("open", () -> shown().startsWith("Visit"));
    awaitPage();
    assertFalse(fx(() -> EntryWindow.isInSight(top)), "it is not the note");
    type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("note", () -> shown().equals("2027-02-03.org"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> EntryWindow.isInSight(top)));

    Label month = fx(() -> new Label("A month"));
    HeadlessFx.run(() -> page().showLevel(Optional.of(month)));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> EntryWindow.isInSight(month)));
    assertFalse(fx(() -> EntryWindow.isInSight(page().pane())));
    assertFalse(fx(() -> EntryWindow.isInSight(top)));
    HeadlessFx.run(() -> page().showLevel(Optional.empty()));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> EntryWindow.isInSight(page().pane())));
  }

  private long count(String text) {
    return fx(() ->
        page().lookupAll(".label").stream()
            .filter(node -> node instanceof Label one && one.getText().startsWith(text))
            .count());
  }

  // --- To be looked at -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "1000, ENGLISH",
    "1000, FRENCH",
    "760, ENGLISH",
    "760, FRENCH",
    "560, ENGLISH",
    "560, FRENCH"
  })
  void images(int width, Language language) {
    messages = Messages.load(language);
    // The day before has a record, and the day after a line.
    files.write(
        "around.org",
        """
        * DONE Rake the leaves
        CLOSED: [2027-02-02 Tue 10:00] SCHEDULED: <2027-02-02 Tue>
        * TODO Visit of the archives of the town
        SCHEDULED: <2027-02-04 Thu 10:00-11:30>
        """);
    open(width, WindowState.DEFAULT);
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    Snapshots.save("journal-day-full" + end, scene);
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.HOME, KeyCode.DOWN);
    Snapshots.save("journal-day-selected" + end, scene);
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("open", () -> shown().startsWith("Visit"));
    awaitPage();
    Snapshots.save("journal-day-opened" + end, scene);
    type(KeyCode.ESCAPE);
    fold(messages.text("preferences.choice.journal-parts.done"));
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.END);
    awaitPage();
    Snapshots.save("journal-day-bottom" + end, scene);
    if (width < 600) {
      fold(messages.text("preferences.choice.journal-parts.deadlines"));
      fold(messages.text("preferences.choice.journal-parts.under-way"));
    }
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.END);
    for (int i = 0; i < 30 && !current().startsWith("Send the statement"); i++) {
      type(KeyCode.UP);
    }
    Snapshots.save("journal-day-middle" + end, scene);
    go(TODAY.minusDays(1));
    Snapshots.save("journal-day-past" + end, scene);
    go(TODAY.plusDays(1));
    Snapshots.save("journal-day-tomorrow" + end, scene);
    go(LocalDate.of(2027, 3, 9));
    Snapshots.save("journal-day-empty" + end, scene);
    assertEquals(1, count(messages.text("journal.nothing")));
  }

  private void go(LocalDate day) {
    HeadlessFx.run(() -> page().days().requestFocus());
    long steps = day.toEpochDay() - fx(() -> page().day().orElseThrow().day()).toEpochDay();
    for (long i = 0; i < Math.abs(steps); i++) {
      type(steps < 0 ? KeyCode.LEFT : KeyCode.RIGHT);
      awaitPage();
    }
    HeadlessFx.waitUntil(
        "day", () -> fx(() -> page().day().map(JournalDay::day).equals(Optional.of(day))));
    awaitPage();
  }
}
