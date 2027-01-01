package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalPage;
import orgami.app.journal.OpenLine;
import orgami.app.note.LinkCommands;
import orgami.app.note.Passage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.JournalPreferences.NamedPart;

/** A line of the Journal that is opened in its place, and what is done from there (M14-T09). */
@ExtendWith(HeadlessFx.class)
class JournalLineTest {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass TARGET = PseudoClass.getPseudoClass("target");

  /** Invented. */
  private static final String YARD =
      """
      * TODO Mend the gate
      SCHEDULED: <2027-02-03 Wed 15:00-16:00 +1w> DEADLINE: <2027-02-10 Wed>
      The hinge at the top is loose, and the post leans to the south.
      - [ ] Buy the screws
      - [X] Oil the hinge
      ** TODO Measure the post
      * TODO Sweep the yard
      SCHEDULED: <2027-02-03 Wed>
      """;

  private static final UUID NEW = UUID.fromString("00000000-0000-4000-8000-000000000009");

  private static final String NOTE = "#+title: 2027-02-03\nFrost this morning.\n";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private SettableClock clock;
  private Path yard;
  private Path note;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = JournalDays.TODAY;
    clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    files.clock = clock;
    yard = files.write("yard.org", YARD);
    note = files.root().resolve("days/2027-02-03.org");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(double width, String settings) {
    files.preferences(JournalDays.preferences(files, settings) + EntryWindow.ALL);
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
    awaitPage();
  }

