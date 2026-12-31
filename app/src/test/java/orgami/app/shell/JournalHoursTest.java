package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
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
import orgami.app.calendar.TimeGridView;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalPage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.IconButtons;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.engine.preferences.InterfacePreferences;

/** The part Schedule of the Journal as hours, and the time blocks that are made there (M14-T14). */
@ExtendWith(HeadlessFx.class)
class JournalHoursTest {
  /** Invented. */
  private static final String YARD =
      """
      * TODO Mend the gate
      SCHEDULED: <2027-02-03 Wed 13:00-14:00>
      * TODO Sweep the yard
      SCHEDULED: <2027-02-03 Wed>
      * TODO Paint the fence
      SCHEDULED: <2027-02-01 Mon 08:00-09:30>
      """;

  private static final String NOTHING = "* Shed\n";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path yard;

  /** The key of the preferences for the parts, if there is one. */
  private String parts = "";

  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory.resolve("journal"));
    files.layout = Optional.empty();
    files.today = JournalDays.TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    yard = files.write("a.org", YARD);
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

  private void open(double width, String settings, WindowState state) {
    files.preferences(
        JournalDays.preferences(files, settings).replace("[ui.journal]\n", "[ui.journal]\n" + parts)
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
              state);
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

  /** Opens the window and has the hours shown. */
  private void open(String settings) {
    open(1000, settings, WindowState.DEFAULT);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private TimeGridView grid() {
    return page().hours().grid();
  }

  private boolean showsHours() {
    return fx(() -> EntryWindow.isInSight(grid()));
  }

  private void awaitPage() {
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
      HeadlessFx.awaitLayout(scene);
    }
  }

  private Command command(CommandId id) {
    return fx(() -> window.commands().get(id));
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !fx(() -> command(id).disabled().get()));
    HeadlessFx.run(() -> command(id).run());
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private static String title(Node line) {
    return ((Text) line.lookup(".journal-row-title")).getText();
  }

  private Node line(String title) {
    return fx(() ->
        page().lookupAll(".journal-row").stream()
            .filter(EntryWindow::isInSight)
            .filter(node -> title(node).equals(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no line " + title)));
  }

  private static List<Node> chips(Node grid, boolean ghosts) {
    return fx(() ->
        grid.lookupAll(".entry-chip").stream()
            .filter(EntryWindow::isInSight)
            .filter(node -> node.getStyleClass().contains("chip-ghost") == ghosts)
            .toList());
  }

  private static Node chip(Node grid, String title) {
    return chips(grid, false).stream()
        .filter(node -> fx(node::getAccessibleText).contains(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no bar " + title));
  }

  private String selected() {
    return fx(() ->
        workbench.selectedEntriesProperty().get().stream()
            .map(entry -> entry.title())
            .collect(Collectors.joining(" + ")));
  }

  private String cursor() {
    return fx(() -> grid().selectionProperty().get().row().map(row -> row.plainTitle()).orElse(""));
  }

  private String awaitChange(String before) {
    HeadlessFx.waitUntil("change", () -> !files.read(yard).equals(before));
    HeadlessFx.waitUntil("undo", () -> !fx(() -> command(CommandId.UNDO).disabled().get()));
    awaitPage();
    return files.read(yard);
  }

  private List<String> banners() {
    return fx(() -> window.banners().banners().stream().map(one -> one.text()).toList());
  }

  private static Point2D centre(Node node) {
    return fx(() -> {
      Bounds bounds = node.localToScene(node.getLayoutBounds());
      return new Point2D(bounds.getCenterX(), bounds.getCenterY());
    });
  }

  /** Returns the place of an hour in a grid of one day. */
  private static Point2D at(Node grid, double hour) {
    return fx(() -> {
      List<Node> lines =
          grid.lookupAll(".hour-line").stream()
              .sorted((a, b) -> Double.compare(a.getLayoutY(), b.getLayoutY()))
              .toList();
      double top = lines.getFirst().localToScene(0, 0).getY();
      double height = lines.get(2).getLayoutY() - lines.get(1).getLayoutY();
      Bounds bounds = lines.get(1).localToScene(lines.get(1).getLayoutBounds());
      return new Point2D(bounds.getCenterX(), top + hour * height);
    });
  }

  private static void mouse(
      EventType<MouseEvent> type, Node target, Point2D point, int count, boolean primary) {
    Scene scene = target.getScene();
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
              primary ? MouseButton.PRIMARY : MouseButton.NONE,
              count,
              false,
              false,
              false,
              false,
              primary && type != MouseEvent.MOUSE_RELEASED && type != MouseEvent.MOUSE_CLICKED,
              false,
              false,
              true,
              false,
              type != MouseEvent.MOUSE_DRAGGED,
              new PickResult(target, point.getX(), point.getY())));
    });
    HeadlessFx.awaitLayout(scene);
  }

  private static void mouse(EventType<MouseEvent> type, Node target, Point2D point) {
    mouse(type, target, point, 1, true);
  }

  private static void hold(Node node, Point2D from, Point2D to) {
    mouse(MouseEvent.MOUSE_MOVED, node, from, 0, false);
    mouse(MouseEvent.MOUSE_PRESSED, node, from);
    mouse(MouseEvent.MOUSE_DRAGGED, node, from.midpoint(to));
    mouse(MouseEvent.MOUSE_DRAGGED, node, to);
  }

  private static void drag(Node node, Point2D from, Point2D to) {
    hold(node, from, to);
    mouse(MouseEvent.MOUSE_RELEASED, node, to);
  }

  /** The end of a bar, by which it is stretched. */
  private static Point2D end(Node chip) {
    return fx(() -> {
      Bounds bounds = chip.localToScene(chip.getLayoutBounds());
      return new Point2D(bounds.getCenterX(), bounds.getMaxY() - 2);
    });
  }

  private static void withAlt(boolean shift, KeyCode key) {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      if (shift) {
        robot.keyPress(KeyCode.SHIFT);
      }
      robot.keyType(key);
      if (shift) {
        robot.keyRelease(KeyCode.SHIFT);
      }
      robot.keyRelease(KeyCode.ALT);
    });
  }

  /** A grid of one day in which something is moved, and the list beside it. */
  private interface Place {
    Node grid();

    Node line(String title);
  }

  /** Returns what the same gesture writes on the calendar of the same day. */
  private String onCalendar(String text, String settings, Consumer<Place> gesture) {
    TestWorkspace other = new TestWorkspace(directory.resolve("calendar"));
    try {
      other.today = files.today;
      other.clock = files.clock;
      EntryWindow at = EntryWindow.of(other, messages, text, settings);
      at.run(CommandId.SHOW_DAY);
      CalendarPage calendar = at.workbench.calendar();
      HeadlessFx.waitUntil(
          "calendar", () -> calendar.statusProperty().get() == CalendarPage.Status.READY);
      at.run(CommandId.TOGGLE_ENTRIES_COLUMN);
      AgendaListView column = at.workbench.column().page().list();
      awaitColumn(at, column);
      at.choose("Entries beside the calendar", "All");
      awaitColumn(at, column);
      gesture.accept(
          new Place() {
            @Override
            public Node grid() {
              return calendar.grid();
            }

            @Override
            public Node line(String title) {
              return fx(() ->
                  column.lookupAll(".entry-row").stream()
                      .filter(node -> node.isVisible() && node.getAccessibleText().contains(title))
                      .findFirst()
                      .orElseThrow(() -> new AssertionError("no row")));
            }
          });
      HeadlessFx.waitUntil("change", () -> !other.read(at.file).equals(text));
      return other.read(at.file);
    } finally {
      other.close();
    }
  }

  private static void awaitColumn(EntryWindow at, AgendaListView column) {
    HeadlessFx.waitUntil(
        "column", () -> column.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  private Place here() {
    return new Place() {
      @Override
      public Node grid() {
        return JournalHoursTest.this.grid();
      }

      @Override
      public Node line(String title) {
        return centreOf(JournalHoursTest.this.line(title));
      }

      private Node centreOf(Node line) {
        return fx(() -> line.lookup(".journal-row-title"));
      }
    };
  }

  // --- List or hours ---------------------------------------------------------

  private ToggleButton toggle() {
    return fx(() ->
        page().lookupAll(".hours-toggle").stream()
            .map(ToggleButton.class::cast)
            .findFirst()
            .orElseThrow(() -> new AssertionError("no toggle")));
  }

  @Test
  void theToggleAndTheCommandShowHoursOrTheList() {
    open(1000, "", WindowState.DEFAULT);
    assertFalse(showsHours());
    assertFalse(fx(() -> toggle().isSelected()));
    assertEquals("Hours of the day", fx(() -> toggle().getAccessibleText()));
    line("Mend the gate");

    HeadlessFx.run(() -> toggle().fire());
    awaitPage();
    assertTrue(showsHours());
    assertTrue(fx(() -> toggle().isSelected()));
    assertTrue(fx(() -> command(CommandId.TOGGLE_JOURNAL_HOURS).checked().get()));
    assertEquals(1, chips(grid(), false).size());
    line("Sweep the yard");

    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    assertFalse(showsHours());
    assertFalse(fx(() -> toggle().isSelected()));
    line("Mend the gate");

    run(CommandId.SHOW_WIKI);
    assertTrue(fx(() -> command(CommandId.TOGGLE_JOURNAL_HOURS).disabled().get()));
  }

  @Test
  void aDayWithoutATimeHasItsHoursAllTheSame() {
    files.write("a.org", NOTHING);
    open("");
    assertTrue(showsHours());
    assertEquals(0, chips(grid(), false).size());
    // Now is in sight.
    Point2D now = at(grid(), 11.4);
    Bounds bounds = fx(() -> grid().localToScene(grid().getLayoutBounds()));
    assertTrue(bounds.contains(now), "now");
  }

  /** Another day opens where its first entry is. */
  @Test
  void anotherDayOpensAtItsFirstEntry() {
    files.write("late.org", "* TODO Lock the door\nSCHEDULED: <2027-02-04 Thu 19:00-19:30>\n");
    open("");
    HeadlessFx.run(() -> grid().requestFocus());
    HeadlessFx.click(scene, () -> List.copyOf(page().lookupAll(".week-day")).get(3));
    HeadlessFx.awaitLayout(scene);
    awaitPage();
    Bounds bar =
        fx(() -> {
          Node node = chip(grid(), "Lock the door");
          return node.localToScene(node.getLayoutBounds());
        });
    assertTrue(fx(() -> grid().localToScene(grid().getLayoutBounds())).contains(bar));
  }

  private static Bounds inScene(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  /** The hour whose line is at the top of the grid, which has the name of the hour over it. */
  private double firstHour() {
    double top = inScene(fx(() -> grid().lookup(".grid-viewport"))).getMinY();
    double hour = at(grid(), 1).getY() - at(grid(), 0).getY();
    return Math.ceil((top - at(grid(), 0).getY()) / hour);
  }

  /** At the whole hour before what comes first, now or an entry: no entry is cut by the top. */
  @ParameterizedTest
  @CsvSource({"09:15-10:00, 9", "09:00-09:45, 9", "11:10-12:00, 11", "12:20-13:00, 11"})
  void todayOpensAtTheHourOfTheFirstEntryOrOfNow(String time, int hour) {
    files.write(
        "a.org",
        "* TODO Mend the gate\nSCHEDULED: <2027-02-03 Wed "
            + time
            + ">\n* TODO Hand in the plans\nDEADLINE: <2027-02-03 Wed>\n"
            + "* TODO Call the carpenter\nSCHEDULED: <2027-02-03 Wed 16:00-17:00>\n");
    open("");
    assertEquals(hour, firstHour());
    double top = inScene(fx(() -> grid().lookup(".grid-viewport"))).getMinY();
    assertTrue(inScene(chip(grid(), "Mend the gate")).getMinY() >= top, "the entry is whole");
  }

  private ScrollPane lines() {
    return fx(() -> (ScrollPane) page().lookup(".day-column-scroll"));
  }

  private void assertHeadInSight(String when) {
    Bounds head =
        inScene(
            fx(() ->
                page().lookupAll(".day-part-head").stream()
                    .filter(node -> node.getAccessibleText().contains("Schedule"))
                    .findFirst()
                    .orElseThrow()));
    Bounds lines = inScene(lines());
    assertTrue(
        head.getMinY() >= lines.getMinY() - 1 && head.getMaxY() <= lines.getMaxY() + 1,
        when + ": " + head + " in " + lines);
  }

  private void resize(double width, double height) {
    HeadlessFx.run(() -> {
      window.stage().setWidth(width);
      window.stage().setHeight(height);
    });
    awaitPage();
  }

  /** The hours come with the head of their part; then the user scrolls as he likes. */
  @Test
  void theHoursComeWithTheHeadOfTheirPart() {
    parts = "parts = [\"to-do\", \"schedule\", \"under-way\", \"done\"]\n";
    StringBuilder many = new StringBuilder(YARD);
    for (int day = 3; day <= 4; day++) {
      for (int i = 0; i < 12; i++) {
        many.append("* TODO Row ").append(i).append("\nSCHEDULED: <2027-02-0");
        many.append(day).append(day == 3 ? " Wed>\n" : " Thu>\n");
      }
    }
    many.append("* TODO Lock the door\nSCHEDULED: <2027-02-04 Thu 19:00-19:30>\n");
    files.write("a.org", many.toString());
    open(1000, "", WindowState.DEFAULT);
    resize(1000, 700);
    // With another line selected, far from there.
    HeadlessFx.click(scene, () -> line("Row 1"));
    awaitPage();
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    assertHeadInSight("shown");

    HeadlessFx.click(scene, () -> chip(grid(), "Mend the gate"));
    awaitPage();
    HeadlessFx.run(() -> page().focusLines());
    HeadlessFx.run(() -> lines().setVvalue(0));
    HeadlessFx.awaitLayout(scene);
    files.write("b.org", "* TODO Oil the hinges\nSCHEDULED: <2027-02-03 Wed>\n");
    session.refresh();
    HeadlessFx.waitUntil(
        "refreshed",
        () ->
            fx(() ->
                page().lookupAll(".journal-row-title").stream()
                    .anyMatch(node -> ((Text) node).getText().equals("Oil the hinges"))));
    awaitPage();
    assertEquals(0, fx(() -> lines().getVvalue()), "a refresh does not scroll");

    HeadlessFx.run(() -> page().days().requestFocus());
    type(KeyCode.RIGHT);
    awaitPage();
    assertEquals(JournalDays.TODAY.plusDays(1), fx(() -> page().day().orElseThrow().day()));
    assertTrue(showsHours());
    assertHeadInSight("another day");
  }

  private void wheel(double delta) {
    Point2D at = centre(grid());
    HeadlessFx.run(() ->
        Event.fireEvent(
            grid().lookup(".grid-viewport"),
            new ScrollEvent(
                ScrollEvent.SCROLL,
                at.getX(),
                at.getY(),
                at.getX(),
                at.getY(),
                false,
                false,
                false,
                false,
                false,
                false,
                0,
                delta,
                0,
                delta,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0,
                ScrollEvent.VerticalTextScrollUnits.NONE,
                0,
                0,
                new PickResult(grid(), at.getX(), at.getY()))));
    HeadlessFx.awaitLayout(scene);
  }

  private double hoursAt() {
    return fx(() ->
        grid().lookupAll(".scroll-bar").stream()
            .map(ScrollBar.class::cast)
            .mapToDouble(bar -> bar.getValue() / bar.getMax())
            .findFirst()
            .orElseThrow());
  }

  /** The wheel is for the hours as long as they can go on, then for the lines around them. */
  @Test
  void theWheelScrollsTheHoursThenTheLines() {
    JournalDays.write(files);
    open("");
    resize(1000, 700);
    double lines = fx(() -> lines().getVvalue());
    double before = hoursAt();
    wheel(-40);
    assertTrue(hoursAt() > before, "down");
    for (int i = 0; i < 60 && hoursAt() < 1; i++) {
      assertEquals(lines, fx(() -> lines().getVvalue()), "the lines wait");
      wheel(-120);
    }
    assertEquals(1, hoursAt());
    assertEquals(lines, fx(() -> lines().getVvalue()), "what reaches the end is still theirs");
    wheel(-60);
    assertTrue(fx(() -> lines().getVvalue()) > lines, "the lines go on");

    double low = fx(() -> lines().getVvalue());
    for (int i = 0; i < 60 && hoursAt() > 0; i++) {
      wheel(120);
      assertEquals(low, fx(() -> lines().getVvalue()), "the lines wait");
    }
    assertEquals(0, hoursAt());
    wheel(60);
    assertTrue(fx(() -> lines().getVvalue()) < low, "the lines go back");
  }

  /** The hours are not there until the other day is made: the keyboard waits in the lines. */
  @Test
  void theKeyboardStaysInTheDayWhenAnotherOneIsShown() {
    open("");
    HeadlessFx.run(() -> grid().requestFocus());
    run(CommandId.GO_FORWARD);
    awaitPage();
    assertTrue(showsHours());
    assertTrue(fx(() -> page().lookup(".journal-rows").isFocused()));
  }

  @Test
  void withoutThePartThereAreNoHours() {
    parts = "parts = [\"to-do\"]\n";
    open(1000, "", WindowState.DEFAULT);
    assertTrue(fx(() -> command(CommandId.TOGGLE_JOURNAL_HOURS).disabled().get()));
  }

  @Test
  void theChoiceIsKeptFromOneStartToTheNext() throws Exception {
    open("");
    Path data = Files.createDirectory(directory.resolve("kept"));
    WindowState kept = fx(() -> window.state());
    WindowState read;
    try (StateFile file = new StateFile(data)) {
      file.save(kept);
    }
    try (StateFile file = new StateFile(data)) {
      read = file.read();
    }
    assertTrue(read.journal().hours());
    hide();
    open(1000, "", read);
    assertTrue(showsHours());
    assertTrue(fx(() -> toggle().isSelected()));
  }

  @Test
  void theZoomIsThatOfTheHoursOfTheCalendar() {
    open("");
    double before = fx(() -> grid().zoomProperty().get());
    run(CommandId.ZOOM_IN);
    assertTrue(fx(() -> grid().zoomProperty().get()) > before);
    assertEquals(
        fx(() -> workbench.calendar().grid().zoomProperty().get()),
        fx(() -> grid().zoomProperty().get()));
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    assertTrue(fx(() -> command(CommandId.ZOOM_IN).disabled().get()));
  }

  // --- Time blocks -----------------------------------------------------------

  /** A line of another part gets the time that it gets on the calendar of the day. */
  @ParameterizedTest
  @CsvSource({
    "Sweep the yard, '', <2027-02-03 Wed 14:00-15:00>",
    "Paint the fence, '', <2027-02-03 Wed 14:00-15:30>",
    "Sweep the yard, 'calendar.gestures.drop_adds_end = false', <2027-02-03 Wed 14:00>"
  })
  void aDropWritesWhatItWritesOnTheCalendar(String title, String settings, String expected) {
    Consumer<Place> gesture =
        place -> {
          Node line = place.line(title);
          drag(line, centre(line), at(place.grid(), 14.05));
        };
    open(settings + "\n");
    gesture.accept(here());
    String dropped = awaitChange(YARD);
    assertTrue(dropped.contains("* TODO " + title + "\nSCHEDULED: " + expected), dropped);
    assertEquals(List.of(), banners());
    HeadlessFx.waitUntil("bar", () -> chips(grid(), false).size() == 2);
    assertEquals(dropped, onCalendar(YARD, settings + "\n", gesture));
  }

  @Test
  void aBarIsMovedAndStretchedAsOnTheCalendar() {
    open("");
    Consumer<Place> move =
        place -> {
          Node chip = chip(place.grid(), "Mend the gate");
          drag(
              chip,
              centre(chip),
              centre(chip).add(0, at(place.grid(), 1).getY() - at(place.grid(), 2).getY()));
        };
    Consumer<Place> stretch =
        place -> {
          Node chip = chip(place.grid(), "Mend the gate");
          drag(
              chip,
              end(chip),
              end(chip).add(0, at(place.grid(), 2).getY() - at(place.grid(), 1).getY()));
        };
    move.accept(here());
    String moved = awaitChange(YARD);
    assertTrue(moved.contains("<2027-02-03 Wed 12:00-13:00>"), moved);
    HeadlessFx.waitUntil("settled", () -> chips(grid(), true).isEmpty());
    stretch.accept(here());
    String longer = awaitChange(moved);
    assertTrue(longer.contains("<2027-02-03 Wed 12:00-14:00>"), longer);

    assertEquals(moved, onCalendar(YARD, "", move));
    assertEquals(longer, onCalendar(moved, "", stretch));
  }

  @Test
  void whereALineWouldBeIsShownAndEscapeOrAnotherPlaceChangeNothing() {
    open("");
    Node text = here().line("Sweep the yard");
    hold(text, centre(text), at(grid(), 14.05));
    assertEquals(1, chips(grid(), true).size());
    type(KeyCode.ESCAPE);
    assertEquals(0, chips(grid(), true).size());
    mouse(MouseEvent.MOUSE_RELEASED, text, at(grid(), 14.05));

    text = here().line("Sweep the yard");
    hold(text, centre(text), at(grid(), 14.05));
    Point2D away = centre(page().pane());
    mouse(MouseEvent.MOUSE_DRAGGED, text, away);
    assertEquals(0, chips(grid(), true).size());
    mouse(MouseEvent.MOUSE_RELEASED, text, away);

    // What is scrolled out of the lines is no place, though it goes on under the week.
    text = here().line("Sweep the yard");
    Point2D week = centre(fx(() -> page().lookup(".week-day")));
    hold(text, centre(text), new Point2D(at(grid(), 12).getX(), week.getY()));
    assertEquals(0, chips(grid(), true).size());
    type(KeyCode.ESCAPE);
    assertEquals(YARD, files.read(yard));
  }

  /** From far down, the hours come to the pointer. */
  @Test
  void theHoursComeIntoSightAtTheEdgeOfTheLines() {
    StringBuilder many = new StringBuilder(YARD);
    for (int i = 0; i < 40; i++) {
      many.append("* TODO Row ").append(i).append("\nSCHEDULED: <2027-02-03 Wed>\n");
    }
    files.write("a.org", many.toString());
    open("");
    Node last = here().line("Row 39");
    HeadlessFx.run(() -> page().reveal(last));
    HeadlessFx.awaitLayout(scene);
    Bounds lines =
        fx(() -> {
          Node scroll = page().lookup(".day-column-scroll");
          return scroll.localToScene(scroll.getLayoutBounds());
        });
    assertFalse(fx(() -> grid().localToScene(grid().getLayoutBounds())).intersects(lines));
    Point2D from = centre(last);
    hold(last, from, new Point2D(from.getX(), lines.getMinY() + 3));
    assertTrue(fx(() -> grid().localToScene(grid().getLayoutBounds())).intersects(lines));
    Point2D to = at(grid(), 14.05);
    mouse(MouseEvent.MOUSE_DRAGGED, last, to);
    mouse(MouseEvent.MOUSE_RELEASED, last, to);
    assertTrue(
        awaitChange(many.toString())
            .contains("* TODO Row 39\nSCHEDULED: <2027-02-03 Wed 14:00-15:00>"));
  }

  @Test
  void whatCannotMoveSaysWhy() {
    String text =
        "* TODO Wind the clock\nSCHEDULED: <2027-02-03 Wed 13:00-14:00 +1w>\n"
            + "* TODO Sweep the yard\nSCHEDULED: <2027-02-03 Wed>\n";
    yard = files.write("a.org", text);
    assertTrue(yard.toFile().setWritable(false));
    try {
      open("");
      Node bar = chip(grid(), "Wind the clock");
      drag(bar, centre(bar), centre(bar).add(0, 60));
      String why = notice();
      assertNotEquals("", why);
      assertEquals(why, noticeOnCalendar(text));
      Node line = here().line("Sweep the yard");
      drag(line, centre(line), at(grid(), 14.05));
      assertEquals(1, banners().size());
      assertEquals(text, files.read(yard));
    } finally {
      assertTrue(yard.toFile().setWritable(true));
    }
  }

  private String notice() {
    return notice(grid());
  }

  private static String notice(Node grid) {
    return fx(() ->
        grid.lookupAll(".grid-notice").stream()
            .filter(Node::isVisible)
            .map(node -> ((Labeled) node).getText())
            .collect(Collectors.joining()));
  }

  private String noticeOnCalendar(String text) {
    HeadlessFx.run(() -> command(CommandId.SHOW_DAY).run());
    CalendarPage calendar = workbench.calendar();
    HeadlessFx.waitUntil(
        "calendar", () -> calendar.statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
    Node bar = chip(calendar.grid(), "Wind the clock");
    drag(bar, centre(bar), centre(bar).add(0, 60));
    String why = notice(calendar.grid());
    run(CommandId.SHOW_JOURNAL);
    awaitPage();
    assertEquals(text, files.read(yard));
    return why;
  }

  @ParameterizedTest
  @ValueSource(strings = {"[safety]\ndry_run = true\n"})
  void aDryRunWritesNothing(String settings) {
    open(settings);
    Node line = here().line("Sweep the yard");
    drag(line, centre(line), at(grid(), 14.05));
    HeadlessFx.awaitLayout(scene);
    assertEquals(YARD, files.read(yard));
  }

  // --- The selection and the keys --------------------------------------------

  @Test
  void aClickSelectsTheEntryAndADoubleClickOpensItsPage() {
    open("");
    Node bar = chip(grid(), "Mend the gate");
    HeadlessFx.click(scene, () -> bar);
    HeadlessFx.awaitLayout(scene);
    assertEquals("Mend the gate", selected());
    assertTrue(fx(() -> grid().isFocused()));
    assertFalse(fx(() -> page().isEntryOpen()));

    // A line takes the selection away from the hours.
    HeadlessFx.click(scene, () -> line("Sweep the yard"));
    HeadlessFx.awaitLayout(scene);
    assertEquals("Sweep the yard", selected());
    assertEquals("", cursor());

    for (int count = 1; count <= 2; count++) {
      Node now = chip(grid(), "Mend the gate");
      Point2D at = centre(now);
      mouse(MouseEvent.MOUSE_PRESSED, now, at, count, true);
      mouse(MouseEvent.MOUSE_RELEASED, now, at, count, true);
      mouse(MouseEvent.MOUSE_CLICKED, now, at, count, true);
    }
    HeadlessFx.waitUntil("page", () -> fx(() -> page().isEntryOpen()));
    awaitPage();
    assertEquals("Mend the gate", selected());
    type(KeyCode.ESCAPE);
    assertFalse(fx(() -> page().isEntryOpen()));
    assertEquals("Mend the gate", cursor());
  }

  @Test
  void theListAndTheHoursHaveTheSameEntrySelected() {
    open(1000, "", WindowState.DEFAULT);
    HeadlessFx.click(scene, () -> line("Mend the gate"));
    awaitPage();
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    assertEquals("Mend the gate", cursor());
    assertFalse(fx(() -> page().isLineOpen()));
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    assertEquals("Mend the gate", selected());
  }

  @Test
  void theKeysGoIntoTheHoursMoveABarAndLeave() {
    open("");
    HeadlessFx.run(() -> page().focusLines());
    HeadlessFx.awaitLayout(scene);
    // The first line in sight, then its head, then that of Schedule.
    type(KeyCode.HOME, KeyCode.LEFT, KeyCode.UP, KeyCode.RIGHT);
    assertTrue(fx(() -> grid().isFocused()));
    assertEquals("Mend the gate", cursor());
    assertEquals("Mend the gate", selected());

    withAlt(false, KeyCode.DOWN);
    String moved = awaitChange(YARD);
    assertTrue(moved.contains("<2027-02-03 Wed 13:15-14:15>"), moved);
    HeadlessFx.waitUntil("settled", () -> chips(grid(), true).isEmpty());
    assertTrue(fx(() -> grid().isFocused()));
    withAlt(true, KeyCode.DOWN);
    String longer = awaitChange(moved);
    assertTrue(longer.contains("<2027-02-03 Wed 13:15-14:30>"), longer);
    HeadlessFx.waitUntil("settled", () -> chips(grid(), true).isEmpty());

    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("page", () -> fx(() -> page().isEntryOpen()));
    awaitPage();
    HeadlessFx.run(() -> grid().requestFocus());
    type(KeyCode.ESCAPE);
    assertFalse(fx(() -> page().isEntryOpen()));
    HeadlessFx.run(() -> grid().requestFocus());
    type(KeyCode.TAB);
    assertFalse(fx(() -> grid().isFocused()));
  }

  /** With the keyboard alone, a task of To do gets a time: no gesture is needed for it. */
  @Test
  void theDatePopoverGivesALineATime() {
    open("");
    HeadlessFx.run(() -> page().focusLines());
    HeadlessFx.awaitLayout(scene);
    type(KeyCode.HOME);
    assertEquals("Sweep the yard", selected());
    run(CommandId.SCHEDULE);
    HeadlessFx.waitUntil("popover", () -> dateField().isPresent());
    for (int i = 0; i < 12 && !fx(() -> dateField().orElseThrow().isFocused()); i++) {
      type(KeyCode.TAB);
    }
    assertTrue(fx(() -> dateField().orElseThrow().isFocused()));
    HeadlessFx.run(() -> dateField().orElseThrow().setText("2027-02-03 14:00-15:00"));
    type(KeyCode.ENTER);
    assertTrue(awaitChange(YARD).contains("<2027-02-03 Wed 14:00-15:00>"));
    HeadlessFx.waitUntil("bar", () -> chips(grid(), false).size() == 2);
  }

  private Optional<TextField> dateField() {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(TextField.class::isInstance)
            .map(TextField.class::cast)
            .filter(field -> "Date and time, typed".equals(field.getAccessibleText()))
            .findFirst());
  }

  private static final String LOG = "[agenda]\nlog_mode = [\"closed\", \"clock\", \"state\"]\n";

  /** What the head of Schedule says to a screen reader: its name and how many lines it has. */
  private String head() {
    return fx(() ->
        page().lookupAll(".day-part-head").stream()
            .map(Node::getAccessibleText)
            .filter(text -> text != null && text.contains("Schedule"))
            .findFirst()
            .orElseThrow());
  }

  /** The state changes and the clocks are no blocks of the calendar. */
  @Test
  void whatTheHoursDoNotDrawStaysInLinesUnderThem() {
    parts = "parts = [\"schedule\", \"to-do\"]\n";
    JournalDays.write(files);
    open(1000, LOG, WindowState.DEFAULT);
    String listed = head();
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    assertEquals(listed, head(), "as many as in the list");

    Node state = line("Plan of the vegetable garden");
    double under = fx(() -> grid().localToScene(grid().getLayoutBounds()).getMaxY());
    assertTrue(fx(() -> state.localToScene(state.getLayoutBounds()).getMinY()) >= under);
    HeadlessFx.click(scene, () -> state);
    awaitPage();
    assertEquals("Plan of the vegetable garden", selected());
    assertEquals("", cursor(), "it is not in the hours");
    type(KeyCode.UP);
    assertEquals("Write the report of the survey", selected());
    type(KeyCode.UP);
    assertEquals("Reading group", selected());
    type(KeyCode.DOWN);
    assertEquals("Write the report of the survey", selected());

    HeadlessFx.click(scene, () -> chip(grid(), "Mend the gate"));
    awaitPage();
    assertEquals("Mend the gate", selected());
    assertEquals("Mend the gate", cursor());

    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    assertEquals(listed, head());
    assertEquals("Mend the gate", selected());
  }

  @Test
  void onlyADayAloneHasHours() {
    open("");
    assertTrue(showsHours());
    run(CommandId.SHOW_JOURNAL_ALL);
    awaitPage();
    assertFalse(showsHours());
    assertTrue(fx(() -> command(CommandId.TOGGLE_JOURNAL_HOURS).disabled().get()));
    run(CommandId.SHOW_JOURNAL_DAY);
    awaitPage();
    assertTrue(showsHours());
    assertFalse(fx(() -> command(CommandId.TOGGLE_JOURNAL_HOURS).disabled().get()));
  }

  @Test
  void theHoursAreWellSaid() {
    AccessibilityAudit audit = new AccessibilityAudit();
    JournalDays.write(files);
    open("");
    HeadlessFx.run(() -> {
      audit.readNames("journal hours", scene.getRoot());
      audit.readSizes("journal hours", scene.getRoot());
    });
    audit.measure("journal hours", scene, scene::getRoot);
    audit.walk("journal hours", scene, scene::getRoot);
    AccessibilityBaseline.check("journal-hours", audit);
    IconButtons.check(fx(() -> toggle().getParent()));
  }

  // --- To be looked at -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "1000, ENGLISH",
    "1000, FRENCH",
    "760, ENGLISH",
    "760, FRENCH",
    "540, ENGLISH",
    "540, FRENCH"
  })
  void imagesOfTheLinesUnderTheHours(int width, Language language) {
    messages = Messages.load(language);
    parts = "parts = [\"schedule\", \"to-do\"]\n";
    JournalDays.write(files);
    open(width, LOG, WindowState.DEFAULT);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    // It may be further down than the window goes, and comes into sight once it is selected.
    Node state = line("Plan of the vegetable garden");
    mouse(MouseEvent.MOUSE_PRESSED, state, centre(state));
    mouse(MouseEvent.MOUSE_RELEASED, state, centre(state));
    mouse(MouseEvent.MOUSE_CLICKED, state, centre(state));
    awaitPage();
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    Snapshots.save("journal-hours-log" + end, scene);
  }

  @ParameterizedTest
  @CsvSource({
    "1000, ENGLISH",
    "1000, FRENCH",
    "760, ENGLISH",
    "760, FRENCH",
    "540, ENGLISH",
    "540, FRENCH"
  })
  void images(int width, Language language) {
    messages = Messages.load(language);
    JournalDays.write(files);
    open(width, "", WindowState.DEFAULT);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    Snapshots.save("journal-hours-full" + end, scene);
    if (width == 540) {
      return;
    }
    Node text = here().line("Sweep the yard");
    hold(text, centre(text), at(grid(), 14.05));
    Snapshots.save("journal-hours-drop" + end, scene);
    type(KeyCode.ESCAPE);
    HeadlessFx.click(scene, () -> chip(grid(), "Mend the gate"));
    awaitPage();
    Snapshots.save("journal-hours-selected" + end, scene);
    hide();
    files.close();
    files = new TestWorkspace(directory.resolve("empty"));
    files.layout = Optional.empty();
    files.today = JournalDays.TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    files.write("a.org", NOTHING);
    open(width, "", WindowState.DEFAULT);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    awaitPage();
    Snapshots.save("journal-hours-empty" + end, scene);
  }
}
