package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.DateMark;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.app.views.CaptureSheet;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CaptureEntry.Target;
import orgami.engine.operations.NewEntry;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.When;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.StructureDigest.Property;

/**
 * The demonstration of plan/M6.md from its first step to its last, on a copy of the sample. The
 * file at the end is what the operations of the engine make of it, which the oracle ties to Emacs.
 */
@ExtendWith(HeadlessFx.class)
class CalendarScenarioTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 2, 2);
  private static final LocalDate FROM = LocalDate.of(2027, 1, 12);
  private static final LocalDate TO = FROM.plusDays(2);
  private static final LocalDate DRAWN = FROM.plusDays(1);
  private static final LocalDate DUE = LocalDate.of(2027, 2, 14);
  private static final LocalDate LATER = LocalDate.of(2027, 4, 16);
  private static final LocalDateTime NOW = TODAY.atTime(9, 30);

  @TempDir private Path directory;
  private TestWorkspace files;
  private EntryWindow at;

  /** Whether a week is shown by lines. */
  private boolean byLines;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse("2027-02-02T09:30:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private CalendarPage calendar() {
    return at.workbench.calendar();
  }

  private String title() {
    return fx(() ->
        at.scene.lookup(byLines ? ".page-title" : ".view-title") instanceof Labeled title
            ? title.getText()
            : "");
  }

  private void awaitCalendar(String title) {
    HeadlessFx.waitUntil(
        title,
        () ->
            title().equals(title)
                && calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  // --- The days and the hours, which go down or along lines --------------------

  private Node hours() {
    return byLines ? calendar().lines() : calendar().grid();
  }

  /** The way in the scene from a time to another one, some days and hours later. */
  private Point2D way(int days, double hours) {
    return place(days, 1 + hours).subtract(place(0, 1));
  }

  /** The part of the scene that the heading of a day has, the first in sight being 0. */
  private Bounds heading(int day) {
    return fx(() -> {
      Node heading =
          hours().lookupAll(".day-heading").stream()
              .filter(Node::isVisible)
              .sorted(Comparator.comparing(byLines ? Node::getLayoutY : Node::getLayoutX))
              .skip(day)
              .findFirst()
              .orElseThrow();
      return heading.localToScene(heading.getLayoutBounds());
    });
  }

  /** The place in the scene of a time of a day. */
  private Point2D place(int day, double hour) {
    Bounds heading = heading(day);
    return fx(() -> {
      List<Point2D> lines =
          hours().lookupAll(".hour-line").stream()
              .sorted(Comparator.comparing(byLines ? Node::getLayoutX : Node::getLayoutY))
              .map(line -> line.localToScene(0, 0))
              .toList();
      Point2D one = lines.get(1).subtract(lines.get(2)).multiply(-1);
      Point2D at = lines.get(1).add(one.multiply(hour - 1));
      return byLines
          ? new Point2D(at.getX(), heading.getCenterY())
          : new Point2D(heading.getCenterX(), at.getY());
    });
  }

  /** The chip of an entry in the view in sight: there is one alone. */
  private Node chip(EntryInfo entry) {
    HeadlessFx.awaitLayout(at.scene);
    List<Node> chips =
        fx(() ->
            EntryWindow.all(calendar().node())
                .filter(node -> node.getStyleClass().contains("entry-chip"))
                .filter(node -> !node.getStyleClass().contains("chip-ghost"))
                .filter(EntryWindow::isInSight)
                .filter(node -> String.valueOf(node.getAccessibleText()).contains(entry.title()))
                .toList());
    assertEquals(1, chips.size(), "chips of the entry");
    return chips.getFirst();
  }

  private Bounds bounds(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  /** The hours that a chip covers, as the user sees them beside those of the grid. */
  private void assertCovers(EntryInfo entry, int day, double start, double end) {
    Bounds chip = bounds(chip(entry));
    Bounds of = heading(day);
    if (byLines) {
      assertEquals(place(day, start).getX(), chip.getMinX(), 3, "start");
      assertEquals(place(day, end).getX(), chip.getMaxX(), 3, "end");
      assertTrue(of.getMinY() < chip.getCenterY() && chip.getCenterY() < of.getMaxY(), "day");
    } else {
      assertEquals(place(day, start).getY(), chip.getMinY(), 3, "start");
      assertEquals(place(day, end).getY(), chip.getMaxY(), 3, "end");
      assertTrue(chip.getMinX() < of.getCenterX() && of.getCenterX() < chip.getMaxX(), "day");
    }
  }

  /** Drags from a point of a node to another, with the events of a real drag. */
  private void drag(Node node, Point2D from, Point2D to) {
    mouse(node, MouseEvent.MOUSE_PRESSED, from);
    mouse(node, MouseEvent.MOUSE_DRAGGED, from.midpoint(to));
    mouse(node, MouseEvent.MOUSE_DRAGGED, to);
    mouse(node, MouseEvent.MOUSE_RELEASED, to);
  }

  private void mouse(Node node, EventType<MouseEvent> type, Point2D point) {
    boolean still = type == MouseEvent.MOUSE_PRESSED;
    HeadlessFx.run(() -> {
      Point2D screen = at.scene.getRoot().localToScreen(point);
      Event.fireEvent(
          node,
          new MouseEvent(
              type,
              point.getX(),
              point.getY(),
              screen.getX(),
              screen.getY(),
              MouseButton.PRIMARY,
              1,
              false,
              false,
              false,
              false,
              type != MouseEvent.MOUSE_RELEASED,
              false,
              false,
              true,
              false,
              still,
              new PickResult(node, point.getX(), point.getY())));
    });
    HeadlessFx.awaitLayout(at.scene);
  }

  // --- The engine ----------------------------------------------------------------

  private static When when(LocalDate day, int start, int end, int minute) {
    return new When(
        OrgDate.of(day),
        Optional.of(new ClockTime(start, 0)),
        Optional.of(new ClockTime(end, minute)));
  }

  private String after(Operation operation, String text, int entry) {
    Preferences preferences = at.session.stateProperty().get().preferences();
    return Sample.after(operation, preferences, files.demo(), text, entry, NOW);
  }

  private static Operation schedule(When when) {
    return new SetDate(
        PlanningKeyword.SCHEDULED,
        when,
        Optional.empty(),
        Optional.empty(),
        new NoteInput.Unasked());
  }

  private void awaitFile(String expected) {
    HeadlessFx.waitUntil("file", () -> files.read(files.demo()).equals(expected));
    // The views show it as well, so that the next gesture is about the entry as it is.
    HeadlessFx.waitUntil(
        "state",
        () ->
            at.session.stateProperty().get().content().outline(files.demo()).stream()
                .anyMatch(file -> file.file().document().text().equals(expected)));
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  private List<Integer> yearCounts(LocalDate... days) {
    return fx(() ->
        List.of(days).stream()
            .map(day -> calendar().year().modelProperty().get().count(day))
            .toList());
  }

  /** In the journal layout the week goes along lines, and writes the same. */
  @ParameterizedTest
  @EnumSource(names = {"PANES", "JOURNAL"})
  void theDemonstrationOfTheCalendar(Layout layout) {
    files.layout = Optional.of(layout);
    byLines = layout == Layout.JOURNAL;
    Sample.FIRST.copyTo(files);
    at = EntryWindow.opened(files, Messages.load(Messages.Language.ENGLISH));
    final String start = files.read(files.demo());
    EntryInfo entry = Sample.only(at.session, one -> Sample.has(one, "SCHEDULED", FROM));
    final int index = Sample.index(entry);

    // By week and by month, and back.
    at.run(CommandId.SHOW_MONTH);
    awaitCalendar("February 2027");
    at.run(CommandId.GO_BACK);
    awaitCalendar("January 2027");
    chip(entry);
    at.run(CommandId.GO_TODAY);
    at.run(CommandId.SHOW_WEEK);
    awaitCalendar("Week 5, February 2027");
    for (String title :
        List.of("Week 4, January 2027", "Week 3, January 2027", "Week 2, January 2027")) {
      at.run(CommandId.GO_BACK);
      awaitCalendar(title);
    }
    assertCovers(entry, 1, 14, 18);

    // To another day and time.
    Point2D earlier = way(2, -5);
    HeadlessFx.drag(chip(entry), earlier.getX(), earlier.getY());
    String moved = after(schedule(when(TO, 9, 13, 0)), start, index);
    awaitFile(moved);
    assertCovers(entry, 3, 9, 13);

    // Shorter, by its last edge.
    Node chip = chip(entry);
    Bounds place = bounds(chip);
    Point2D edge =
        byLines
            ? new Point2D(place.getMaxX() - 2, place.getCenterY())
            : new Point2D(place.getCenterX(), place.getMaxY() - 2);
    drag(chip, edge, edge.add(way(0, -1.5)));
    String resized = after(schedule(when(TO, 9, 11, 30)), moved, index);
    awaitFile(resized);
    assertCovers(entry, 3, 9, 11.5);

    // A new one, drawn where there is nothing.
    drag(hours(), place(2, 9.05), place(2, 10.5));
    HeadlessFx.waitUntil("sheet", () -> at.window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(at.scene);
    CaptureSheet sheet = fx(() -> at.workbench.captures().sheet());
    assertEquals(DRAWN + " 09:00-10:30", fx(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    HeadlessFx.run(() -> sheet.title().setText("Beans"));
    HeadlessFx.waitUntil(
        "lines",
        () -> sheet.lines().lines().stream().anyMatch(line -> line.text().contains("Beans")));
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !at.window.sheets().openProperty().get());
    // The sample wants an identifier for every new entry; the sheet shows the one it will have.
    String identifier =
        fx(() -> sheet.lines().lines()).stream()
            .map(LineDiff.Line::text)
            .filter(line -> line.startsWith(":ID:"))
            .map(line -> line.substring(4).strip())
            .findFirst()
            .orElseThrow();
    NewEntry entered =
        new NewEntry(
            Optional.empty(),
            Optional.empty(),
            "Beans",
            List.of(),
            Optional.of(PlannedDate.of(when(DRAWN, 9, 10, 30))),
            Optional.empty(),
            List.of(new Property("ID", identifier)),
            "");
    String end =
        after(
            new CaptureEntry(new Target.TopLevel(), CaptureEntry.Position.FIRST, entered),
            resized,
            index);
    awaitFile(end);
    assertCovers(Sample.only(at.session, one -> one.title().equals("Beans")), 2, 9, 10.5);

    // A deadline that is twelve days away is in the list of today, with its date.
    if (byLines) {
      // Over the page in this layout.
      at.run(CommandId.TOGGLE_SIDEBAR);
    }
    Sample.openView(at, "Today");
    EntryInfo due = Sample.only(at.session, one -> Sample.has(one, "DEADLINE", DUE));
    List<DateMark> dates =
        at.rows().stream().filter(row -> Sample.isOf(row, due)).findFirst().orElseThrow().dates();
    assertEquals(
        List.of("DEADLINE SOON 14 Feb"),
        dates.stream().map(date -> date.kind() + " " + date.tone() + " " + date.text()).toList());
    EntryInfo later = Sample.only(at.session, one -> Sample.has(one, "DEADLINE", LATER));
    assertTrue(at.rows().stream().noneMatch(row -> Sample.isOf(row, later)));

    // The year has the entries on their new days.
    at.run(CommandId.SHOW_YEAR);
    awaitCalendar("2027");
    assertEquals(List.of(0, 1, 1, 1), yearCounts(FROM, DRAWN, TO, DUE));

    assertEquals(end, files.read(files.demo()));
    // Nothing was refused: the window says no more than that the entry was added.
    assertEquals(
        List.of(Banner.Tone.INFORMATION),
        fx(() -> at.window.banners().banners().stream().map(Banner::tone).toList()));
  }
}
