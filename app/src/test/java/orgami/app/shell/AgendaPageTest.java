package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.calendar.Period;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.AgendaPage;
import orgami.app.journal.DayBand;
import orgami.app.journal.PageSubject;
import orgami.app.journal.PaneHost;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.store.FileLook;
import orgami.store.WritePolicy;

/** The page of the tab Agenda in the window (plan/UI.md §3, Agenda). */
@ExtendWith(HeadlessFx.class)
class AgendaPageTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented: what has no time on the day. */
  private static final String DUE =
      """
      * TODO Send the statement of the account
      DEADLINE: <2026-12-04 Fri -5d>
      * TODO Pay the glazier
      DEADLINE: <2026-11-30 Mon>
      * TODO Oil the gate
      SCHEDULED: <2026-11-28 Sat>
      * DONE Fetch the keys
      SCHEDULED: <2026-12-02 Wed 08:00>
      * Market
      <2026-12-02 Wed 17:00>
      """;

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      SCHEDULED: <2026-12-02 Wed 09:30-11:00>
      :PROPERTIES:
      :CUSTOM_ID: visit
      :END:
      The scaffold is up on the south side, and the first beams of the roof
      are there. See also [[*Choose the tiles][the tiles]] and [[file:notes/roof.org][the roof]].
      - [X] Way to the yard
      - [ ] Height of the rails
      *** TODO Measure the kitchen
      ** TODO Choose the tiles
      * Work
      ** TODO Call the carpenter
      SCHEDULED: <2026-12-02 Wed 14:00>
      ** DONE Review of the drawings
      SCHEDULED: <2026-12-01 Tue 08:30-09:15>
      ** Reading group
      <2026-12-03 Thu 18:30-20:00>
      ** TODO Compare the quotes of the painters
      SCHEDULED: <2026-12-02 Wed>
      ** TODO Order the wood
      SCHEDULED: <2026-12-04 Fri 10:00-12:00>
      """;

  private static final String NOTE =
      """
      #+title: 2026-12-02
      The ground was frozen this morning. More on [[file:../notes/garden.org][the garden]].
      - [ ] Ask who lends a small digger
      """;

  private static final String PLAN =
      """
      #+title: Plan of the lake room
      It depends on [[file:../house.org::#visit][the visit]].
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private WindowState initial = WindowState.DEFAULT;
  private TestWorkspace files;
  private Path house;
  private Path note;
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
    house = files.write("house.org", HOUSE);
    note = files.write("days/2026-12-02.org", NOTE);
    files.write("notes/plan.org", PLAN);
    files.write("notes/roof.org", "#+title: The roof\nBeams of larch.\n");
    files.write("notes/garden.org", "#+title: The garden\nHedges.\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String before) {
    files.preferences(
        before
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
  }

  private void open(double width, double height) {
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              initial);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              new FakeSystemCalendar(),
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  /** Opens the window on the week. */
  private void open() {
    preferences("");
    open(1000, 700);
    show(CommandId.SHOW_AGENDA);
  }

  private void show(CommandId id) {
    run(id);
    awaitPage();
  }

  /**
   * Changes the layout. The choice is written in the preferences first: until they are read again,
   * the window is the one of before, and is complete.
   */
  private void layout(CommandId id, Layout layout) {
    run(id);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(scene);
  }

  private AgendaPage page() {
    return workbench.agendaView();
  }

  private void awaitPage() {
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", workbench::isComplete);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        letter,
                        letter,
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  private Stream<Node> inSight() {
    return EntryWindow.all(scene.getRoot()).filter(EntryWindow::isInSight);
  }

  private Node chip(String title) {
    return inSight()
        .filter(node -> node.getStyleClass().contains("entry-chip"))
        .filter(node -> String.valueOf(node.getAccessibleText()).contains(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no chip " + title));
  }

  private void select(String title) {
    HeadlessFx.click(scene, () -> chip(title));
    HeadlessFx.waitUntil("selected", () -> title.equals(shown(page())));
    awaitPage();
  }

  private static String shown(PaneHost page) {
    return shown(page.pane().shownProperty().get());
  }

  private static String shown(Optional<PageSubject> of) {
    return of.map(subject ->
            switch (subject) {
              case PageSubject.OfEntry(EntryInfo entry) -> entry.title();
              case PageSubject.OfFile(Path path) -> path.getFileName().toString();
            })
        .orElse("");
  }

  private List<String> texts(String styleClass) {
    return fx(() ->
        inSight()
            .filter(node -> node.getStyleClass().contains(styleClass))
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  private CheckBox task(String text) {
    return inSight()
        .filter(CheckBox.class::isInstance)
        .map(CheckBox.class::cast)
        .filter(box -> box.getText().equals(text))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no task " + text));
  }

  private String text(String type) {
    return fx(() ->
        scene.lookup(type) instanceof Label label && EntryWindow.isInSight(label)
            ? label.getText()
            : "");
  }

  private boolean isEditing(PaneHost page) {
    return fx(() ->
        page.pane().isEditor()
            && workbench.notes().isOpen()
            && workbench.notes().editor().focusedProperty().get());
  }

  private boolean isWithin(Node node) {
    return fx(node::isFocusWithin);
  }

  private void awaitText(Path file, String text) {
    HeadlessFx.waitUntil("written", () -> files.read(file).contains(text));
    awaitPage();
  }

  // --- The week, the day and their panel ---------------------------------------

  @Test
  void theFirstTimeTheTabHasTheWeekByLinesWithTheNoteOfTheDay() {
    open();
    assertEquals(Period.Kind.WEEK, workbench.calendar().kind());
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendar().lines())));
    assertEquals("2026-12-02.org", fx(() -> shown(page())));
    assertEquals("2026-12-02.org", text(".status-file"));
    assertEquals(List.of("Note of Wednesday 2 December 2026"), namesOfPage());
    assertEquals(List.of(), tasks(), "the boxes of the note are in its text");
    assertEquals(
        List.of(
            "Visit of the building site",
            "Call the carpenter",
            "Compare the quotes of the painters"),
        lines(scene.getRoot()));
    assertEquals(List.of("The garden"), texts("page-link"));
    assertFalse(fx(() -> EntryWindow.isInSight(workbench.calendarNote())), "the panel says it");

    show(CommandId.SHOW_DAY);
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendar().grid())));
    assertEquals("2026-12-02.org", fx(() -> shown(page())));
  }

  private List<String> namesOfPage() {
    return fx(() ->
        inSight()
            .filter(node -> node.getStyleClass().contains("page-name"))
            .map(TextFlow.class::cast)
            .map(flow ->
                flow.getChildren().stream()
                    .map(piece -> ((Text) piece).getText())
                    .collect(Collectors.joining()))
            .toList());
  }

  @Test
  void theDateOfTheNoteIsSaidOnce() {
    files.write("days/2026-12-03.org", "#+title: The first snow\nAll is white.\n");
    open();
    String wednesday = "Note of Wednesday 2 December 2026";
    assertEquals(List.of(wednesday), namesOfPage());
    assertEquals("", text(".agenda-when"));
    assertTrue(fx(() -> EntryWindow.isInSight(page().pane().lookup(".page-pencil"))));
    Snapshots.save("agenda-note-date-once", scene);

    show(CommandId.SHOW_DAY);
    show(CommandId.GO_FORWARD);
    assertEquals("Note of Thursday 3 December 2026", text(".agenda-when"));
    assertEquals(List.of("The first snow"), namesOfPage());
    show(CommandId.GO_BACK);
    assertEquals(List.of(wednesday), namesOfPage());
    assertEquals("", text(".agenda-when"));
    show(CommandId.SHOW_WEEK);
    select("Call the carpenter");
    assertEquals(List.of("Call the carpenter"), namesOfPage());

    show(CommandId.SHOW_JOURNAL);
    assertEquals(List.of("2026-12-02"), namesOfPage());
  }

  /** A plain timestamp is no date of the planning line: the panel says it. */
  @Test
  void theTimeOfAnEntryWithoutAPlannedDateIsUnderItsTitle() {
    open();
    show(CommandId.SHOW_DAY);
    show(CommandId.GO_FORWARD);
    run(CommandId.ZOOM_OUT);
    run(CommandId.ZOOM_OUT);
    HeadlessFx.run(() ->
        workbench.calendar().grid().select(row -> row.entry().title().equals("Reading group")));
    HeadlessFx.waitUntil("selected", () -> "Reading group".equals(fx(() -> shown(page()))));
    awaitPage();
    assertEquals(List.of("Thursday 3 December 2026 18:30–20:00"), texts("page-date"));
  }

  /** The panel has its first height: the user has not moved its edge. */
  @ParameterizedTest
  @CsvSource({"1.0, SYSTEM", "1.0, WIDE", "1.3, SYSTEM", "1.3, WIDE", "1.5, SYSTEM"})
  void theTextOfTheEntryIsInSightInThePanel(double scale, Typeface font) {
    preferences(font.in("[ui]\nfont_scale = " + scale + "\n"));
    open(1000, 700);
    show(CommandId.SHOW_AGENDA);
    select("Visit of the building site");
    for (CommandId view : List.of(CommandId.SHOW_WEEK, CommandId.SHOW_DAY)) {
      show(view);
      assertTrue(fx(this::linesOfText) >= 1, view + ": the start of the text is in sight");
    }
    show(CommandId.SHOW_WEEK);
    if (scale == 1) {
      // Seven days of larger letters are higher than what the text leaves to them.
      assertTrue(
          fx(() ->
              workbench.calendar().lines().lookupAll(".scroll-bar").stream()
                  .map(ScrollBar.class::cast)
                  .noneMatch(
                      bar -> bar.isVisible() && bar.getOrientation() == Orientation.VERTICAL)),
          "the seven days are in sight above it");
    }
  }

  /** How many lines of the first paragraph of the panel are in sight as a whole. */
  private long linesOfText() {
    if (!(page().pane().lookup(".page-body .page-flow") instanceof TextFlow text)) {
      return 0; // It is so far down that it is not made.
    }
    Bounds in = page().pane().localToScene(page().pane().getLayoutBounds());
    double top = text.localToScene(0, 0).getY();
    return text.getLayoutInfo().getTextLines(false).stream()
        .filter(line -> top + line.bounds().getMaxY() <= in.getMaxY() + 0.5)
        .count();
  }

  @ParameterizedTest
  @CsvSource({
    "760, ENGLISH, SYSTEM",
    "760, FRENCH, SYSTEM",
    "640, ENGLISH, SYSTEM",
    "640, FRENCH, SYSTEM",
    "640, ENGLISH, WIDE",
    "640, FRENCH, WIDE"
  })
  void aTitleIsNeverCut(double width, Language language, Typeface font) {
    messages = Messages.load(language);
    preferences(font.in("[ui]\n"));
    open(width, 700);
    for (CommandId view :
        List.of(
            CommandId.SHOW_DAY,
            CommandId.SHOW_THREE_DAYS,
            CommandId.SHOW_WEEK,
            CommandId.SHOW_MONTH)) {
      show(view);
      for (int i = 0; i < 10; i++) {
        assertTrue(fx(this::isTitleWhole), view + ": " + text(".page-title"));
        show(CommandId.GO_FORWARD);
      }
      run(CommandId.GO_TODAY);
      awaitPage();
    }
  }

  private boolean isTitleWhole() {
    Labeled title = (Labeled) scene.lookup(".page-title");
    return EntryWindow.isInSight(title)
        && !title.getText().isEmpty()
        && title.getWidth() >= title.prefWidth(-1) - 0.5;
  }

  @Test
  void theDayIsNamedOnce() {
    open();
    show(CommandId.SHOW_DAY);
    assertEquals("Today, Wednesday 2 December 2026", text(".page-title"));
    assertEquals(List.of(), texts("day-heading-text"), "the row above says it");
    assertTrue(
        fx(() ->
            scene
                .lookup(".page-title")
                .getPseudoClassStates()
                .contains(PseudoClass.getPseudoClass("today"))));
    show(CommandId.SHOW_THREE_DAYS);
    assertEquals(3, texts("day-heading-text").size());
    show(CommandId.SHOW_DAY);

    // A day without anything keeps a place for what has no time, where the cursor is seen.
    for (int i = 0; i < 4; i++) {
      show(CommandId.GO_FORWARD);
    }
    assertEquals("Sunday 6 December 2026", text(".page-title"));
    assertTrue(texts("lane-name").contains("All day"));
    assertTrue(
        fx(() ->
            scene.lookup(".day-heading:unnamed:cursor") instanceof Region day
                && EntryWindow.isInSight(day)
                && day.getHeight() > 0));

    layout(CommandId.LAYOUT_PANES, Layout.PANES);
    awaitPage();
    assertEquals(List.of("Sunday 6 December 2026"), texts("day-heading-text"));
  }

  /** The box of a task is that of a page: its last style, and whether its text is struck. */
  private static List<String> drawn(CheckBox task) {
    Node box = task.lookup(".page-box");
    assertEquals(
        box.getStyleClass().contains("page-box-checked"), box.lookup(".icon") != null, "the mark");
    return List.of(
        box.getStyleClass().getLast(),
        Boolean.toString(((Text) task.lookup(".text")).isStrikethrough()));
  }

  private List<String> tasks() {
    return fx(() ->
        inSight()
            .filter(CheckBox.class::isInstance)
            .map(box -> ((CheckBox) box).getText())
            .toList());
  }

  @Test
  void thePanelFollowsTheSelection() {
    open();
    select("Visit of the building site");
    assertEquals("", text(".agenda-when"));
    assertEquals(
        List.of("Scheduled Wednesday 2 December 2026 9:30–11:00"), texts("page-date"), "once");
    assertEquals(List.of("Way to the yard", "Height of the rails", "Measure the kitchen"), tasks());
    assertTrue(fx(() -> task("Way to the yard").isSelected()));
    assertEquals(List.of("page-box-checked", "true"), fx(() -> drawn(task("Way to the yard"))));
    assertEquals(List.of("page-box", "false"), fx(() -> drawn(task("Height of the rails"))));
    HeadlessFx.waitUntil("links", () -> texts("page-link").size() == 3);
    assertEquals(
        List.of("Choose the tiles", "The roof", "Plan of the lake room"), texts("page-link"));
    assertEquals("house.org", text(".status-file"));

    show(CommandId.SHOW_DAY);
    assertEquals("Visit of the building site", fx(() -> shown(page())), "the same in the day");
    show(CommandId.SHOW_WEEK);
    assertEquals("Visit of the building site", fx(() -> shown(page())));

    select("Call the carpenter");
    assertEquals(List.of(), tasks());
    assertEquals(List.of(), texts("page-link"));

    // A day without anything selected.
    HeadlessFx.run(() -> workbench.calendar().requestFocus());
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    awaitPage();
    assertEquals("Note of Saturday 5 December 2026", text(".agenda-when"));
    assertEquals(List.of("Create the Note"), texts("primary-button"));
    assertEquals("", text(".status-file"));
  }

  @Test
  void tasksAreCheckedThroughTheGate() {
    open();
    select("Visit of the building site");
    HeadlessFx.click(scene, () -> task("Height of the rails"));
    awaitText(house, "- [X] Height of the rails");
    HeadlessFx.waitUntil("shown", () -> fx(() -> task("Height of the rails").isSelected()));
    HeadlessFx.click(scene, () -> task("Measure the kitchen"));
    awaitText(house, "*** DONE Measure the kitchen");
    HeadlessFx.waitUntil("shown", () -> fx(() -> task("Measure the kitchen").isSelected()));
    assertEquals("Visit of the building site", fx(() -> shown(page())));

    // The arrows go through the tasks; the keyboard stays where it is.
    assertTrue(fx(() -> task("Measure the kitchen").isFocused()));
    type(KeyCode.HOME);
    assertTrue(fx(() -> task("Way to the yard").isFocused()));
    type(KeyCode.SPACE);
    awaitText(house, "- [ ] Way to the yard");
    HeadlessFx.waitUntil("shown", () -> fx(() -> !task("Way to the yard").isSelected()));
    assertTrue(fx(() -> task("Way to the yard").isFocused()));
    type(KeyCode.DOWN);
    assertTrue(fx(() -> task("Height of the rails").isFocused()));
  }

  @Test
  void aRefusedWriteLeavesTheTaskAsTheFileIs() {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    open();
    select("Visit of the building site");
    HeadlessFx.click(scene, () -> task("Height of the rails"));
    HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());
    awaitPage();
    assertEquals(HOUSE, files.read(house));
    assertFalse(fx(() -> task("Height of the rails").isSelected()));
  }

  @Test
  void aPageOpensFromThePanel() {
    open();
    select("Visit of the building site");
    HeadlessFx.click(
        scene,
        () ->
            inSight()
                .filter(
                    node -> node instanceof ButtonBase link && "The roof".equals(link.getText()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil("there", () -> "roof.org".equals(text(".status-file")));
  }

  private Optional<Node> toWiki() {
    return fx(
        () -> inSight().filter(node -> node.getStyleClass().contains("part-button")).findFirst());
  }

  @Test
  void theHeadingOfThePagesOpensTheFirstNoteInTheWiki() {
    open();
    select("Call the carpenter");
    assertEquals(Optional.empty(), toWiki(), "there is no page");

    select("Visit of the building site");
    HeadlessFx.waitUntil("links", () -> texts("page-link").size() == 3);
    HeadlessFx.awaitLayout(scene);
    Node button = toWiki().orElseThrow();
    assertEquals("Open in the Wiki", fx(button::getAccessibleText));
    Bounds at = fx(() -> button.localToScene(button.getLayoutBounds()));
    Bounds heading =
        fx(() -> {
          Node title = button.getParent().getChildrenUnmodifiable().getFirst();
          return title.localToScene(title.getLayoutBounds());
        });
    assertTrue(at.getMinX() >= heading.getMaxX(), "beside the heading");
    HeadlessFx.click(scene, () -> button);
    // The first page of the list is an entry of a file that is no note.
    HeadlessFx.waitUntil(
        "note",
        () ->
            fx(() ->
                workbench.wikiView().getScene() != null
                    && workbench
                        .wikiView()
                        .file()
                        .equals(Optional.of(files.root().resolve("notes/roof.org")))));
  }

  /** Nothing in the list is a note, and neither is what is selected. */
  @Test
  void theHeadingOfThePagesOpensTheListWithoutANote() {
    files.write(
        "work.org", "* Plank\n<2026-12-01 Tue 14:00-17:00>\nFor the [[*Gate][gate]].\n* Gate\n");
    open();
    select("Plank");
    HeadlessFx.waitUntil("links", () -> texts("page-link").equals(List.of("Gate")));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(scene, () -> toWiki().orElseThrow());
    HeadlessFx.waitUntil("wiki", () -> fx(() -> isInWindow(workbench.wikiView())));
    assertEquals(Optional.empty(), fx(() -> workbench.wikiView().file()));
  }

  private static boolean isInWindow(Node node) {
    return node.getScene() != null && EntryWindow.isInSight(node);
  }

  @Test
  void theEditorTakesThePanelAndGivesItBack() {
    open();
    select("Call the carpenter");
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> isEditing(page()));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), texts("part-title"), "it has the panel for itself");
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendar().lines())));
    write("About the stairs. ");
    type(KeyCode.ESCAPE);
    awaitText(house, "About the stairs.");
    HeadlessFx.waitUntil("page", () -> fx(() -> !page().pane().isEditor()));
    assertEquals("Call the carpenter", fx(() -> shown(page())));
    assertTrue(isWithin(page().pane()));

    // Enter on the panel, then on to another entry: what is typed is saved first.
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("editor", () -> isEditing(page()));
    write("And the door. ");
    HeadlessFx.click(scene, () -> chip("Order the wood"));
    awaitText(house, "And the door.");
    HeadlessFx.waitUntil("page", () -> "Order the wood".equals(fx(() -> shown(page()))));
    assertFalse(fx(() -> workbench.notes().isOpen()));
  }

  @Test
  void whatCannotBeSavedStaysInTheEditor() {
    open();
    select("Call the carpenter");
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> isEditing(page()));
    write("About the stairs. ");
    files.edit(
        house,
        "SCHEDULED: <2026-12-02 Wed 14:00>\n",
        "SCHEDULED: <2026-12-02 Wed 14:00>\nBy hand.\n");
    files.refresh(session, house);
    HeadlessFx.waitUntil("conflict", () -> text(".status-text").startsWith("Not saved: "));
    HeadlessFx.click(scene, () -> chip("Order the wood"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> page().pane().isEditor()));
    assertEquals("About the stairs.", fx(() -> workbench.notes().editor().text()).strip());
    assertTrue(files.read(house).contains("By hand."));
    assertFalse(files.read(house).contains("About the stairs."));
  }

  @Test
  void aNoteIsCreatedFromThePanel() {
    open();
    HeadlessFx.run(() -> workbench.calendar().requestFocus());
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    awaitPage();
    Path missing = files.root().resolve("days/2026-12-05.org");
    assertFalse(Files.exists(missing));
    HeadlessFx.click(scene, () -> scene.lookup(".agenda-panel .primary-button"));
    HeadlessFx.waitUntil("made", () -> FileLook.isThere(missing));
    HeadlessFx.waitUntil("editor", () -> isEditing(page()));
    assertEquals("2026-12-05.org", text(".status-file"));
  }

  @Test
  void theHeightOfThePanelAndTheZoomAreKept() {
    open();
    double before = fx(() -> ((Labeled) scene.lookup(".agenda-when")).localToScene(0, 0).getY());
    HeadlessFx.run(() -> page().divider().requestFocus());
    type(KeyCode.UP, KeyCode.UP);
    assertTrue(fx(() -> scene.lookup(".agenda-when").localToScene(0, 0).getY()) < before, "higher");
    OptionalDouble height = fx(() -> window.state().calendar().panel());
    assertTrue(height.isPresent());

    assertEquals("100 %", zoom());
    run(CommandId.ZOOM_IN);
    assertEquals("125 %", zoom());
    assertEquals(new CalendarSizes(height, 1, 1.25), fx(() -> window.state().calendar()));
    show(CommandId.SHOW_DAY);
    assertEquals("100 %", zoom());
    run(CommandId.ZOOM_OUT);
    assertEquals("80 %", zoom());
    show(CommandId.SHOW_MONTH);
    assertEquals("", zoom());
    assertTrue(fx(() -> window.commands().get(CommandId.ZOOM_IN).disabled().get()));

    initial = fx(() -> window.state());
    HeadlessFx.run(window.stage()::hide);
    open(1000, 700);
    show(CommandId.SHOW_WEEK);
    assertEquals("125 %", zoom());
    assertEquals(height, fx(() -> window.state().calendar().panel()));
    run(CommandId.RESET_ZOOM);
    assertEquals("100 %", zoom());
  }

  private String zoom() {
    HeadlessFx.awaitLayout(scene);
    return texts("zoom-value").stream().findFirst().orElse("");
  }

  @Test
  void theOtherLayoutsHaveTheCalendarAsBefore() {
    open();
    select("Call the carpenter");
    layout(CommandId.LAYOUT_PANES, Layout.PANES);
    awaitPage();
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendar().grid())));
    assertFalse(fx(() -> page().hasPane()));
    assertFalse(fx(() -> EntryWindow.isInSight(page().pane())));
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendarNote())));
    assertEquals("", zoom());
    layout(CommandId.LAYOUT_JOURNAL, Layout.JOURNAL);
    awaitPage();
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendar().lines())));
    assertTrue(fx(() -> page().hasPane()));
  }

  @Test
  void theTextThatIsTypedStaysWithTheLayout() {
    open();
    select("Call the carpenter");
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> isEditing(page()));
    write("About the stairs. ");
    layout(CommandId.LAYOUT_PANES, Layout.PANES);
    assertTrue(fx(() -> scene.lookup(".window-header") != null));
    assertEquals("About the stairs.", fx(() -> workbench.notes().editor().text()).strip());
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.notes().node())));
  }

  // --- The month and the day that is open --------------------------------------

  private void openMonth() {
    open();
    show(CommandId.SHOW_MONTH);
  }

  private DayBand band() {
    return fx(() -> workbench.openedBand().orElseThrow());
  }

  /** The titles of the lines of a day, whether they are scrolled into sight or not. */
  private List<String> lines(Node of) {
    return fx(() ->
        EntryWindow.all(of)
            .filter(node -> node.getStyleClass().contains("journal-row"))
            .map(AgendaPageTest::titleOf)
            .toList());
  }

  private static String titleOf(Node line) {
    return ((Text) line.lookup(".journal-row-title")).getText();
  }

  private Optional<LocalDate> opened() {
    return fx(() -> workbench.calendar().month().openedDayProperty().get());
  }

  private void openDay(LocalDate day) {
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(day);
      workbench.calendar().requestFocus();
    });
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("open", () -> opened().equals(Optional.of(day)));
    awaitPage();
  }

  /** Only the month of this layout joins the days of an entry. */
  @Test
  void anEntryOfSeveralDaysIsABarThatOpensTheDayUnderThePointer() {
    files.write("trip.org", "* Walk along the coast\n<2026-12-08 Tue>--<2026-12-11 Fri>\n");
    openMonth();
    assertEquals(
        1,
        fx(() ->
            workbench.calendar().month().lookupAll(".month-bar").stream()
                .filter(EntryWindow::isInSight)
                .count()));
    LocalDate day = LocalDate.of(2026, 12, 10);
    HeadlessFx.click(
        scene,
        () ->
            workbench.calendar().month().lookupAll(".month-cell > .entry-chip").stream()
                .filter(EntryWindow::isInSight)
                .filter(chip -> chip.getAccessibleText().contains("3/4"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil("open", () -> opened().equals(Optional.of(day)));
    awaitPage();
    assertEquals(
        "Walk along the coast",
        fx(() ->
            workbench.calendar().month().selectionProperty().get().item().orElseThrow().title()));
  }

  @Test
  void aDayOpensAndClosesByKeys() {
    openMonth();
    openDay(TODAY);
    assertEquals(
        List.of(
            "Visit of the building site",
            "Call the carpenter",
            "Compare the quotes of the painters"),
        lines(band().node()));
    assertEquals("2026-12-02.org", fx(() -> shown(band().pane().shownProperty().get())));
    HeadlessFx.waitUntil("links", () -> texts("page-link").size() == 4);
    assertEquals(
        List.of("Choose the tiles", "Plan of the lake room", "The garden", "The roof"),
        texts("page-link").stream().sorted().toList());

    openDay(TODAY.plusDays(1));
    assertEquals(List.of("Reading group"), lines(band().node()));
    type(KeyCode.ESCAPE);
    assertEquals(Optional.empty(), opened());
    assertTrue(fx(() -> workbench.openedBand().isEmpty()));

    openDay(TODAY);
    show(CommandId.GO_FORWARD);
    assertEquals(Optional.empty(), opened(), "another month");
  }

  @Test
  void theNoteOfTheDayIsInTheBandAndNotOverTheMonth() {
    openMonth();
    assertFalse(fx(() -> EntryWindow.isInSight(workbench.calendarNote())));
    openDay(TODAY);
    assertFalse(fx(() -> EntryWindow.isInSight(workbench.calendarNote())));
    assertFalse(fx(() -> window.commands().get(CommandId.SHOW_DAY_NOTE).disabled().get()));
    layout(CommandId.LAYOUT_PANES, Layout.PANES);
    awaitPage();
    assertTrue(fx(() -> EntryWindow.isInSight(workbench.calendarNote())));
  }

  /** One rule says what the mark of an entry is, on both pages. */
  @Test
  void theLinesOfTheBandHaveTheMarksOfTheJournal() {
    files.write("due.org", DUE);
    preferences("");
    open(1000, 900);
    List<List<String>> journal = marks(workbench.journalView());
    assertEquals(8, journal.size());
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    Snapshots.save("agenda-band-marks", scene);
    List<List<String>> lines = marks(band().node());
    assertEquals(journal, lines);
    assertTrue(lines.contains(List.of("Oil the gate", "day-mark-box", "")), "" + lines);
    assertEquals(
        List.of("overdue", "soon"),
        lines.stream().map(List::getLast).filter(text -> !text.isEmpty()).sorted().toList());
  }

  @Test
  void theBandMarksWhatIsUnderWayToday() {
    openMonth();
    openDay(TODAY);
    assertEquals(List.of("Visit of the building site"), underWay());
    openDay(TODAY.plusDays(1));
    assertEquals(List.of(), underWay());
  }

  /** What has the dot of now, which is what a screen reader says of it. */
  private List<String> underWay() {
    return fx(() -> {
      List<Node> lines =
          EntryWindow.all(band().node())
              .filter(node -> node.getStyleClass().contains("journal-row"))
              .toList();
      lines.forEach(line ->
          assertEquals(
              line.lookup(".day-mark-now") != null,
              line.getAccessibleText().contains(messages.text("journal.under-way"))));
      return lines.stream()
          .filter(line -> line.lookup(".day-mark-now") != null)
          .map(line -> ((Text) line.lookup(".journal-row-title")).getText())
          .toList();
    });
  }

  /**
   * The title of each line, the last style of its mark, and the tone of the sign of why it is
   * there.
   */
  private List<List<String>> marks(Node of) {
    return fx(() ->
        EntryWindow.all(of)
            .filter(node -> node.getStyleClass().contains("journal-row"))
            .map(node -> {
              Node due = node.lookup(".journal-row-sign");
              return List.of(
                  ((Text) node.lookup(".journal-row-title")).getText(),
                  node.lookup(".day-mark").getStyleClass().getLast(),
                  due == null
                      ? ""
                      : due.getPseudoClassStates().stream()
                          .map(PseudoClass::getPseudoClassName)
                          .filter(Set.of("soon", "overdue")::contains)
                          .collect(Collectors.joining()));
            })
            .toList());
  }

  @Test
  void theLineUnderTheMonthNamesTheNoteOfTheOpenDay() {
    openMonth();
    assertEquals("", text(".status-file"));
    openDay(TODAY);
    assertEquals("2026-12-02.org", text(".status-file"));
    assertEquals("Saved", text(".status-text"));
    openDay(TODAY.plusDays(1));
    assertEquals("", text(".status-file"), "it has no note");
    assertEquals("", text(".status-text"));
    openDay(TODAY);
    assertEquals("2026-12-02.org", text(".status-file"));
    type(KeyCode.ESCAPE);
    assertEquals("", text(".status-file"));
    assertEquals("", text(".status-text"));
  }

  @Test
  void theBandHasTheHeightOfItsContentUpToItsLimit() {
    files.write("days/2026-12-03.org", "Rain.\n");
    files.write("days/2026-12-04.org", "A line of the note.\n\n".repeat(40));
    openMonth();
    double most =
        fx(() ->
            0.45
                * (workbench.calendar().month().getHeight()
                    - scene.lookup(".month-cell").getLayoutY()));
    double few = heightOfBand(TODAY.plusDays(1));
    double usual = heightOfBand(TODAY);
    double many = heightOfBand(TODAY.plusDays(2));
    assertTrue(few < usual, few + " " + usual);
    assertTrue(usual < many, usual + " " + many);
    // With its margins.
    assertEquals(
        most, fx(() -> band().node().getParent().getLayoutBounds().getHeight()), 2, "the limit");
    assertTrue(
        fx(() -> band().pane().lookup(".scroll-bar") instanceof ScrollBar bar && bar.isVisible()));
  }

  /** Opens a day and returns the height that it has from the start. */
  private double heightOfBand(LocalDate day) {
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(day);
      workbench.calendar().requestFocus();
    });
    List<Double> seen = new ArrayList<>();
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.run(() ->
        band().node().heightProperty().addListener((_, _, now) -> seen.add(now.doubleValue())));
    HeadlessFx.waitUntil("open", () -> opened().equals(Optional.of(day)));
    awaitPage();
    awaitPage();
    assertEquals(1, fx(() -> seen.size()), "it does not jump: " + seen);
    return seen.getFirst();
  }

  @Test
  void aDayOpensAndClosesByThePointer() {
    openMonth();
    openDay(TODAY);
    HeadlessFx.click(scene, () -> scene.lookup(".band-close"));
    assertEquals(Optional.empty(), opened());
    assertTrue(fx(() -> workbench.calendar().month().isFocused()));
  }

  /** The first click opens the day, the second one asks for an entry on it: the band stays. */
  @Test
  void aDoubleClickOpensTheDayOnceAndAsksForAnEntry() {
    openMonth();
    List<Optional<LocalDate>> seen = new ArrayList<>();
    HeadlessFx.run(() ->
        workbench.calendar().month().openedDayProperty().addListener((_, _, now) -> seen.add(now)));
    clickOn(TODAY.plusDays(4), 1);
    clickOn(TODAY.plusDays(4), 2);
    HeadlessFx.waitUntil("sheet", () -> window.sheets().openProperty().get());
    HeadlessFx.waitUntil("open", () -> opened().equals(Optional.of(TODAY.plusDays(4))));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(Optional.of(TODAY.plusDays(4))), fx(() -> List.copyOf(seen)));
  }

  /** Clicks on the empty part of a day of the first week, with the events of a real click. */
  private void clickOn(LocalDate day, int count) {
    HeadlessFx.run(() -> {
      Node cell =
          workbench.calendar().month().lookupAll(".month-cell").stream()
              .filter(node -> node.getLayoutY() < 60)
              .sorted(Comparator.comparing(Node::getLayoutX))
              .toList()
              .get(day.getDayOfWeek().getValue() - 1);
      Bounds bounds = cell.localToScene(cell.getLayoutBounds());
      Point2D at = new Point2D(bounds.getCenterX(), bounds.getMaxY() - 4);
      Point2D screen = scene.getRoot().localToScreen(at);
      for (var type :
          List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
        Event.fireEvent(
            cell,
            new MouseEvent(
                type,
                at.getX(),
                at.getY(),
                screen.getX(),
                screen.getY(),
                MouseButton.PRIMARY,
                count,
                false,
                false,
                false,
                false,
                type == MouseEvent.MOUSE_PRESSED,
                false,
                false,
                true,
                false,
                true,
                new PickResult(cell, at.getX(), at.getY())));
      }
    });
    HeadlessFx.awaitLayout(scene);
  }

  @Test
  void aLineOfTheDayGoesToTheJournal() {
    openMonth();
    openDay(TODAY);
    HeadlessFx.click(
        scene,
        () ->
            inSight()
                .filter(node ->
                    node.getStyleClass().contains("journal-row")
                        && titleOf(node).equals("Call the carpenter"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil(
        "journal", () -> "Call the carpenter".equals(fx(() -> shown(workbench.journalView()))));
    show(CommandId.SHOW_AGENDA);
    assertEquals(Optional.of(TODAY), opened(), "it is still open");
  }

  @Test
  void theNoteOfTheDayIsCheckedInPlaceAndEditedInTheJournal() {
    openMonth();
    openDay(TODAY);
    HeadlessFx.click(
        scene,
        () ->
            band().pane().lookupAll(".page-box").stream()
                .filter(box -> box.getAccessibleText().startsWith("Ask who"))
                .findFirst()
                .orElseThrow());
    awaitText(note, "- [X] Ask who lends");
    assertEquals(Optional.of(TODAY), opened());
    HeadlessFx.run(() -> band().pane().focusPage());
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("editor", () -> isEditing(workbench.journalView()));
    assertEquals("2026-12-02.org", text(".status-file"));
  }

  // --- The keyboard, screen readers ------------------------------------------------------------

  @Test
  void thePageHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    // Short enough for the line above the month, which cuts what is longer.
    files.write(
        "days/2026-12-02.org", "Frost.\n- [ ] Ask about a [[file:../notes/garden.org][digger]]\n");
    open();
    audit("week without an entry", audit);
    select("Visit of the building site");
    audit("week with an entry", audit);
    show(CommandId.SHOW_DAY);
    audit("day", audit);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    audit("month with a day open", audit);
    openDay(TODAY.plusDays(1));
    audit("month with a day without a note", audit);
    AccessibilityBaseline.check("agenda-page", audit);
  }

  private void audit(String name, AccessibilityAudit audit) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames(name, scene.getRoot());
      audit.readSizes(name, scene.getRoot());
    });
    audit.measure(name, scene, scene::getRoot);
    audit.walk(name, scene, scene::getRoot);
  }

  // --- To be looked at -------------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH"})
  void images(double width, Language language) {
    messages = Messages.load(language);
    files.write("due.org", DUE);
    preferences("");
    open(width, 700);
    show(CommandId.SHOW_AGENDA);
    String name = "agenda-" + (int) width + "-" + language.name().toLowerCase(Locale.ROOT);
    Snapshots.save(name + "-week", scene);
    select("Visit of the building site");
    Snapshots.save(name + "-week-entry", scene);
    show(CommandId.SHOW_DAY);
    Snapshots.save(name + "-day", scene);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    Snapshots.save(name + "-month", scene);
  }

  /** What a day that opens changes is not to be seen until one does. */
  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void imagesOfAMonthWithoutADayOpen(int width, Language language) {
    messages = Messages.load(language);
    files.write("due.org", DUE);
    files.write("trip.org", "* Walk along the coast\n<2026-12-08 Tue>--<2026-12-11 Fri>\n");
    open(width);
    show(CommandId.SHOW_MONTH);
    assertEquals(Optional.empty(), opened());
    Snapshots.save(
        "agenda-month-closed-"
            + width
            + "-"
            + language.name().substring(0, 2).toLowerCase(Locale.ROOT),
        scene);
  }

  private void open(int width) {
    preferences("");
    open(width, 700);
    show(CommandId.SHOW_AGENDA);
  }
}
