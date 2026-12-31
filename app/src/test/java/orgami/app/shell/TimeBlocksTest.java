package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;

/** Entries of the column beside the calendar are dragged onto it (plan/M10.md, M10-T04). */
@ExtendWith(HeadlessFx.class)
class TimeBlocksTest {
  private static final String TWO = "* TODO Walk\n* TODO Read\nFar.\n* TODO Swim\n";

  /** Where something is dropped. The days shown are 29 February, 1 and 2 March 2024. */
  private enum Target {
    HOURS,
    ABOVE_HOURS,
    MONTH
  }

  @TempDir private Path directory;
  TestWorkspace files;
  EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = LocalDate.of(2024, 2, 29);
    if (!layout().isEmpty()) {
      files.layout = Optional.empty();
    }
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String text, CommandId view) {
    open(text, view, "", Language.ENGLISH);
  }

  private void open(String text, CommandId view, String settings, Language language) {
    at = EntryWindow.of(files, Messages.load(language), text, layout() + settings);
    at.run(view);
    awaitCalendar();
    goToColumn();
    awaitColumn();
  }

  /** Further preferences. */
  String layout() {
    return "";
  }

  /** Has the column in sight, with the keyboard in it. */
  void goToColumn() {
    at.run(CommandId.TOGGLE_ENTRIES_COLUMN);
  }

  /** Gives the calendar more room for its image, if it can have some. */
  void makeRoom() {
    at.run(CommandId.TOGGLE_INSPECTOR);
  }

  /** What the names of the images start with. */
  String images() {
    return "time-blocks-";
  }

  CalendarPage calendar() {
    return at.workbench.calendar();
  }

  AgendaListView column() {
    return at.workbench.column().page().list();
  }

  void awaitCalendar() {
    HeadlessFx.waitUntil(
        "calendar", () -> calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  void awaitColumn() {
    HeadlessFx.waitUntil(
        "column", () -> column().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  /** Shows every entry in the column, those that have a date too. */
  void showAll() {
    at.choose("Entries beside the calendar", "All");
    awaitColumn();
  }

  List<String> titles() {
    return fx(() ->
        column().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(row -> ((EntryRow) row).plainTitle())
            .toList());
  }

  private List<String> selected() {
    return fx(() -> column().selectedRows().stream().map(EntryRow::plainTitle).toList());
  }

  private Node row(String title) {
    return fx(() ->
        column().lookupAll(".entry-row").stream()
            .filter(node -> node.isVisible() && node.getAccessibleText().contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no row")));
  }

  /** Selects rows, the last of which has the keyboard. */
  private void select(String... titles) {
    HeadlessFx.run(() -> {
      column().requestFocus();
      List<String> wanted = List.of(titles);
      assertTrue(
          column()
              .select(
                  column().listProperty().get().items().stream()
                      .filter(EntryRow.class::isInstance)
                      .map(EntryRow.class::cast)
                      .filter(row -> wanted.contains(row.plainTitle()))
                      .map(EntryRow::entry)
                      .toList()));
    });
    HeadlessFx.waitUntil(
        "selected", () -> at.workbench.selectedEntriesProperty().get().size() == titles.length);
    HeadlessFx.awaitLayout(at.scene);
  }

  private static Point2D centre(Node node) {
    return fx(() -> {
      Bounds bounds = node.localToScene(node.getLayoutBounds());
      return new Point2D(bounds.getCenterX(), bounds.getCenterY());
    });
  }

  /** Returns the place of an hour of a day of the grid, or above the hours without one. */
  private Point2D place(int day, Optional<Double> hour) {
    return fx(() -> {
      Node grid = calendar().grid();
      List<Node> lines =
          grid.lookupAll(".hour-line").stream()
              .sorted(Comparator.comparing(Node::getLayoutY))
              .toList();
      double top = lines.getFirst().localToScene(0, 0).getY();
      double height = lines.get(2).getLayoutY() - lines.get(1).getLayoutY();
      Node heading =
          grid.lookupAll(".day-heading").stream()
              .filter(Node::isVisible)
              .sorted(Comparator.comparing(Node::getLayoutX))
              .skip(day)
              .findFirst()
              .orElseThrow();
      Bounds bounds = heading.localToScene(heading.getLayoutBounds());
      return new Point2D(
          bounds.getCenterX(), hour.map(value -> top + value * height).orElse(bounds.getCenterY()));
    });
  }

  private Point2D place(Target target) {
    return switch (target) {
      case HOURS -> place(1, Optional.of(10.1));
      case ABOVE_HOURS -> place(1, Optional.empty());
      case MONTH -> inMonth(1);
    };
  }

  /** Returns the middle of a day of March, in the weeks shown of February 2024. */
  private Point2D inMonth(int day) {
    // The first cell is Monday 29 January.
    int index = 31 + day;
    return fx(() ->
        centre(
            calendar().month().lookupAll(".month-cell").stream()
                .sorted(
                    Comparator.comparing((Node cell) -> cell.getLayoutY())
                        .thenComparing(Node::getLayoutX))
                .skip(index)
                .findFirst()
                .orElseThrow()));
  }

  private void mouse(EventType<MouseEvent> type, Node target, Point2D point) {
    HeadlessFx.run(() -> {
      Point2D screen = at.scene.getRoot().localToScreen(point);
      Event.fireEvent(
          target,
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
              type == MouseEvent.MOUSE_PRESSED,
              new PickResult(target, point.getX(), point.getY())));
    });
    HeadlessFx.awaitLayout(at.scene);
  }

  /** Holds a row over a place. */
  private Node hold(String title, Point2D to) {
    Node row = row(title);
    Point2D from = centre(row);
    mouse(MouseEvent.MOUSE_PRESSED, row, from);
    mouse(MouseEvent.MOUSE_DRAGGED, row, from.midpoint(to));
    mouse(MouseEvent.MOUSE_DRAGGED, row, to);
    return row;
  }

  private void drag(String title, Point2D to) {
    mouse(MouseEvent.MOUSE_RELEASED, hold(title, to), to);
  }

  /** The texts of what is drawn where the entries would be. */
  private List<String> ghosts() {
    return fx(() ->
        calendar().node().lookupAll(".chip-ghost").stream()
            .filter(EntryWindow::isInSight)
            .map(Node::getAccessibleText)
            .toList());
  }

  private String notice() {
    return fx(() ->
        calendar().node().lookupAll(".grid-notice").stream()
            .filter(Node::isVisible)
            .map(node -> ((Labeled) node).getText())
            .collect(Collectors.joining()));
  }

  /** Has the command write the date that is typed in its popover. */
  private void schedule(String typed) {
    at.run(CommandId.SCHEDULE);
    HeadlessFx.waitUntil(
        "popover", () -> at.look(TextField.class, "Date and time, typed").isPresent());
    at.write("Date and time, typed", typed);
    HeadlessFx.awaitLayout(at.scene);
    at.press(at.button("Set Date"));
  }

  private String awaitChange(String before) {
    HeadlessFx.waitUntil("change", () -> !files.read(at.file).equals(before));
    HeadlessFx.waitUntil("undo", () -> !at.window.commands().get(CommandId.UNDO).disabled().get());
    HeadlessFx.awaitLayout(at.scene);
    return files.read(at.file);
  }

  /** Without the end that it gets otherwise; a range keeps its length whatever is chosen. */
  @ParameterizedTest
  @CsvSource({
    "'', <2024-03-01 Fri 10:00>",
    "SCHEDULED: <2024-02-28 Wed>, <2024-03-01 Fri 10:00>",
    "SCHEDULED: <2024-02-28 Wed 08:00>, <2024-03-01 Fri 10:00>",
    "SCHEDULED: <2024-02-28 Wed 08:00-08:30>, <2024-03-01 Fri 10:00-10:30>"
  })
  void anEntryIsDroppedWithoutAnEndIfWanted(String planning, String expected) {
    String line = planning.isEmpty() ? "" : planning + "\n";
    String text = "* TODO Walk\n" + line + "* TODO Swim\n";
    open(
        text,
        CommandId.SHOW_THREE_DAYS,
        "[calendar.gestures]\ndrop_adds_end = false\n",
        Language.ENGLISH);
    showAll();

    Node row = hold("Walk", place(Target.HOURS));
    assertEquals(1, ghosts().size());
    mouse(MouseEvent.MOUSE_RELEASED, row, place(Target.HOURS));

    assertEquals("* TODO Walk\nSCHEDULED: " + expected + "\n* TODO Swim\n", awaitChange(text));
  }

  private void undo(String text) {
    at.run(CommandId.UNDO);
    at.awaitFile(text);
    awaitColumn();
    awaitCalendar();
  }

  private List<?> banners() {
    return fx(() -> at.window.banners().banners());
  }

  // --- The same lines as the command ------------------------------------------

  /** The bytes are those of the command with the same date and times. */
  @ParameterizedTest(name = "{0} {1}")
  @CsvSource(
      delimiter = '|',
      value = {
        "HOURS | | 2024-03-01 10:00-11:00 | <2024-03-01 Fri 10:00-11:00>",
        "HOURS | <2024-02-28 Wed> | 2024-03-01 10:00-11:00 | <2024-03-01 Fri 10:00-11:00>",
        "HOURS | <2024-02-28 Wed 09:00> | 2024-03-01 10:00-11:00"
            + " | <2024-03-01 Fri 10:00-11:00>",
        "HOURS | <2024-02-28 Wed 09:00-11:20 +1w> | 2024-03-01 10:00-12:20"
            + " | <2024-03-01 Fri 10:00-12:20 +1w>",
        "HOURS | <2024-02-28 Wed 23:00-25:00 -2d> | 2024-03-01 10:00-12:00"
            + " | <2024-03-01 Fri 10:00-12:00 -2d>",
        "ABOVE_HOURS | | 2024-03-01 | <2024-03-01 Fri>",
        "ABOVE_HOURS | <2024-02-28 Wed 09:00-11:20 +1w> | 2024-03-01"
            + " | <2024-03-01 Fri 09:00-11:20 +1w>",
        "MONTH | | 2024-03-01 | <2024-03-01 Fri>",
        "MONTH | <2024-02-28 Wed 09:00 .+1m> | 2024-03-01 | <2024-03-01 Fri 09:00 .+1m>",
      })
  void aDropWritesWhatTheCommandWrites(
      Target target, String planned, String typed, String expected) {
    String deadline = "DEADLINE: <2024-03-20 Wed -3d>";
    String before =
        "* TODO Walk\n"
            + Stream.of(
                    Optional.of(deadline), Optional.ofNullable(planned).map(d -> "SCHEDULED: " + d))
                .flatMap(Optional::stream)
                .collect(Collectors.joining(" "))
            + "\nFar.\n* TODO Read\n";
    open(before, target == Target.MONTH ? CommandId.SHOW_MONTH : CommandId.SHOW_THREE_DAYS);
    showAll();

    drag("Walk", place(target));
    String dropped = awaitChange(before);
    assertTrue(dropped.contains("SCHEDULED: " + expected), dropped);
    assertTrue(dropped.contains(deadline), dropped);
    assertEquals(List.of(), banners());

    undo(before);
    select("Walk");
    schedule(typed);
    assertEquals(dropped, awaitChange(before));
  }

  /** A date that asks for a note asks for it here too, and nothing is written before. */
  @Test
  void theQuestionsOfTheCommandAreAsked() throws Exception {
    String before = EntryWindow.oracle("schedule-log-note", "input.org");
    open(before, CommandId.SHOW_THREE_DAYS, "[log]\nreschedule = \"note\"\n", Language.ENGLISH);
    showAll();
    drag("Walk", place(2, Optional.empty()));
    HeadlessFx.waitUntil(
        "sheet", () -> EntryWindow.all(at.scene.getRoot()).anyMatch(NoteSheet.class::isInstance));
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(before, files.read(at.file));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> !at.window.sheets().openProperty().get());
    assertEquals(before, files.read(at.file));
  }

  // --- Several entries ----------------------------------------------------------

  @Test
  void severalEntriesAreOneStepForUndo() {
    open(TWO, CommandId.SHOW_THREE_DAYS);
    select("Walk", "Read");
    drag("Read", place(Target.HOURS));
    String date = "SCHEDULED: <2024-03-01 Fri 10:00-11:00>\n";
    at.awaitFile("* TODO Walk\n" + date + "* TODO Read\n" + date + "Far.\n* TODO Swim\n");
    undo(TWO);

    select("Walk", "Read");
    schedule("2024-03-01 10:00-11:00");
    at.awaitFile("* TODO Walk\n" + date + "* TODO Read\n" + date + "Far.\n* TODO Swim\n");
  }

  /** A press on one of them keeps them together until the button is released. */
  @Test
  void aClickOnOneOfSeveralSelectsItAlone() {
    open(TWO, CommandId.SHOW_THREE_DAYS);
    select("Walk", "Read");
    Node row = row("Read");
    mouse(MouseEvent.MOUSE_PRESSED, row, centre(row));
    assertEquals(List.of("Walk", "Read"), selected());
    mouse(MouseEvent.MOUSE_RELEASED, row, centre(row));
    assertEquals(List.of("Read"), selected());
  }

  /** The user takes a row that is not selected: it goes alone. */
  @Test
  void aRowThatIsNotSelectedIsDraggedAlone() {
    open(TWO, CommandId.SHOW_THREE_DAYS);
    select("Walk", "Read");
    drag("Swim", place(Target.ABOVE_HOURS));
    at.awaitFile(TWO + "SCHEDULED: <2024-03-01 Fri>\n");
  }

  // --- What is seen meanwhile ----------------------------------------------------

  @Test
  void theCalendarShowsWhereTheEntryWouldBe() {
    open(TWO, CommandId.SHOW_THREE_DAYS);
    Node row = hold("Walk", place(Target.HOURS));
    assertEquals(List.of("Walk, 10:00–11:00"), ghosts());
    assertTrue(fx(() -> row.getScene() != null));
    mouse(MouseEvent.MOUSE_DRAGGED, row, place(2, Optional.empty()));
    assertEquals(List.of("Walk"), ghosts());
    assertEquals(TWO, files.read(at.file));

    // Out of the days, it is nowhere.
    mouse(MouseEvent.MOUSE_DRAGGED, row, centre(row));
    assertEquals(List.of(), ghosts());
    mouse(MouseEvent.MOUSE_RELEASED, row, centre(row));
  }

  @Test
  void severalEntriesAreShownAsOne() {
    open(TWO, CommandId.SHOW_MONTH);
    select("Walk", "Read");
    Node row = hold("Read", place(Target.MONTH));
    assertEquals(List.of("2 selected entries"), ghosts());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(List.of(), ghosts());
    mouse(MouseEvent.MOUSE_RELEASED, row, place(Target.MONTH));
  }

  // --- Nothing happens ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void escapeAndADropOutsideChangeNothing(Target target) {
    open(TWO, target == Target.MONTH ? CommandId.SHOW_MONTH : CommandId.SHOW_THREE_DAYS);
    select("Walk", "Read");
    Node row = hold("Walk", place(target));
    assertEquals(1, ghosts().size());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(List.of(), ghosts());
    // The button is still down, and the pointer goes on.
    mouse(MouseEvent.MOUSE_DRAGGED, row, place(target).add(3, 3));
    assertEquals(List.of(), ghosts());
    mouse(MouseEvent.MOUSE_RELEASED, row, place(target));
    assertEquals(List.of("Walk", "Read"), selected());

    // On the names of the hours or of the weeks, on the small month of the sidebar, in the list.
    Bounds page = fx(() -> calendar().node().localToScene(calendar().node().getLayoutBounds()));
    for (Point2D outside :
        List.of(
            new Point2D(page.getMinX() + 4, page.getCenterY()),
            new Point2D(20, 120),
            centre(row("Swim")))) {
      drag("Walk", outside);
      assertEquals(List.of(), ghosts());
    }
    assertEquals(TWO, files.read(at.file));
    assertEquals(List.of(), banners());

    // The next change is the first one to undo.
    drag("Swim", place(target));
    awaitChange(TWO);
    undo(TWO);
    assertTrue(fx(() -> at.window.commands().get(CommandId.UNDO).disabled().get()));
  }

  @Test
  void anEntryThatCannotBeWrittenStaysAndSaysWhy() {
    String frozen = "* TODO Frozen\n";
    Path other = files.write("b.org", frozen);
    assertTrue(other.toFile().setWritable(false));
    try {
      open(TWO, CommandId.SHOW_THREE_DAYS);
      Node row = row("Frozen");
      String reason =
          "Cannot be dragged onto the calendar. The file or its folder is write-protected.";
      String said = fx(row::getAccessibleText);
      assertTrue(said.endsWith(reason), said);
      assertFalse(fx(row("Walk")::getAccessibleText).contains("Cannot be dragged"));

      hold("Frozen", place(Target.HOURS));
      assertEquals(List.of(), ghosts());
      assertEquals(reason, notice());
      mouse(MouseEvent.MOUSE_RELEASED, row, place(Target.HOURS));
      assertEquals(TWO, files.read(at.file));

      // What is told goes away with the next press.
      drag("Walk", place(Target.ABOVE_HOURS));
      awaitChange(TWO);
      assertEquals("", notice());
      assertEquals(frozen, files.read(other));
    } finally {
      assertTrue(other.toFile().setWritable(true));
    }
  }

  /** The command warns that only one day would be left; a drop asks nothing, so it does nothing. */
  @Test
  void aRangeOfDaysIsNotCutShort() {
    String text = "* TODO Walk\nSCHEDULED: <2024-02-28 Wed>--<2024-03-02 Sat>\n* TODO Read\n";
    open(text, CommandId.SHOW_THREE_DAYS);
    showAll();
    String said = fx(row("Walk")::getAccessibleText);
    assertTrue(said.endsWith("Only one day will be left."), said);
    drag("Walk", place(Target.HOURS));
    assertEquals(List.of(), ghosts());

    // Among others, it is left as it is once the user has agreed.
    select("Walk", "Read");
    drag("Read", place(Target.ABOVE_HOURS));
    HeadlessFx.waitUntil("sheet", () -> at.sheet().isPresent());
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(text, files.read(at.file));
    at.press(at.button("Change the Other One"));
    at.awaitFile(text + "SCHEDULED: <2024-03-01 Fri>\n");
  }

  // --- The column ------------------------------------------------------------------

  @Test
  void theColumnIsHiddenAtFirstAndListsWhatHasNoDate() {
    at =
        EntryWindow.of(
            files,
            Messages.load(Language.ENGLISH),
            "* TODO Walk\n* TODO Read\nSCHEDULED: <2024-03-01 Fri>\n* DONE Swim\n* Note\n",
            "");
    assertTrue(fx(() -> toggle().disabled().get()));
    at.run(CommandId.SHOW_WEEK);
    awaitCalendar();
    assertFalse(fx(() -> at.workbench.column().node().isVisible()));
    double whole = fx(() -> calendar().node().getWidth());

    at.run(CommandId.TOGGLE_ENTRIES_COLUMN);
    awaitColumn();
    assertTrue(fx(() -> toggle().checked().get()));
    assertTrue(fx(() -> at.window.state().entriesColumn()));
    assertTrue(fx(() -> calendar().node().getWidth()) < whole);
    assertEquals(List.of("Walk"), titles());
    assertEquals(
        List.of("Not Scheduled", "Today", "Upcoming", "Deadlines", "Stuck Projects", "All"),
        at.choices("Entries beside the calendar"));
    showAll();
    assertEquals(List.of("Walk", "Read", "Swim", "Note"), titles());

    // The year has no place for an entry, nor has the list.
    for (CommandId view : List.of(CommandId.SHOW_YEAR, CommandId.SHOW_LIST)) {
      at.run(view);
      awaitCalendar();
      assertFalse(fx(() -> at.workbench.column().node().isVisible()));
      assertTrue(fx(() -> toggle().disabled().get()));
    }
    at.run(CommandId.SHOW_MONTH);
    awaitCalendar();
    assertTrue(fx(() -> at.workbench.column().node().isVisible()));
    at.run(CommandId.TOGGLE_ENTRIES_COLUMN);
    awaitCalendar();
    assertFalse(fx(() -> at.workbench.column().node().isVisible()));
    assertFalse(fx(() -> at.window.state().entriesColumn()));
  }

  Command toggle() {
    return at.window.commands().get(CommandId.TOGGLE_ENTRIES_COLUMN);
  }

  /** From the calendar to the column and to a date, without the pointer. */
  @Test
  void theKeyboardAloneSchedulesARowOfTheColumn() {
    open(TWO, CommandId.SHOW_THREE_DAYS);
    assertTrue(fx(() -> column().isFocused()));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals(List.of("Read"), selected());
    HeadlessFx.waitUntil(
        "selected", () -> at.workbench.selectedEntriesProperty().get().size() == 1);
    schedule("2024-03-01 10:00");
    at.awaitFile(
        "* TODO Walk\n* TODO Read\nSCHEDULED: <2024-03-01 Fri 10:00>\nFar.\n* TODO Swim\n");
    awaitColumn();

    // Back to the calendar, whose own selection counts there, and to the column again.
    for (int i = 0; i < 4 && !fx(() -> calendar().grid().isFocused()); i++) {
      HeadlessFx.run(() -> {
        Robot robot = new Robot();
        robot.keyPress(KeyCode.SHIFT);
        robot.keyType(KeyCode.TAB);
        robot.keyRelease(KeyCode.SHIFT);
      });
    }
    assertTrue(fx(() -> calendar().grid().isFocused()));
    assertEquals(
        fx(() -> calendar().selectedRows().size()),
        fx(() -> at.workbench.selectedEntriesProperty().get().size()));
    for (int i = 0; i < 4 && !fx(() -> column().isFocused()); i++) {
      HeadlessFx.type(KeyCode.TAB);
    }
    assertTrue(fx(() -> column().isFocused()));
    HeadlessFx.type(KeyCode.HOME);
    assertEquals(List.of("Walk"), selected());
    assertEquals(
        List.of("Walk"),
        fx(() ->
            at.workbench.selectedEntriesProperty().get().stream()
                .map(entry -> entry.title())
                .toList()));
  }

  // --- For the eye -------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    open(
        """
        * TODO Order the seeds
        * TODO Call the gardener about the hedge
        * TODO Paint the fence
        * TODO Meet the neighbours
        SCHEDULED: <2024-02-29 Thu 09:00-10:30>
        """,
        CommandId.SHOW_THREE_DAYS,
        "",
        language);
    makeRoom();
    hold("Paint the fence", place(Target.HOURS));
    Snapshots.save(images() + language.name().toLowerCase(Locale.ROOT), at.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
  }
}