  private void open() {
    open(1000, "");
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

  private void typeShiftTab() {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      robot.keyType(KeyCode.TAB);
      robot.keyRelease(KeyCode.SHIFT);
    });
    HeadlessFx.awaitLayout(scene);
  }

  private static String title(Node line) {
    return ((Text) line.lookup(".journal-row-title")).getText();
  }

  private Optional<Node> look(String title) {
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .filter(EntryWindow::isInSight)
            .filter(node -> title(node).equals(title))
            .findFirst());
  }

  private Node line(String title) {
    return look(title).orElseThrow(() -> new AssertionError("no line " + title));
  }

  private Node titleOf(String title) {
    return fx(() -> line(title).lookup(".journal-row-title"));
  }

  private String current() {
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .filter(node -> node.getPseudoClassStates().contains(SELECTED))
            .map(JournalLineTest::title)
            .collect(Collectors.joining(" + ")));
  }

  /** The titles of the lines that are open. */
  private List<String> opened() {
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .filter(node -> node.lookup(".open-line") != null)
            .map(JournalLineTest::title)
            .toList());
  }

  /** Opens a line with a click on its title. */
  private void openLine(String title) {
    HeadlessFx.click(scene, () -> titleOf(title));
    HeadlessFx.waitUntil("open", () -> opened().equals(List.of(title)));
    awaitPage();
  }

  private String text() {
    return fx(() -> {
      Label text = (Label) page().lookup(".open-line-text");
      return text != null && text.isVisible() ? text.getText() : "";
    });
  }

  private void awaitText(String start) {
    HeadlessFx.waitUntil("text", () -> text().startsWith(start));
    HeadlessFx.awaitLayout(scene);
  }

  private List<Button> buttons() {
    return fx(() ->
        page().lookupAll(".open-line-actions .line-action").stream()
            .map(Button.class::cast)
            .toList());
  }

  private Button action(String text) {
    return buttons().stream()
        .filter(button -> fx(button::getText).equals(text))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no action " + text));
  }

  private void press(String text) {
    Button button = action(text);
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(scene);
  }

  private static Optional<ContextMenu> menu() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .filter(Window::isShowing)
            .findFirst());
  }

  private static List<String> choices() {
    return fx(() ->
        menu().orElseThrow().getItems().stream()
            .map(MenuItem::getText)
            .filter(text -> text != null)
            .toList());
  }

  private void choose(String text) {
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    ContextMenu menu = menu().orElseThrow();
    HeadlessFx.run(() -> {
      MenuItem item =
          menu.getItems().stream()
              .filter(one -> text.equals(one.getText()))
              .findFirst()
              .orElseThrow(() -> new AssertionError("no choice " + text));
      assertFalse(item.isDisable());
      menu.hide();
      item.fire();
    });
    HeadlessFx.awaitLayout(scene);
  }

  private Command command(CommandId id) {
    return fx(() -> window.commands().get(id));
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !fx(() -> command(id).disabled().get()));
    HeadlessFx.run(() -> command(id).run());
    HeadlessFx.awaitLayout(scene);
  }

  private String awaitChange(Path file, String before) {
    HeadlessFx.waitUntil("change", () -> !files.read(file).equals(before));
    HeadlessFx.waitUntil("undo", () -> !fx(() -> command(CommandId.UNDO).disabled().get()));
    awaitPage();
    return files.read(file);
  }

  private void undo(Path file, String wanted) {
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(file).equals(wanted));
    HeadlessFx.waitUntil("redo", () -> !fx(() -> command(CommandId.REDO).disabled().get()));
    awaitPage();
  }

  /** Has the command write the date that is typed in its popover. */
  private void schedule(String typed) {
    run(CommandId.SCHEDULE);
    setDate(typed);
  }

  private void setDate(String typed) {
    HeadlessFx.waitUntil("popover", () -> dateField().isPresent());
    HeadlessFx.run(() -> {
      dateField().orElseThrow().requestFocus();
      dateField().orElseThrow().setText(typed);
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() ->
        EntryWindow.all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> "Set Date".equals(button.getText()))
            .findFirst()
            .orElseThrow()
            .fire());
    HeadlessFx.awaitLayout(scene);
  }

  private Optional<TextField> dateField() {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(TextField.class::isInstance)
            .map(TextField.class::cast)
            .filter(field -> "Date and time, typed".equals(field.getAccessibleText()))
            .findFirst());
  }

  private List<String> banners() {
    return fx(() -> window.banners().banners().stream().map(one -> one.text()).toList());
  }

  // --- Opening and closing ---------------------------------------------------

  @Test
  void aClickOnTheTitleOpensTheLineWithItsTextItsDatesAndItsBoxes() {
    open();
    openLine("Mend the gate");
    awaitText("The hinge at the top is loose");
    List<String> dates =
        fx(() ->
            page().lookupAll(".open-line .page-date").stream()
                .map(node -> ((Label) node).getText())
                .toList());
    assertEquals(2, dates.size(), dates.toString());
    assertTrue(dates.getFirst().startsWith("Scheduled"), dates.toString());
    assertTrue(dates.getLast().startsWith("Deadline"), dates.toString());
    assertEquals(List.of("Buy the screws", "Oil the hinge", "Measure the post"), boxes());
    assertEquals(
        List.of("State", "Schedule", "Clock In", "Open", "Add a Link to the Note", "…"),
        fx(() -> buttons().stream().map(Button::getText).toList()));

    // Another one takes its place, and a second click closes it.
    openLine("Sweep the yard");
    HeadlessFx.waitUntil("read", () -> text().isEmpty() && boxes().isEmpty());
    HeadlessFx.click(scene, () -> titleOf("Sweep the yard"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), opened());
    assertEquals("Sweep the yard", current());
    assertFalse(fx(() -> page().isEntryOpen()));
  }

  private List<String> boxes() {
    return fx(() ->
        page().lookupAll(".open-line .task-box").stream()
            .filter(EntryWindow::isInSight)
            .map(node -> ((CheckBox) node).getText())
            .toList());
  }

  @Test
  void theMarkOfALineOpensNothing() {
    open();
    HeadlessFx.click(scene, () -> line("Sweep the yard").lookup(".day-mark"));
    assertTrue(awaitChange(yard, YARD).contains("* DONE Sweep the yard"));
    assertEquals(List.of(), opened());
  }

  @Test
  void aDoubleClickOpensThePageAndLeavesTheLineAsItWas() {
    open();
    for (int count = 1; count <= 2; count++) {
      Node title = titleOf("Mend the gate");
      Point2D at = centre(title);
      mouse(MouseEvent.MOUSE_PRESSED, title, at, count);
      mouse(MouseEvent.MOUSE_RELEASED, title, at, count);
      mouse(MouseEvent.MOUSE_CLICKED, title, at, count);
    }
    HeadlessFx.waitUntil("page", () -> fx(() -> page().isEntryOpen()));
    awaitPage();
    assertEquals(List.of(), opened());
    type(KeyCode.ESCAPE);
    assertFalse(fx(() -> page().isEntryOpen()));
    assertEquals("Mend the gate", current());
  }

  @Test
  void theOpenLineSurvivesARefreshAndClosesWhenItsEntryLeavesTheDay() {
    open();
    openLine("Mend the gate");
    awaitText("The hinge");
    HeadlessFx.run(() -> action("Schedule").requestFocus());
    files.write("yard.org", YARD.replace("The hinge at", "The bolt at"));
    session.refresh();
    awaitText("The bolt at");
    assertEquals(List.of("Mend the gate"), opened());
    assertTrue(fx(() -> action("Schedule").isFocused()), "the keyboard stays where it was");

    files.write(
        "yard.org",
        YARD.replace(
            "<2027-02-03 Wed 15:00-16:00 +1w> DEADLINE: <2027-02-10 Wed>", "<2027-03-03 Wed>"));
    session.refresh();
    HeadlessFx.waitUntil("gone", () -> look("Mend the gate").isEmpty());
    awaitPage();
    assertEquals(List.of(), opened());
    assertTrue(
        fx(() -> page().lookup(".journal-rows").isFocused()), "the lines have the keyboard now");
    files.write("yard.org", YARD);
    session.refresh();
    HeadlessFx.waitUntil("back", () -> look("Mend the gate").isPresent());
    awaitPage();
    assertEquals(List.of(), opened(), "it stays closed");
  }

  // --- The bytes of the commands ----------------------------------------------

  /** Does something from the open line, then the same with the command, and compares the files. */
  private void compare(Runnable fromLine, Runnable command) {
    open();
    openLine("Mend the gate");
    fromLine.run();
    String written = awaitChange(yard, YARD);
    undo(yard, YARD);
    if (!current().equals("Mend the gate")) {
      HeadlessFx.click(scene, () -> titleOf("Mend the gate"));
      awaitPage();
    }
    command.run();
    assertEquals(written, awaitChange(yard, YARD));
  }

  @Test
  void aStateIsWrittenAsTheCommandWritesIt() {
    compare(
        () -> {
          press("State");
          HeadlessFx.waitUntil("menu", () -> menu().isPresent());
          assertEquals(List.of("TODO", "ONGOING", "DONE", "No state"), choices());
          choose("DONE");
        },
        () -> run(CommandId.MARK_DONE));
  }

  @ParameterizedTest
  @CsvSource({
    "Tomorrow, 2027-02-04, <2027-02-04 Thu 15:00-16:00 +1w>",
    "Next week, 2027-02-08, <2027-02-08 Mon 15:00-16:00 +1w>"
  })
  void aDayOfTheMenuIsWrittenAsTheCommandWritesIt(String choice, String typed, String expected) {
    compare(
        () -> {
          press("Schedule");
          HeadlessFx.waitUntil("menu", () -> menu().isPresent());
          assertEquals(List.of("Today", "Tomorrow", "Next week", "A Date…", "No Date"), choices());
          choose(choice);
          HeadlessFx.waitUntil("date", () -> files.read(yard).contains(expected));
        },
        () -> schedule(typed + " 15:00-16:00"));
  }

  @Test
  void aDateThatIsTypedIsWrittenAsTheCommandWritesIt() {
    compare(
        () -> {
          press("Schedule");
          choose("A Date…");
          setDate("2027-02-05 09:00");
        },
        () -> schedule("2027-02-05 09:00"));
  }

  @Test
  void noDateIsWrittenAsTheCommandWritesIt() {
    compare(
        () -> {
          press("Schedule");
          choose("No Date");
        },
        () -> run(CommandId.REMOVE_SCHEDULED));
  }

  @Test
  void theClockStartsAndStopsAsWithTheCommands() {
    compare(() -> press("Clock In"), () -> run(CommandId.CLOCK_IN));
    String running = files.read(yard);
    assertTrue(running.contains("CLOCK: [2027-02-03 Wed 11:26]\n"), running);
    if (opened().isEmpty()) {
      openLine("Mend the gate");
    }
    HeadlessFx.waitUntil(
        "runs", () -> fx(() -> buttons().stream().anyMatch(b -> b.getText().equals("Clock Out"))));
    clock.set("2027-02-03T11:50:00");
    press("Clock Out");
    String stopped = awaitChange(yard, running);
    assertTrue(stopped.contains("[2027-02-03 Wed 11:26]--[2027-02-03 Wed 11:50] =>  0:24"));
    undo(yard, running);
    run(CommandId.CLOCK_OUT);
    assertEquals(stopped, awaitChange(yard, running));
  }

  @Test
  void aBoxIsCheckedAsOnAPage() {
    open();
    openLine("Mend the gate");
    awaitText("The hinge");
    HeadlessFx.run(() -> ((CheckBox) box("Buy the screws")).fire());
    String checked = awaitChange(yard, YARD);
    assertEquals(YARD.replace("[ ] Buy", "[X] Buy"), checked);
    assertEquals(List.of("Mend the gate"), opened());
    HeadlessFx.run(() -> ((CheckBox) box("Measure the post")).fire());
    assertEquals(
        checked.replace("** TODO Measure", "** DONE Measure"),
        awaitChange(yard, checked).replaceAll("CLOSED: .*\n", ""));
  }

  private Node box(String text) {
    return fx(() ->
        page().lookupAll(".open-line .task-box").stream()
            .filter(node -> ((CheckBox) node).getText().equals(text))
            .findFirst()
            .orElseThrow());
  }

  @Test
  void theLastActionsOpenThePageAndTheMenu() {
    open();
    openLine("Mend the gate");
    press("…");
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    assertTrue(choices().contains("Edit Tags…") || choices().contains("Tags"), "" + choices());
    HeadlessFx.run(() -> menu().orElseThrow().hide());
    press("Open");
    HeadlessFx.waitUntil("page", () -> fx(() -> page().isEntryOpen()));
    assertEquals(YARD, files.read(yard));
  }

  /** T15 has an action of its own for the lines of a part. */
  @Test
  void aPartAddsItsOwnActionsBeforeTheMenu() {
    open();
    String[] got = {""};
    HeadlessFx.run(() ->
        workbench
            .journalLines()
            .addActions(
                NamedPart.TO_DO,
                line ->
                    List.of(
                        new OpenLine.Action(
                            "try",
                            "Try",
                            "Try it",
                            true,
                            (shown, _) -> got[0] = shown.entry().title()))));
    openLine("Sweep the yard");
    press("Try");
    assertEquals("Sweep the yard", got[0]);
    assertEquals("…", fx(() -> buttons().getLast().getText()));
    openLine("Mend the gate");
    assertFalse(fx(() -> buttons().stream().anyMatch(b -> b.getText().equals("Try"))));
  }

  // --- The link in the note ---------------------------------------------------

  /** The link is the one that Insert Link and Link to Note write, with its identifier. */
  @ParameterizedTest
  @ValueSource(strings = {"", "[ids]\nlink_with_id = true\n"})
  void aLinkGoesToTheEndOfTheNote(String settings) {
    files.write("days/2027-02-03.org", NOTE);
    open(1000, settings);
    HeadlessFx.run(() -> workbench.links().setIdentifiers(() -> NEW));
    openLine("Mend the gate");
    press("Add a Link to the Note");
    String linked = awaitChange(note, NOTE);
    String named = files.read(yard);
    assertEquals(List.of("Mend the gate"), opened());

    undo(note, NOTE);
    if (!named.equals(YARD)) {
      undo(yard, YARD);
    }
    List<String> written = new CopyOnWriteArrayList<>();
    HeadlessFx.run(() -> {
      var content = session.stateProperty().get().content();
      workbench
          .links()
          .write(
              Passage.wholeFile(content.outline(note).orElseThrow()),
              () -> false,
              yard,
              Optional.of(content.outline(yard).orElseThrow().entries().getFirst()),
              "",
              new LinkCommands.Place() {
                @Override
                public Optional<String> obstacle(String link) {
                  return Optional.empty();
                }

                @Override
                public void insert(String link) {
                  written.add(link);
                }

                @Override
                public void leave(String why) {
                  written.add("left: " + why);
                }
              });
    });
    HeadlessFx.waitUntil("link", () -> !written.isEmpty());
    assertEquals(NOTE + "* 11:26 " + written.getFirst() + "\n", linked);
    assertEquals(named, files.read(yard));
  }

  @Test
  void theCommandMakesTheNoteThatIsMissingFromItsTemplate() {
    open(1000, "");
    assertTrue(fx(() -> command(CommandId.LINK_TO_DAY_NOTE).disabled().get()));
    assertEquals(
        messages.text("palette.reason.no-entry"),
        fx(() -> command(CommandId.LINK_TO_DAY_NOTE).disabledReason().orElseThrow()));
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.DOWN);
    String title = current();
    run(CommandId.LINK_TO_DAY_NOTE);
    HeadlessFx.waitUntil(
        "folder or note",
        () -> note.toFile().exists() || fx(() -> window.sheets().openProperty().get()));
    if (!note.toFile().exists()) {
      // The folder of the notes is made only if the user agrees.
      type(KeyCode.ENTER);
    }
    HeadlessFx.waitUntil(
        "note", () -> note.toFile().exists() && files.read(note).contains("* 11:26"));
    String text = files.read(note);
    assertTrue(text.startsWith("#+title: 2027-02-03\n"), text);
    assertTrue(text.endsWith("][" + title + "]]\n"), text);
  }

  // --- To Today ----------------------------------------------------------------

  @Test
  void whatIsLateIsMovedInOneStepAndADeadlineStays() {
    String late =
        Stream.of("One", "Two", "Three", "Four", "Five")
                .map(name -> "* TODO " + name + "\nSCHEDULED: <2027-02-01 Mon>\n")
                .collect(Collectors.joining())
            + "* TODO Six\nDEADLINE: <2027-02-01 Mon>\n";
    Path file = files.write("late.org", late);
    open();
    Button button = fx(() -> lateButton());
    assertEquals("To Today", fx(button::getText));
    HeadlessFx.run(button::fire);
    HeadlessFx.waitUntil("sheet", () -> fx(() -> window.sheets().openProperty().get()));
    HeadlessFx.awaitLayout(scene);
    assertTrue(
        fx(() ->
            EntryWindow.all(scene.getRoot())
                .filter(Label.class::isInstance)
                .anyMatch(node ->
                    ((Label) node).getText() != null && ((Label) node).getText().contains("5"))),
        "it says how many");
    type(KeyCode.ENTER);
    String moved = awaitChange(file, late);
    assertEquals(late.replace("SCHEDULED: <2027-02-01 Mon>", "SCHEDULED: <2027-02-03 Wed>"), moved);
    HeadlessFx.waitUntil("disabled", () -> fx(() -> lateButton().isDisabled()));
    undo(file, late);
    assertTrue(fx(() -> command(CommandId.UNDO).disabled().get()), "it was one step");
  }

  private Button lateButton() {
    return (Button) page().lookup(".day-part-action .line-action");
  }

  // --- The drag -------------------------------------------------------------------

  private static Point2D centre(Node node) {
    return fx(() -> {
      Bounds bounds = node.localToScene(node.getLayoutBounds());
      return new Point2D(bounds.getCenterX(), bounds.getCenterY());
    });
  }

  private void mouse(EventType<MouseEvent> type, Node target, Point2D point, int count) {
    HeadlessFx.run(() -> {
      Point2D screen = scene.getRoot().localToScreen(point);
      Event.fireEvent(
          target,
          new MouseEvent(
              type,
              point.getX(),
              point.getY(),
              screen.getX(),
              screen.getY(),
              MouseButton.PRIMARY,
              count,
              false,
              false,
              false,
              false,
              type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED,
              false,
              false,
              true,
              false,
              type != MouseEvent.MOUSE_DRAGGED,
              new PickResult(target, point.getX(), point.getY())));
    });
    HeadlessFx.awaitLayout(scene);
  }

  /** The cell of a day of the week that is shown, which begins on Monday 1 February. */
  private Node cell(int day) {
    return fx(() ->
        page().lookupAll(".week-day").stream()
            .sorted((a, b) -> Double.compare(a.getLayoutX(), b.getLayoutX()))
            .skip(day - 1)
            .findFirst()
            .orElseThrow());
  }

  private List<Integer> targets() {
    return Stream.of(1, 2, 3, 4, 5, 6, 7)
        .filter(day -> fx(() -> cell(day).getPseudoClassStates().contains(TARGET)))
        .toList();
  }

  private Node hold(String title, int day) {
    Node text = titleOf(title);
    Point2D from = centre(text);
    Point2D to = centre(cell(day));
    mouse(MouseEvent.MOUSE_PRESSED, text, from, 1);
    mouse(MouseEvent.MOUSE_DRAGGED, text, from.midpoint(to), 1);
    mouse(MouseEvent.MOUSE_DRAGGED, text, to, 1);
    return text;
  }

  @Test
  void aDropOnADayWritesWhatTheCommandWrites() {
    open();
    Node text = hold("Mend the gate", 5);
    assertEquals(List.of(5), targets());
    assertEquals(YARD, files.read(yard));
    mouse(MouseEvent.MOUSE_RELEASED, text, centre(cell(5)), 1);
    assertEquals(List.of(), targets());
    String dropped = awaitChange(yard, YARD);
    assertTrue(dropped.contains("SCHEDULED: <2027-02-05 Fri 15:00-16:00 +1w>"), dropped);
    undo(yard, YARD);
    HeadlessFx.click(scene, () -> titleOf("Mend the gate"));
    awaitPage();
    schedule("2027-02-05 15:00-16:00");
    assertEquals(dropped, awaitChange(yard, YARD));
  }

  @Test
  void escapeAndADropElsewhereChangeNothing() {
    open();
    Node text = hold("Sweep the yard", 6);
    assertEquals(List.of(6), targets());
    type(KeyCode.ESCAPE);
    assertEquals(List.of(), targets());
    mouse(MouseEvent.MOUSE_RELEASED, text, centre(cell(6)), 1);

    text = hold("Sweep the yard", 6);
    Point2D away = centre(line("Mend the gate"));
    mouse(MouseEvent.MOUSE_DRAGGED, text, away, 1);
    assertEquals(List.of(), targets());
    mouse(MouseEvent.MOUSE_RELEASED, text, away, 1);
    assertEquals(YARD, files.read(yard));
    assertEquals(List.of(), banners());
    assertTrue(fx(() -> command(CommandId.UNDO).disabled().get()));
  }

  @Test
  void whatCannotBeWrittenIsOutOfUseAndIsNotDragged() {
    String text = "* TODO Wind the clock\nSCHEDULED: <2027-02-03 Wed>\n- [ ] Find the key\n";
    Path locked = files.write("locked.org", text);
    assertTrue(locked.toFile().setWritable(false));
    try {
      open();
      openLine("Wind the clock");
      HeadlessFx.waitUntil("boxes", () -> boxes().equals(List.of("Find the key")));
      assertTrue(fx(() -> box("Find the key").isDisabled()));
      assertEquals(
          List.of("State", "Schedule", "Clock In"),
          fx(() -> buttons().stream().filter(Node::isDisabled).map(Button::getText).toList()));

      Node title = hold("Wind the clock", 5);
      assertEquals(List.of(), targets());
      assertTrue(
          banners().toString().contains("The file or its folder is write-protected."),
          banners().toString());
      mouse(MouseEvent.MOUSE_RELEASED, title, centre(cell(5)), 1);
      assertEquals(text, files.read(locked));
    } finally {
      assertTrue(locked.toFile().setWritable(true));
    }
  }

  @Test
  void anInactiveDateIsNotDragged() {
    files.write("walk.org", "* Walk by the lake\n[2027-02-03 Wed 16:30]\n");
    open(1000, "[agenda]\ninactive_timestamps = true\n");
    Node title = hold("Walk by the lake", 5);
    assertEquals(List.of(), targets());
    assertTrue(banners().toString().contains("This is an inactive date"), banners().toString());
    mouse(MouseEvent.MOUSE_RELEASED, title, centre(cell(5)), 1);
  }

  @Test
  void aDryRunOffersNothingThatWrites() {
    open(1000, "[safety]\ndry_run = true\n");
    openLine("Mend the gate");
    awaitText("The hinge");
    assertEquals(
        List.of("Open", "…"),
        fx(() ->
            buttons().stream().filter(one -> !one.isDisabled()).map(Button::getText).toList()));
    assertTrue(fx(() -> box("Buy the screws").isDisabled()));
  }

  // --- The keyboard ----------------------------------------------------------

  private String focused() {
    return fx(() ->
        switch (scene.getFocusOwner()) {
          case Button button -> button.getText();
          case CheckBox box -> box.getText();
          case Node node when node.getStyleClass().contains("journal-rows") -> "lines";
          case null -> "nothing";
          default -> scene.getFocusOwner().getClass().getSimpleName();
        });
  }

  @Test
  void theKeysOpenTheLineAndWalkWhatIsInIt() {
    open();
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.HOME);
    for (int i = 0; i < 10 && !current().equals("Mend the gate"); i++) {
      type(KeyCode.DOWN);
    }
    type(KeyCode.RIGHT);
    assertEquals(List.of("Mend the gate"), opened());
    assertEquals("lines", focused());
    awaitText("The hinge");
    type(KeyCode.LEFT);
    assertEquals(List.of(), opened());
    assertEquals("Mend the gate", current());
    type(KeyCode.RIGHT, KeyCode.TAB);
    assertEquals("Buy the screws", focused());
    assertTrue(fx(() -> scene.getFocusOwner().isFocusVisible()), "the frame is there");
    typeShiftTab();
    assertEquals("lines", focused());
    assertTrue(fx(() -> scene.getFocusOwner().isFocusVisible()), "the frame is there");
    type(KeyCode.RIGHT, KeyCode.TAB, KeyCode.TAB, KeyCode.TAB);
    assertEquals("State", focused());
    type(KeyCode.RIGHT, KeyCode.LEFT, KeyCode.DOWN);
    assertEquals("State", focused());
    type(KeyCode.TAB, KeyCode.TAB, KeyCode.TAB, KeyCode.TAB, KeyCode.TAB);
    assertEquals("…", focused());
    type(KeyCode.TAB);
    assertEquals("lines", focused());
    assertEquals("Sweep the yard", current());
    assertEquals(List.of(), opened());

    // Escape closes the line, then selects none.
    type(KeyCode.UP, KeyCode.RIGHT, KeyCode.RIGHT, KeyCode.ESCAPE);
    assertEquals("lines", focused());
    assertEquals(List.of(), opened());
    assertEquals("Mend the gate", current());
    type(KeyCode.ESCAPE);
    assertEquals("", current());
  }

  /** From the line to a date, without the pointer. */
  @Test
  void theKeyboardAloneWritesADate() {
    open();
    HeadlessFx.run(() -> page().focusLines());
    type(KeyCode.HOME);
    for (int i = 0; i < 10 && !current().equals("Sweep the yard"); i++) {
      type(KeyCode.DOWN);
    }
    type(KeyCode.RIGHT, KeyCode.TAB, KeyCode.TAB);
    assertEquals("Schedule", focused());
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    choose("Tomorrow");
    String moved = awaitChange(yard, YARD);
    assertNotEquals(YARD, moved);
    assertTrue(moved.contains("* TODO Sweep the yard\nSCHEDULED: <2027-02-04 Thu>\n"), moved);
    assertEquals("lines", focused());
  }

  @Test
  void anOpenLineIsWellSaid() {
    AccessibilityAudit audit = new AccessibilityAudit();
    files.write("late.org", "* TODO One\nSCHEDULED: <2027-02-01 Mon>\n");
    open();
    openLine("Mend the gate");
    awaitText("The hinge");
    HeadlessFx.run(() -> {
      audit.readNames("open line", scene.getRoot());
      audit.readSizes("open line", scene.getRoot());
    });
    audit.measure("open line", scene, scene::getRoot);
    AccessibilityBaseline.check("journal-line", audit);
  }

  @Test
  void theHeadCountsTheTasksUntilOneIsDone() {
    open();
    Label summary = fx(() -> (Label) page().lookup(".day-column-summary"));
    assertEquals("2 tasks", fx(summary::getText));
    HeadlessFx.click(scene, () -> line("Sweep the yard").lookup(".day-mark"));
    HeadlessFx.waitUntil("done", () -> fx(summary::getText).equals("1 of 2 done"));
    files.write("yard.org", "* TODO Sweep the yard\nSCHEDULED: <2027-02-03 Wed>\n");
    session.refresh();
    HeadlessFx.waitUntil("one", () -> fx(summary::getText).equals("1 task"));
  }

  // --- To be looked at -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "1000, FRENCH", "760, ENGLISH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    JournalDays.write(files);
    open(width, "");
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    openLine("Mend the gate");
    awaitText("The hinge");
    Snapshots.save("journal-line-open-text" + end, scene);
    saveMenu("journal-line-open-state" + end, messages.text("inspector.state"));
    saveMenu("journal-line-open-schedule" + end, messages.text("journal.line.schedule"));
    Node title = hold("Compare the quotes of the painters", 5);
    Snapshots.save("journal-line-open-drag" + end, scene);
    type(KeyCode.ESCAPE);
    mouse(MouseEvent.MOUSE_RELEASED, title, centre(cell(5)), 1);
    press(messages.text("journal.line.open"));
    HeadlessFx.waitUntil("page", () -> fx(() -> page().isEntryOpen()));
    awaitPage();
    Snapshots.save("journal-line-open-page" + end, scene);
    type(KeyCode.ESCAPE);
    HeadlessFx.run(() -> page().reveal(lateButton()));
    awaitPage();
    Snapshots.save("journal-line-late" + end, scene);
    assertEquals(
        1,
        fx(() ->
            page().lookupAll(".day-column-title").stream()
                .filter(EntryWindow::isInSight)
                .map(node -> Math.round(((Label) node).getHeight()))
                .distinct()
                .count()),
        "the button leaves the name of its part on one line");
    assertEquals(LocalDate.of(2027, 2, 3), fx(() -> page().day().orElseThrow().day()));
  }

  /**
   * The menu that a button opens is a window of its own, which has the appearance that the main one
   * had when it opened: it is opened in each of them.
   */
  private void saveMenu(String name, String button) {
    try {
      byte[] light = menuImage(name, button, ColorScheme.LIGHT);
      menuImage(name, button, ColorScheme.DARK);
      Files.write(Path.of("build", "snapshots", name + "-light.png"), light);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } finally {
      HeadlessFx.run(() -> scene.getPreferences().setColorScheme(null));
    }
  }

  private byte[] menuImage(String name, String button, ColorScheme scheme) throws IOException {
    HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
    HeadlessFx.awaitLayout(scene);
    press(button);
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    ContextMenu menu = menu().orElseThrow();
    HeadlessFx.awaitLayout(fx(menu::getScene));
    Snapshots.Images images = Snapshots.save(name, fx(menu::getScene));
    HeadlessFx.run(menu::hide);
    HeadlessFx.awaitLayout(scene);
    return Files.readAllBytes(scheme == ColorScheme.LIGHT ? images.light() : images.dark());
  }
}
