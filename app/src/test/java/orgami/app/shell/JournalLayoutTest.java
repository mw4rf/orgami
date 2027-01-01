package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.calendar.Period;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.app.views.CalendarPage;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** The window with the tabs, which is the one that the preferences ask for by saying nothing. */
@ExtendWith(HeadlessFx.class)
class JournalLayoutTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented. */
  private static final String NOTE =
      """
      #+title: 2026-12-02
      The ground was frozen this morning, and the birds were at the feeder before the sun was up.

      * Garden club
      - The pond gets a shallow side for the frogs, see [[file:../notes/pond.org][the pond]].
      - [ ] Ask who lends a small digger
      - [X] Thank the library for the room

      * Evening
      Soup, and an early night.
      """;

  private static final String POND =
      """
      #+title: The pond
      What was decided, and what is still open.
      * Shape
      A long side to the south.
      * TODO Choose the plants :garden:
      * Neighbours
      They would like to help.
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
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:40:00Z"), ZoneOffset.UTC);
    files.write("house.org", LayoutImagesTest.HOUSE);
    files.write("days/2026-12-02.org", NOTE);
    files.write("notes/pond.org", POND);
    files.write("notes/birds.org", "#+title: Birds at the feeder\n* Robin\n* Wren\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String ui, boolean daily) {
    files.preferences(
        "[ui]\n"
            + ui
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + (daily ? "" : "mode = \"off\"\n")
            + "[[todo.sequence]]\nactive = [\"TODO\", \"WAIT\"]\ndone = [\"DONE\"]\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
  }

  private void open(WindowState state, double width, double height) {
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
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void open() {
    preferences("", true);
    open(WindowState.DEFAULT, 1000, 700);
    awaitNote();
  }

  private static boolean isInSight(Node node) {
    return node != null && node.getScene() != null && EntryWindow.isInSight(node);
  }

  private Command command(CommandId id) {
    return window.commands().get(id);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !command(id).disabled().get());
    HeadlessFx.run(command(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null && list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitJournal() {
    HeadlessFx.waitUntil(
        "journal", () -> isInSight(workbench.journalView()) && workbench.journalView().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitNote() {
    awaitJournal();
    HeadlessFx.waitUntil("note", () -> "2026-12-02.org".equals(text(".status-file")));
    awaitJournal();
  }

  /** The day of the Journal, as its page says it. */
  private String day() {
    return text(".day-column-weekday")
        + " "
        + text(".day-column-number")
        + " "
        + text(".day-column-month");
  }

  private void awaitCalendar(Period.Kind kind) {
    HeadlessFx.waitUntil(
        "calendar",
        () ->
            workbench.calendar().node().getScene() != null
                && workbench.calendar().kind() == kind
                && workbench.calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitOutline() {
    awaitList(workbench.outline().outline().list());
  }

  /** The tabs that are marked, by their words. */
  private List<String> current() {
    return fx(() ->
        ((TopBar) scene.lookup(".top-bar"))
            .tabButtons().stream().filter(ToggleButton::isSelected).map(Labeled::getText).toList());
  }

  private Label label(String type) {
    return fx(() -> (Label) scene.lookup(type));
  }

  private String text(String type) {
    Label label = label(type);
    return fx(() -> isInSight(label) ? label.getText() : "");
  }

  private Bounds boundsOf(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  private void write(Layout layout) {
    String text = files.read(files.preferencesFile()).replaceAll("(?m)^layout = .*\n", "");
    files.preferences(text.replace("[ui]\n", "[ui]\nlayout = \"" + layout.word() + "\"\n"));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(scene);
  }

  // --- The window --------------------------------------------------------------

  @Test
  void withoutTheKeyTheWindowOpensOnTheJournalOfToday() {
    preferences("", true);
    WindowState first = WindowState.DEFAULT;
    // Whatever was shown last.
    open(
        new WindowState(
            first.width(),
            first.height(),
            first.position(),
            first.fullScreen(),
            first.panes(),
            first.sidebarGroups(),
            Optional.of(new WindowState.ShownFile(files.root().resolve("house.org"))),
            first.captured(),
            first.closedEntries(),
            first.systemEvents(),
            first.sidebarOrders(),
            first.entriesColumn(),
            first.tags()),
        1000,
        700);
    awaitNote();
    assertEquals(Layout.JOURNAL, session.stateProperty().get().preferences().ui().layout());
    assertEquals(List.of("Journal"), current());
    assertEquals("Wednesday 2 December 2026", day());
    assertEquals("2026-12-02.org", text(".status-file"));
    assertEquals("Saved", text(".status-text"));
    assertEquals(null, fx(() -> scene.lookup(".window-header")));
    assertFalse(fx(() -> scene.lookup(".sidebar-pane").isVisible()));
    assertFalse(fx(() -> scene.lookup(".inspector-pane").isVisible()));
    assertEquals(1000, fx(() -> ((Region) scene.lookup(".content-pane")).getWidth()));
  }

  @Test
  void withoutNotesOfDaysTheJournalHasTheLinesOfTheDayOnly() {
    preferences("", false);
    open(WindowState.DEFAULT, 1000, 700);
    awaitJournal();
    assertFalse(fx(() -> workbench.journalView().day().orElseThrow().entries().isEmpty()));
    assertEquals(List.of("Journal"), current());
    assertEquals("", text(".status-file"));
    assertEquals("", text(".status-text"));
    run(CommandId.SHOW_AGENDA);
    awaitCalendar(Period.Kind.WEEK);
    run(CommandId.SHOW_JOURNAL);
    awaitJournal();
    assertEquals(List.of("Journal"), current());
  }

  @Test
  void eachTabGoesToItsPageAndFollowsIt() {
    open();
    run(CommandId.SHOW_AGENDA);
    awaitCalendar(Period.Kind.WEEK);
    assertEquals(List.of("Agenda"), current());
    // The panel under the week has the note of the day.
    assertEquals("2026-12-02.org", text(".status-file"));

    run(CommandId.SHOW_MONTH);
    awaitCalendar(Period.Kind.MONTH);
    assertEquals(List.of("Agenda"), current());
    assertEquals("", text(".status-file"));

    run(CommandId.SHOW_WIKI);
    assertEquals(List.of("Wiki"), current());
    assertTrue(fx(() -> workbench.wikiView().getScene() != null));
    assertTrue(fx(() -> workbench.wikiView().file().isEmpty()), "no note yet");

    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("notes/pond.org")));
    awaitOutline();
    assertEquals(List.of("Wiki"), current());
    assertEquals("pond.org", text(".status-file"));
    assertEquals("", text(".status-text"));

    // No note, so of no tab.
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("house.org")));
    awaitOutline();
    assertEquals(List.of(), current());
    assertEquals("house.org", text(".status-file"));

    run(CommandId.SHOW_AGENDA);
    awaitCalendar(Period.Kind.MONTH);
    run(CommandId.SHOW_LINK_MAP);
    assertEquals(List.of("Wiki"), current());
    assertTrue(fx(() -> workbench.linkMap().node().getScene() != null));
    run(CommandId.SHOW_WIKI);
    HeadlessFx.waitUntil("page", () -> fx(() -> workbench.wikiView().isReady()));
    assertEquals(
        Optional.of(files.root().resolve("notes/pond.org")),
        fx(() -> workbench.wikiView().file()),
        "the note opened last");
    assertEquals("pond.org", text(".status-file"));

    run(CommandId.SHOW_DIAGNOSTICS);
    assertEquals(List.of(), current());
    run(CommandId.SHOW_JOURNAL);
    awaitNote();
    assertEquals(List.of("Journal"), current());
    run(CommandId.GO_BACK);
    awaitJournal();
    assertEquals("Wednesday 25 November 2026", day());
    assertEquals(List.of("Journal"), current());
    run(CommandId.SHOW_JOURNAL);
    awaitNote();
    assertEquals("Wednesday 2 December 2026", day());
  }

  @Test
  void theLineUnderThePageSaysWhatBecameOfTheText() {
    open();
    Path note = files.root().resolve("days/2026-12-02.org");
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.run(() ->
        Event.fireEvent(
            scene.getFocusOwner(),
            new KeyEvent(
                KeyEvent.KEY_TYPED, "x", "x", KeyCode.UNDEFINED, false, false, false, false)));
    HeadlessFx.waitUntil("modified", () -> "Modified".equals(text(".status-text")));
    files.edit(note, "Soup,", "Bread,");
    files.refresh(session, note);
    HeadlessFx.waitUntil("conflict", () -> text(".status-text").startsWith("Not saved: "));
  }

  @Test
  void aTabIsRefusedInTheOtherLayouts() {
    preferences("layout = \"panes\"\n", true);
    open(WindowState.DEFAULT, 1000, 700);
    for (Tab tab : Tab.values()) {
      assertTrue(fx(() -> command(tab.command()).disabled().get()));
      assertEquals(
          Optional.of("In the Journal layout only"),
          fx(() -> command(tab.command()).disabledReason()));
    }
    assertTrue(fx(() -> isInSight(scene.lookup(".window-header"))));
    assertEquals(null, fx(() -> scene.lookup(".top-bar")));

    write(Layout.JOURNAL);
    assertTrue(fx(() -> isInSight(scene.lookup(".top-bar"))));
    run(CommandId.SHOW_AGENDA);
    awaitCalendar(Period.Kind.WEEK);
    run(CommandId.SEARCH);
    // The page of the search gives its text to the field of the other layouts, in their words.
    HeadlessFx.run(() -> workbench.foundPage().field().setText(":garden:"));
    HeadlessFx.waitUntil("results", workbench.foundPage()::isReady);

    write(Layout.PANES);
    assertTrue(fx(() -> isInSight(scene.lookup(".window-header"))));
    assertTrue(fx(() -> isInSight(scene.lookup(".sidebar-pane"))));
    assertFalse(fx(() -> scene.getRoot().getStyleClass().contains("tabbed")));
    assertFalse(fx(() -> isInSight(scene.lookup(".page-head"))));
    assertEquals("", text(".status-file"));
    assertTrue(fx(() -> window.searchField().isFocused()));
    assertEquals("tag:garden", fx(() -> window.searchField().getText()));
    // The sidebar is at its place again.
    assertEquals(0, boundsOf(scene.lookup(".sidebar-pane")).getMinX());
  }

  /** What the page of the Journal is made of, and nothing else of the window. */
  private static final Pattern OF_JOURNAL =
      Pattern.compile(
          "journal-.*|stream-.*|period-(?!label).*|under-note.*|day-part.*|day-column.*|open-line.*|line-action"
              + "|writing-bar|hours-toggle|level-choice|page-head");

  /** Every key of the journal of a day with another value than the one at first. */
  private static final String JOURNAL_KEYS =
      """
      [ui.journal]
      parts = ["Bench", "late", "done"]
      under_way = "todo:TODO"
      scheduled_before_deadline = "late"
      done = ["note"]
      linked = []
      on_this_day = false
      stream_order = "oldest-first"
      [[ui.journal.section]]
      name = "Bench"
      query = "tag:bench"
      on = "every-day"
      [[property]]
      key = "Mood"
      """;

  /** The day has its page of before, whatever the preferences say of the one of the Journal. */
  @ParameterizedTest
  @EnumSource(names = "JOURNAL", mode = EnumSource.Mode.EXCLUDE)
  void theOtherLayoutsHaveNothingOfTheJournalOfADay(Layout layout) throws IOException {
    files.today = JournalDays.TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    JournalDays.write(files);
    String plain =
        "[ui]\nlayout = \""
            + layout.word()
            + "\"\n[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL;
    files.preferences(plain);
    boolean strip = layout == Layout.STRIP;
    open(WindowState.DEFAULT, strip ? 360 : 1000, 700);
    Snapshots.Images before = dayNote(layout + "-plain");

    files.preferences(
        JOURNAL_KEYS
            + plain.replace(
                "directory = \"days\"\n",
                "directory = \"days\"\ncarry_over = \"off\"\ncarry_over_days = 1\n"
                    + "properties = [\"Mood\"]\n"));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> !state.preferences().ui().journal().onThisDay());
    assertEquals(0, fx(() -> session.stateProperty().get().preferenceProblemCount()));
    Snapshots.Images after = dayNote(layout + "-keys");
    assertEquals(-1, Files.mismatch(before.light(), after.light()));
    assertEquals(-1, Files.mismatch(before.dark(), after.dark()));

    Map<String, List<CommandId>> refused =
        Map.of(
            "In the Journal layout only",
            List.of(
                CommandId.SHOW_JOURNAL_DAY,
                CommandId.SHOW_JOURNAL_WEEK,
                CommandId.SHOW_JOURNAL_MONTH,
                CommandId.SHOW_JOURNAL_YEAR,
                CommandId.SHOW_JOURNAL_ALL,
                CommandId.SEARCH_JOURNAL),
            "On the Journal page only",
            List.of(
                CommandId.SHOW_SMALL_MONTH,
                CommandId.EDIT_DAY_PROPERTIES,
                CommandId.LINK_TO_DAY_NOTE),
            "On the Journal page, with the part Schedule",
            List.of(CommandId.TOGGLE_JOURNAL_HOURS),
            "On the Journal and Wiki pages only",
            List.of(CommandId.PLACE_BACK, CommandId.PLACE_FORWARD));
    refused.forEach((reason, ids) ->
        ids.forEach(id -> {
          assertTrue(fx(() -> command(id).disabled().get()), id.toString());
          assertEquals(Optional.of(reason), fx(() -> command(id).disabledReason()), id.toString());
        }));
  }

  /** Shows the note of today with the list of its day, and nothing of the Journal around it. */
  private Snapshots.Images dayNote(String name) {
    run(CommandId.SHOW_DAY_NOTE);
    HeadlessFx.waitUntil("note", () -> isInSight(workbench.notes().node()));
    awaitList(workbench.dayPage().agenda().list());
    assertTrue(fx(() -> isInSight(workbench.dayPage().node())));
    assertEquals(null, fx(() -> workbench.journalView().getScene()));
    assertEquals(
        List.of(),
        fx(() ->
            EntryWindow.all(scene.getRoot())
                .flatMap(node -> node.getStyleClass().stream())
                .filter(style -> OF_JOURNAL.matcher(style).matches())
                .distinct()
                .toList()));
    return Snapshots.save("other-layout-" + name.toLowerCase(Locale.ROOT), scene);
  }

  // --- A layout that is given at the start ------------------------------------------

  @Test
  void aGivenLayoutIsStrongerThanTheFile() {
    preferences("layout = \"focus\"\n", true);
    files.layout = Optional.of(Layout.PLANNER);
    open(WindowState.DEFAULT, 1000, 700);
    assertEquals(Layout.PLANNER, session.stateProperty().get().preferences().ui().layout());
    for (CommandId id : LayoutActions.ALL) {
      assertTrue(fx(() -> command(id).disabled().get()));
      assertEquals(
          Optional.of("The layout was given at the start"), fx(() -> command(id).disabledReason()));
      assertEquals(id == CommandId.LAYOUT_PLANNER, fx(() -> command(id).checked().get()));
    }
    // A change of the file is followed, but for the layout.
    files.preferences(
        files
            .read(files.preferencesFile())
            .replace("layout = \"focus\"\n", "layout = \"strip\"\ntheme = \"dark\"\n"));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(
        session, state -> state.preferences().ui().theme() == InterfacePreferences.Theme.DARK);
    assertEquals(Layout.PLANNER, session.stateProperty().get().preferences().ui().layout());
    assertEquals(
        Arrangement.of(InterfacePreferences.DEFAULTS.with(Layout.PLANNER)),
        fx(() -> window.arrangementProperty().get()));
  }

  // --- The search, the drawer ---------------------------------------------------------

  @Test
  void theSearchIsAPageWithItsField() {
    open();
    Node row = fx(() -> window.searchField().getParent());
    TextField field = workbench.foundPage().field();
    run(CommandId.SEARCH);
    assertTrue(fx(() -> isInSight(field) && field.isFocused()));
    assertFalse(fx(row::isVisible), "there is one field");
    assertEquals(List.of(), current());
    assertFalse(fx(() -> isInSight(scene.lookup(".page-head"))));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNote();
    assertFalse(fx(() -> isInSight(field)), "nothing was typed");

    run(CommandId.SEARCH);
    HeadlessFx.run(() -> field.setText("todo:TODO"));
    HeadlessFx.waitUntil("results", workbench.foundPage()::isReady);
    assertEquals(List.of(), current());
    assertFalse(fx(row::isVisible));
    run(CommandId.SHOW_JOURNAL);
    awaitNote();
    assertFalse(fx(() -> isInSight(field)));
    // Another search starts with nothing.
    run(CommandId.SEARCH);
    assertEquals("", fx(field::getText));
  }

  @Test
  void theSidebarComesFromTheRight() {
    open();
    run(CommandId.TOGGLE_SIDEBAR);
    Region sidebar = fx(() -> (Region) scene.lookup(".sidebar-pane"));
    assertTrue(fx(sidebar::isVisible));
    assertEquals(1000, boundsOf(sidebar).getMaxX());
    assertTrue(boundsOf(sidebar).getMinX() > 500);
    HeadlessFx.awaitLayout(scene);
    SidebarLines.click(scene, "Today");
    awaitList(workbench.list().list());
    assertFalse(fx(sidebar::isVisible), "the choice of a view closes it");
    assertEquals(List.of(), current());
    assertSame(
        null,
        fx(() ->
            scene.lookup(".three-panes") instanceof ThreePanes p
                ? p.drawerProperty().get()
                : null));
  }

  @ParameterizedTest
  @CsvSource({
    "640, ENGLISH, 1.0, SYSTEM",
    "640, FRENCH, 1.0, SYSTEM",
    "640, FRENCH, 1.0, WIDE",
    "640, FRENCH, 1.3, SYSTEM",
    "1000, FRENCH, 1.3, WIDE"
  })
  void theBarHasRoomForItsButtons(double width, Language language, double scale, Typeface font) {
    messages = Messages.load(language);
    preferences("font_scale = " + scale + "\n", true);
    files.preferences(font.in(files.read(files.preferencesFile())));
    open(WindowState.DEFAULT, width, 700);
    awaitNote();
    run(CommandId.SHOW_AGENDA);
    awaitCalendar(Period.Kind.WEEK);
    HeadlessFx.awaitLayout(scene);
    double before = 0;
    for (Node part :
        fx(() -> List.copyOf(((TopBar) scene.lookup(".top-bar")).getChildrenUnmodifiable()))) {
      Bounds bounds = boundsOf(part);
      assertTrue(bounds.getMinX() >= before - 0.5, part + " is over the one before");
      before = bounds.getMaxX();
    }
    assertTrue(before <= width, "the bar ends in the window");
    for (String type : List.of(".top-bar-tab", ".page-steps")) {
      for (Node node : fx(() -> scene.getRoot().lookupAll(type))) {
        assertTrue(boundsOf(node).getMaxX() <= width, type);
      }
    }
    for (ToggleButton tab : fx(() -> ((TopBar) scene.lookup(".top-bar")).tabButtons())) {
      assertTrue(fx(() -> tab.getWidth() >= tab.prefWidth(-1) - 0.5), "no word is cut");
    }
    Snapshots.save(
        "journal-layout-fit-"
            + (int) width
            + "-"
            + language.name().toLowerCase(Locale.ROOT)
            + "-"
            + (int) (scale * 100)
            + "-"
            + font.name().toLowerCase(Locale.ROOT),
        scene);
  }

  // --- To be looked at -----------------------------------------------------------------

  @Test
  void images() {
    open();
    Snapshots.save("journal-layout-journal", scene);
    run(CommandId.SHOW_AGENDA);
    awaitCalendar(Period.Kind.WEEK);
    Snapshots.save("journal-layout-agenda", scene);
    run(CommandId.SHOW_MONTH);
    awaitCalendar(Period.Kind.MONTH);
    Snapshots.save("journal-layout-agenda-month", scene);
    run(CommandId.SHOW_LINK_MAP);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-layout-wiki-map", scene);
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("notes/pond.org")));
    awaitOutline();
    Snapshots.save("journal-layout-note-outline", scene);
    run(CommandId.TOGGLE_SIDEBAR);
    Snapshots.save("journal-layout-sidebar", scene);
    run(CommandId.TOGGLE_SIDEBAR);
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> workbench.foundPage().field().setText("todo:TODO"));
    HeadlessFx.waitUntil("results", workbench.foundPage()::isReady);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("journal-layout-search", scene);
  }
}
