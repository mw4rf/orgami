package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.DayReminders;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.platform.SystemReminder;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.FakeEventSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.WriterChanges;
import orgami.app.write.Change;
import orgami.engine.preferences.CalendarEntries;
import orgami.store.WritePolicy;

/**
 * Entries moved and resized in a calendar with hours, down to the bytes of the file: the writer,
 * the session and the coordinator are the real ones. What is expected is what Emacs wrote in the
 * cases of the oracle.
 *
 * <p>The same cases run on each view that shows hours: what a drag or a key writes does not depend
 * on whether time goes down or to the right.
 */
@ExtendWith(HeadlessFx.class)
abstract class MoveScenarios {
  /** A view under test, and how its axes lie. */
  interface Hours {
    Control control();

    void setDateChanges(CalendarChanges changes);

    void show(TimeGridModel model, EntryMatches matches);

    boolean select(Predicate<EntryRow> condition);

    GridCursor cursor();

    TimeGridModel model();

    DateGestures gestures();

    /** The length of an hour in pixels. */
    double hour();

    /** Whether time goes from left to right, and the days from top to bottom. */
    boolean isTurned();
  }

  abstract Hours make(Messages messages, Supplier<LocalDateTime> clock);

  /** The start of the names of the images. */
  abstract String imageName();

  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final PseudoClass WRITING = PseudoClass.getPseudoClass("waiting");
  private static final PseudoClass AWAY = PseudoClass.getPseudoClass("away");

  /** The week of the cases, whose clock says Thursday 29 February 2024, 14:05. */
  private static final LocalDate WEEK = LocalDate.of(2024, 2, 26);

  private static final LocalDate THURSDAY = LocalDate.of(2024, 2, 29);
  private static final String LOG = "log.reschedule = \"time\"\nlog.redeadline = \"time\"";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Messages messages = Messages.load(Language.ENGLISH);
  Hours shown;
  Control view;
  private Scene scene;
  private Path file;

  /** One model after the other, in the order of the states. */
  private final ExecutorService background = Executors.newSingleThreadExecutor();

  private AgendaList rows = AgendaList.EMPTY;

  /** Whether the grid is given the new states of the session; the last one may have waited. */
  private volatile boolean showing = true;

  /** Whether the entries closed on a day are there. */
  private volatile boolean closed;

  private LocalDate first = WEEK;

  /** The reminders of the system; none unless a case has some before it opens. */
  private final FakeEventSource others = new FakeEventSource();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = THURSDAY;
  }

  @AfterEach
  void close() {
    files.close();
    // The last states of the session may still wait for the JavaFX thread. They come before this.
    HeadlessFx.run(() -> showing = false);
    background.shutdownNow();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String text) {
    open(text, "");
  }

  private void open(String text, String settings) {
    file = files.write("a.org", text);
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    session = files.open();
    view =
        HeadlessFx.call(() -> {
          shown = make(messages, () -> THURSDAY.atTime(14, 5));
          shown.setDateChanges(
              new WriterChanges(session.writer(), () -> session.stateProperty().get(), messages));
          session.stateProperty().subscribe(this::next);
          return shown.control();
        });
    scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(view)), 1000, 800);
    on(view::requestFocus);
    HeadlessFx.waitUntil("days", () -> !shown.model().days().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  /** As the window will do: what is shown is computed in the background, then compared. */
  private void next(SessionState state) {
    if (!showing) {
      return;
    }
    background.execute(() -> {
      TimeGridModel model =
          new SystemReminderItems(
                  others,
                  first,
                  first.plusDays(6),
                  THURSDAY,
                  DayReminders.Rule.DEFAULT,
                  messages,
                  CalendarEntries.DEFAULTS)
              .in(
                  TimeGridRequest.of(first, 7, Filter.NONE, state)
                      .withClosed(closed)
                      .evaluate(messages, EntryColors.byCategory()));
      EntryMatches matches = EntryMatches.between(rows, state.content().listedFiles());
      rows = model.rows();
      Platform.runLater(() -> shown.show(model, matches));
    });
  }

  private void showLatest() {
    showing = true;
    HeadlessFx.run(() -> next(session.stateProperty().get()));
  }

  private void on(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return Stream.concat(
        Stream.of(node),
        node instanceof Parent parent
            ? parent.getChildrenUnmodifiable().stream().flatMap(MoveScenarios::all)
            : Stream.of());
  }

  private Stream<EntryChip> visibleChips(boolean ghosts) {
    return all(view)
        .filter(EntryChip.class::isInstance)
        .map(EntryChip.class::cast)
        .filter(chip -> chip.isVisible() && chip.getStyleClass().contains("chip-ghost") == ghosts);
  }

  private List<EntryChip> chips(String title) {
    return HeadlessFx.call(() ->
        visibleChips(false)
            .filter(chip -> chip.item().title().equals(title))
            .sorted((a, b) ->
                Double.compare(across(a.getBoundsInParent()), across(b.getBoundsInParent())))
            .toList());
  }

  private EntryChip chip(String title) {
    List<EntryChip> found = chips(title);
    assertEquals(1, found.size(), "chips of the entry");
    return found.getFirst();
  }

  private List<EntryChip> ghosts() {
    HeadlessFx.awaitLayout(scene);
    return HeadlessFx.call(() -> visibleChips(true).toList());
  }

  private EntryChip ghost() {
    List<EntryChip> found = ghosts();
    assertEquals(1, found.size(), "chips of what is moved");
    return found.getFirst();
  }

  private Bounds bounds(Node node) {
    return HeadlessFx.call(() -> view.sceneToLocal(node.localToScene(node.getLayoutBounds())));
  }

  /** Where something starts on the axis of time. */
  private double along(Bounds bounds) {
    return shown.isTurned() ? bounds.getMinX() : bounds.getMinY();
  }

  /** Where it starts on the axis of the days. */
  private double across(Bounds bounds) {
    return shown.isTurned() ? bounds.getMinY() : bounds.getMinX();
  }

  /** The scroll bar of the hours. */
  private ScrollBar bar() {
    return (ScrollBar) view.lookup(".scroll-bar:" + (shown.isTurned() ? "horizontal" : "vertical"));
  }

  private double hour() {
    return HeadlessFx.call(() -> shown.hour());
  }

  private double day() {
    return HeadlessFx.call(() ->
        across(visibleHeadings().get(1).getBoundsInParent())
            - across(visibleHeadings().get(0).getBoundsInParent()));
  }

  private List<Node> visibleHeadings() {
    return all(view).filter(DayHeading.class::isInstance).filter(Node::isVisible).toList();
  }

  private String notice() {
    return HeadlessFx.call(() -> shown.gestures().noticeProperty().get().text());
  }

  private boolean has(Node node, PseudoClass state) {
    return HeadlessFx.call(() -> node.getPseudoClassStates().contains(state));
  }

  private void awaitFile(String expected) {
    HeadlessFx.waitUntil("content of the file", () -> files.read(file).equals(expected));
  }

  private void awaitSettled() {
    HeadlessFx.waitUntil("nothing pending", () -> shown.gestures().ghosts().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private static byte[] bytes(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private String oracle(String name, String text) {
    return files.read(CASES.resolve(name).resolve(text));
  }

  // --- The pointer -------------------------------------------------------------

  /** Where a chip is taken, on the axis of time: at its start, or its end. */
  private enum At {
    TOP,
    MIDDLE,
    BOTTOM
  }

  private Node held;
  private Point2D pointer;

  /**
   * Fires at the node that was pressed, as JavaFX does with a drag, whatever is under the pointer.
   */
  private void fire(EventType<MouseEvent> type, boolean alt) {
    Point2D screen = held.getScene().getRoot().localToScreen(pointer);
    Event.fireEvent(
        held,
        new MouseEvent(
            type,
            pointer.getX(),
            pointer.getY(),
            screen.getX(),
            screen.getY(),
            type == MouseEvent.MOUSE_MOVED ? MouseButton.NONE : MouseButton.PRIMARY,
            type == MouseEvent.MOUSE_MOVED ? 0 : 1,
            false,
            false,
            alt,
            false,
            type != MouseEvent.MOUSE_RELEASED && type != MouseEvent.MOUSE_MOVED,
            false,
            false,
            true,
            false,
            type == MouseEvent.MOUSE_PRESSED,
            new PickResult(held, pointer.getX(), pointer.getY())));
  }

  private void point(Node node, At at) {
    held = node;
    pointer =
        HeadlessFx.call(() -> {
          Bounds bounds = node.localToScene(node.getLayoutBounds());
          boolean turned = shown.isTurned();
          double start = turned ? bounds.getMinX() : bounds.getMinY();
          double end = turned ? bounds.getMaxX() : bounds.getMaxY();
          double time =
              switch (at) {
                case TOP -> start + 2;
                case MIDDLE -> (start + end) / 2;
                case BOTTOM -> end - 2;
              };
          return turned
              ? new Point2D(time, bounds.getCenterY())
              : new Point2D(bounds.getCenterX(), time);
        });
    on(() -> fire(MouseEvent.MOUSE_MOVED, false));
  }

  private void press(Node node, At at) {
    point(node, at);
    on(() -> fire(MouseEvent.MOUSE_PRESSED, false));
  }

  private void move(double days, double hours) {
    move(days, hours, false);
  }

  private void move(double days, double hours, boolean alt) {
    double time = hours * hour();
    double across = days * day();
    pointer = shown.isTurned() ? pointer.add(time, across) : pointer.add(across, time);
    on(() -> fire(MouseEvent.MOUSE_DRAGGED, alt));
  }

  private void release() {
    on(() -> fire(MouseEvent.MOUSE_RELEASED, false));
  }

  private void drag(Node node, At at, double days, double hours) {
    press(node, at);
    move(days / 2, hours / 2);
    move(days - days / 2, hours - hours / 2);
    release();
  }

  /** Returns the arrow that does here what one does in the time grid. */
  private KeyCode turned(KeyCode key) {
    if (!shown.isTurned()) {
      return key;
    }
    return switch (key) {
      case UP -> KeyCode.LEFT;
      case DOWN -> KeyCode.RIGHT;
      case LEFT -> KeyCode.UP;
      case RIGHT -> KeyCode.DOWN;
      default -> key;
    };
  }

  /** Types with Alt held, without releasing it. */
  private void holdAlt(boolean shift, KeyCode... keys) {
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      if (shift) {
        robot.keyPress(KeyCode.SHIFT);
      }
      for (KeyCode key : keys) {
        robot.keyType(turned(key));
      }
      if (shift) {
        robot.keyRelease(KeyCode.SHIFT);
      }
    });
  }

  private void releaseAlt() {
    on(() -> new Robot().keyRelease(KeyCode.ALT));
  }

  private void select(String title) {
    on(() -> assertTrue(shown.select(row -> row.plainTitle().equals(title))));
  }

  // --- The bytes that Emacs writes (plan/FIDELITY.md F05, F06, F07) ----------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "move-schedule-keeps-length",
        "move-schedule-end",
        "move-deadline-keeps-time",
        "schedule-typed-keeps-range",
        "move-day-body",
        "move-minute-prefix",
        "move-end-minute",
        "move-day-range-both",
        "move-minute-range-both",
        "move-new-end-at-timestamp",
        "move-new-range-to-midnight"
      })
  void aDragWritesWhatEmacsWrites(String name) {
    open(
        oracle(name, "input.org"),
        name.startsWith("move-schedule") || name.startsWith("move-deadline") ? LOG : "");
    on(() -> bar().setValue(0));
    on(() -> bar().setValue(name.contains("midnight") ? bar().getMax() : 6 * shown.hour()));

    switch (name) {
      case "move-schedule-keeps-length" -> drag(chip("Walk"), At.MIDDLE, 2, 4.25);
      case "move-schedule-end" -> drag(chip("Walk"), At.BOTTOM, 0, 1.5);
      case "move-deadline-keeps-time" -> drag(chip("Walk"), At.MIDDLE, 2, 0);
      case "schedule-typed-keeps-range" -> drag(chip("Walk"), At.MIDDLE, 1, 0.1);
      case "move-day-body" -> drag(chip("Walk"), At.MIDDLE, 3, -0.1);
      case "move-minute-prefix" -> drag(chip("Walk"), At.MIDDLE, 0, 0.75);
      case "move-end-minute" -> drag(chip("Walk"), At.BOTTOM, 0, 0.25);
      // Any of its days moves the whole range.
      case "move-day-range-both" -> drag(chips("Walk").get(1), At.MIDDLE, 2, 0);
      case "move-minute-range-both" -> {
        on(() -> bar().setValue(0));
        drag(chip("Walk"), At.MIDDLE, 0, 2.25);
      }
      case "move-new-end-at-timestamp" -> drag(chip("Walk"), At.BOTTOM, 0, 0.5);
      case "move-new-range-to-midnight" -> drag(chip("Walk"), At.MIDDLE, 0, 1.5);
      default -> throw new IllegalArgumentException(name);
    }

    awaitFile(oracle(name, "expected.org"));
    assertArrayEquals(bytes(CASES.resolve(name).resolve("expected.org")), bytes(file));
    awaitSettled();
    assertEquals("", notice());
    // The user is still on the entry, where it is now.
    assertEquals("Walk", HeadlessFx.call(() -> shown.cursor().row().orElseThrow().plainTitle()));
  }

  /** A reminder of the system at the place where an entry is dropped is as if it were not there. */
  @Test
  void anEntryIsDroppedOnTheHoursUnderAReminder() {
    others.with(SystemReminder.at("Call", THURSDAY.atTime(13, 0), "Errands"));
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    on(() -> bar().setValue(8 * shown.hour()));
    assertTrue(bounds(chip("Call")).getWidth() > 0);

    drag(chip("Walk"), At.MIDDLE, 0, 2.5);
    awaitFile("* Walk\n<2024-02-29 Thu 12:30-13:30>\n");
    awaitSettled();
    assertEquals("", notice());
    assertEquals("Walk", HeadlessFx.call(() -> shown.cursor().row().orElseThrow().plainTitle()));
    assertEquals("13:00", chip("Call").item().time());
  }

  /** Several steps are one change, with one record. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "move-schedule-end",
        "move-minute-prefix",
        "move-deadline-keeps-time",
        "move-new-end-at-timestamp"
      })
  void theKeyboardWritesTheSame(String name) {
    String input = oracle(name, "input.org");
    open(input, name.contains("schedule") || name.contains("deadline") ? LOG : "");
    select("Walk");

    switch (name) {
      case "move-schedule-end" ->
          holdAlt(
              true,
              KeyCode.DOWN,
              KeyCode.DOWN,
              KeyCode.DOWN,
              KeyCode.DOWN,
              KeyCode.DOWN,
              KeyCode.DOWN);
      case "move-minute-prefix" -> holdAlt(false, KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
      case "move-deadline-keeps-time" -> holdAlt(false, KeyCode.RIGHT, KeyCode.RIGHT);
      case "move-new-end-at-timestamp" -> holdAlt(true, KeyCode.DOWN, KeyCode.DOWN);
      default -> throw new IllegalArgumentException(name);
    }
    assertEquals(input, files.read(file));
    assertFalse(notice().isEmpty());
    releaseAlt();

    awaitFile(oracle(name, "expected.org"));
    awaitSettled();
    assertEquals("", notice());
  }

  /** The steps of the preferences change the time that is chosen, not how it is written. */
  @Test
  void theStepsAreThoseOfThePreferences() {
    open(
        "* Walk\nMeet <2024-02-29 Thu 10:05-12:00 +1w -2d> there.\n",
        "[calendar.gestures]\ndrag_step_minutes = 30\nfine_step_minutes = 1");

    drag(chip("Walk"), At.MIDDLE, 0, 0.8);
    awaitFile("* Walk\nMeet <2024-02-29 Thu 11:00-12:55 +1w -2d> there.\n");
    awaitSettled();

    press(chip("Walk"), At.MIDDLE);
    move(0, 0.1, true);
    move(0, 0.1, true);
    release();
    awaitFile("* Walk\nMeet <2024-02-29 Thu 11:12-13:07 +1w -2d> there.\n");
    awaitSettled();

    select("Walk");
    holdAlt(false, KeyCode.DOWN);
    releaseAlt();
    awaitFile("* Walk\nMeet <2024-02-29 Thu 11:30-13:25 +1w -2d> there.\n");
  }

  @Test
  void theMouseMovesNoEntryIfItMustNot() {
    String text = "* Walk\n<2024-02-29 Thu 10:00-12:00>\n";
    open(text, "calendar.gestures.drag_entries = false");

    press(chip("Walk"), At.MIDDLE);
    move(0, 1);
    assertEquals(List.of(), ghosts());
    release();
    press(chip("Walk"), At.BOTTOM);
    assertNotEquals(Cursor.V_RESIZE, HeadlessFx.call(view::getCursor));
    assertNotEquals(Cursor.H_RESIZE, HeadlessFx.call(view::getCursor));
    move(0, 1);
    assertEquals(List.of(), ghosts());
    release();
    assertEquals("", notice());

    // The keys still do: their first change is the only one.
    select("Walk");
    holdAlt(false, KeyCode.DOWN);
    releaseAlt();
    awaitFile("* Walk\n<2024-02-29 Thu 10:15-12:15>\n");
  }

  /** Oracle {@code move-new-range-at-timestamp}: another start is typed with the same end. */
  @Test
  void theStartMovesAlone() {
    open("* Walk\nMeet <2024-02-29 Thu 10:00-12:00 +1w -2d> there.\n");
    // The hours among the lines of a day open at this entry: at the edge a drag scrolls them.
    on(() -> bar().setValue(7.5 * shown.hour()));

    drag(chip("Walk"), At.TOP, 0, -1.1);

    awaitFile("* Walk\nMeet <2024-02-29 Thu 09:00-12:00 +1w -2d> there.\n");
  }

  /** Oracle {@code move-minute-prefix}, on one of the two timestamps. */
  @Test
  void theEdgesOfARangeOfDatesAreItsTimestamps() {
    open("* Walk\n<2024-02-29 Thu 21:00>--<2024-03-01 Fri 06:30>\n");
    on(() -> bar().setValue(bar().getMax()));
    drag(chip("Walk"), At.TOP, 0, 1);
    awaitFile("* Walk\n<2024-02-29 Thu 22:00>--<2024-03-01 Fri 06:30>\n");
    awaitSettled();

    on(() -> bar().setValue(0));
    drag(chip("Walk"), At.BOTTOM, 0, 1.25);
    awaitFile("* Walk\n<2024-02-29 Thu 22:00>--<2024-03-01 Fri 07:45>\n");
  }

  /** Only the date that is dragged changes, among several of one entry. */
  @Test
  void theOtherDatesOfTheEntryStay() {
    open(
        "* TODO Walk é\nSCHEDULED: <2024-02-27 Tue> DEADLINE: <2024-03-02 Sat>\n"
            + "<2024-02-28 Wed 10:00> <2024-03-01 Fri 10:00>\n");

    EntryChip friday =
        chips("Walk é").stream()
            .filter(chip -> chip.item().reason().day().equals(Optional.of(WEEK.plusDays(4))))
            .findFirst()
            .orElseThrow();
    drag(friday, At.MIDDLE, 1, 1);

    awaitFile(
        "* TODO Walk é\nSCHEDULED: <2024-02-27 Tue> DEADLINE: <2024-03-02 Sat>\n"
            + "<2024-02-28 Wed 10:00> <2024-03-02 Sat 11:00>\n");
    awaitSettled();
    assertEquals(Optional.of(WEEK.plusDays(5)), HeadlessFx.call(() -> shown.cursor().day()));
  }

  // --- Snapping, and what writes nothing ---------------------------------------------

  @Test
  void theTimeThatResultsSnapsAndAltIsFiner() {
    open("* Walk\n<2024-02-29 Thu 10:05>\n");
    press(chip("Walk"), At.MIDDLE);
    move(0, 0.25);
    assertEquals("10:15", HeadlessFx.call(() -> ghostTime()));
    move(0, 0, true);
    assertEquals("10:20", HeadlessFx.call(() -> ghostTime()));
    move(0, -0.25);
    assertEquals(List.of(), ghosts());
    move(1, 0);
    assertEquals("10:05", HeadlessFx.call(() -> ghostTime()));
    move(-1, 0.25);
    release();

    awaitFile("* Walk\n<2024-02-29 Thu 10:15>\n");
  }

  private String ghostTime() {
    return shown.gestures().ghosts().getFirst().shown().time();
  }

  @Test
  void theChipFollowsThePointer() {
    open("* Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    EntryChip chip = chip("Walk");
    Bounds before = bounds(chip);

    press(chip, At.MIDDLE);
    assertEquals(List.of(), ghosts());
    move(-1, 2);

    Bounds ghost = bounds(ghost());
    assertEquals(across(before) - day(), across(ghost), 1);
    assertEquals(along(before) + 2 * hour(), along(ghost), 1);
    assertTrue(has(chip, AWAY));
    assertFalse(has(ghost(), WRITING));
    assertEquals("* Walk\n<2024-02-29 Thu 10:00-11:00>\n", files.read(file));
  }

  @Test
  void escapeAndAReturnWriteNothing() {
    String text = "* TODO Walk\nSCHEDULED: <2024-02-29 Thu 10:00-11:00 +1w>\n";
    open(text, LOG);
    AtomicInteger outcomes = new AtomicInteger();
    HeadlessFx.run(() -> session.writer().setOnOutcome((_, _) -> outcomes.incrementAndGet()));

    press(chip("Walk"), At.MIDDLE);
    move(1, 1);
    assertEquals(1, ghosts().size());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), ghosts());
    move(1, 1);
    assertEquals(List.of(), ghosts());
    release();
    assertFalse(has(chip("Walk"), AWAY));

    press(chip("Walk"), At.MIDDLE);
    move(1, 1);
    move(-1, -1);
    release();
    assertEquals(List.of(), ghosts());

    select("Walk");
    holdAlt(false, KeyCode.DOWN, KeyCode.RIGHT);
    assertEquals(1, ghosts().size());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), ghosts());
    releaseAlt();
    holdAlt(false, KeyCode.DOWN, KeyCode.UP);
    releaseAlt();
    assertEquals(List.of(), ghosts());

    // A write would come before this one.
    HeadlessFx.run(() ->
        session
            .writer()
            .submit(Change.state(shown.cursor().entry().orElseThrow(), Optional.empty()), _ -> {}));
    HeadlessFx.waitUntil("one change", () -> outcomes.get() > 0);
    assertEquals(text.replace("TODO ", ""), files.read(file));
    assertEquals(1, outcomes.get());
  }

  @Test
  void whatTheKeyboardHoldsGoesBackWhenTheFocusLeaves() {
    String text = "* Walk\n<2024-02-29 Thu 10:00>\n";
    open(text);
    select("Walk");
    holdAlt(false, KeyCode.DOWN);
    assertEquals("Thursday 29 February 2024, 10:15", notice());

    on(() -> {
      Label other = new Label();
      other.setFocusTraversable(true);
      ((StackPane) scene.getRoot()).getChildren().addFirst(other);
      other.requestFocus();
    });
    assertEquals(List.of(), ghosts());
    assertEquals("", notice());
    releaseAlt();
    assertEquals(text, files.read(file));
  }

  @Test
  void theKeyboardStaysInTheDaysShownAndLeavesTheSelectionWithoutAlt() {
    open("* Walk\n<2024-03-03 Sun 23:40>\n* Run\n<2024-03-03 Sun 9:00>\n");
    select("Walk");
    holdAlt(false, KeyCode.RIGHT, KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("Sunday 3 March 2024, 23:45", notice());
    releaseAlt();
    awaitFile("* Walk\n<2024-03-03 Sun 23:45>\n* Run\n<2024-03-03 Sun 9:00>\n");
  }

  // --- Lanes ---------------------------------------------------------------------

  @Test
  void aWholeDayGoesToAnotherDayAndNeverToTheHours() {
    String text = "* TODO Walk\nSCHEDULED: <2024-02-29 Thu>\n";
    open(text);
    press(chip("Walk"), At.MIDDLE);
    move(1, 0);
    double line = along(bounds(chip("Walk")));
    assertEquals(line, along(bounds(ghost())));
    move(0, 5);
    assertEquals(List.of(), ghosts());
    release();
    assertEquals(text, files.read(file));

    select("Walk");
    holdAlt(false, KeyCode.DOWN);
    assertEquals("Only the day can be changed here.", notice());
    releaseAlt();

    drag(chip("Walk"), At.MIDDLE, -3, 0);
    awaitFile("* TODO Walk\nSCHEDULED: <2024-02-26 Mon>\n");
  }

  /** The agenda reads a time in the title, which no operation on dates changes. */
  @Test
  void aTimeOfTheTitleStaysThereAndTheDayMoves() {
    open("* Walk at 10:00\n<2024-02-29 Thu>\n");
    EntryChip chip = chip("Walk at 10:00");
    point(chip, At.BOTTOM);
    assertNull(HeadlessFx.call(view::getCursor));

    press(chip, At.MIDDLE);
    move(1, 3);
    assertEquals(along(bounds(chip)), along(bounds(ghost())));
    assertEquals(
        "The time is in the title of the entry: only the day can be changed here.", notice());
    release();

    awaitFile("* Walk at 10:00\n<2024-03-01 Fri>\n");
  }

  // --- What cannot be moved --------------------------------------------------------

  private void assertRefused(EntryChip chip, String text) {
    String before = files.read(file);
    press(chip, At.MIDDLE);
    // It is at hand before the drag starts.
    assertEquals(text, HeadlessFx.call(chip::getAccessibleHelp));
    assertEquals("", notice());
    move(1, 1);
    assertEquals(List.of(), ghosts());
    assertEquals(text, notice());
    Label label = HeadlessFx.call(() -> (Label) view.lookup(".grid-notice"));
    assertTrue(HeadlessFx.call(label::isVisible));
    assertEquals(text, HeadlessFx.call(label::getText));
    release();
    assertFalse(has(chip, AWAY));

    holdAlt(false, KeyCode.DOWN);
    assertEquals(List.of(), ghosts());
    assertEquals(text, notice());
    releaseAlt();
    assertEquals(text, notice());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals("", notice());
    assertEquals(before, files.read(file));
  }

  @Test
  void aReadOnlyFileRefusesBeforeTheDragStarts() {
    Path protectedFile = files.write("b.org", "* Walk\n<2024-02-29 Thu 10:00>\n");
    assertTrue(protectedFile.toFile().setWritable(false));
    open("* Nothing\n");
    file = protectedFile;

    point(chip("Walk"), At.BOTTOM);
    assertNull(HeadlessFx.call(view::getCursor));
    assertRefused(chip("Walk"), messages.text("read-only.protected"));
  }

  @Test
  void aFileWhoseWritesAreStoppedRefusesToo() {
    open("* Walk\n<2024-02-29 Thu 10:00>\n");
    files.preferences("[workspace]\nroots = 3\n");
    session.refresh();
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);

    assertRefused(chip("Walk"), messages.text("write.blocked.invalid-preferences"));
  }

  @Test
  void aRepeatRefusesAndNamesItsDate() {
    open("* Walk\n<2024-02-27 Tue 10:00 +2d>\n");
    List<EntryChip> chips = chips("Walk");
    assertEquals(3, chips.size());

    assertRefused(
        chips.get(1),
        "This is a repeat of Tuesday 27 February 2024. Move the entry on that day: its repeats"
            + " follow.");
    drag(chips("Walk").getFirst(), At.MIDDLE, 1, 0);
    awaitFile("* Walk\n<2024-02-28 Wed 10:00 +2d>\n");
    awaitSettled();
    assertEquals(3, chips("Walk").size());
  }

  /** The agenda has only a reminder of the late date on today, which is Thursday. */
  @ParameterizedTest
  @CsvSource({
    "SCHEDULED, ' 10:00 +2d'",
    "SCHEDULED, ' ++2d'",
    "DEADLINE, ' 10:00 .+2d'",
    "DEADLINE, ' +2d'"
  })
  void aLateRepeatDueTodayRefusesAsAnyRepeat(String keyword, String cookies) {
    open("* TODO Walk\n" + keyword + ": <2024-02-27 Tue" + cookies + ">\n");
    List<EntryChip> chips = chips("Walk");
    assertEquals(3, chips.size());
    assertEquals(Optional.of(THURSDAY), chips.get(1).item().reason().day());

    point(chips.get(1), At.BOTTOM);
    assertNull(HeadlessFx.call(view::getCursor));
    assertRefused(
        chips.get(1),
        "This is a repeat of Tuesday 27 February 2024. Move the entry on that day: its repeats"
            + " follow.");
  }

  /** Emacs would remove CLOSED with the change (oracle {@code schedule-add-to-closed}). */
  @Test
  void aClosedEntryKeepsItsDates() {
    open(
        "* DONE Walk\nCLOSED: [2024-02-29 Thu 11:00] SCHEDULED: <2024-02-29 Thu 10:00>\n",
        "[agenda]\nskip_scheduled_if_done = false");

    assertRefused(
        chip("Walk"), "The entry is closed, and another date would remove its closing date.");
  }

  /**
   * What was done has a date, but not one that a drag could change; nor could a key, or an edge.
   */
  @Test
  void aClosingDateIsNothingToMove() {
    closed = true;
    open("* DONE Walk\nCLOSED: [2024-02-29 Thu 11:00]\n* DONE Run\nCLOSED: [2024-02-28 Wed]\n");
    String before = files.read(file);

    assertRefused(chip("Walk"), "Closed on Thursday 29 February 2024: there is nothing to move.");
    assertRefused(chip("Run"), "Closed on Wednesday 28 February 2024: there is nothing to move.");
    drag(chip("Walk"), At.BOTTOM, 0, 1);
    HeadlessFx.type(KeyCode.ESCAPE);
    drag(chip("Walk"), At.MIDDLE, 1, 0);
    HeadlessFx.type(KeyCode.ESCAPE);
    on(() -> shown.select(row -> row.plainTitle().equals("Walk")));
    holdAlt(false, KeyCode.DOWN, KeyCode.RIGHT);
    assertEquals(List.of(), ghosts());
    assertEquals("Closed on Thursday 29 February 2024: there is nothing to move.", notice());
    assertEquals(before, files.read(file));
  }

  /** The entry is there twice; its scheduled date refuses for its own reason. */
  @Test
  void theScheduledDateOfAClosedEntryHasItsOwnWords() {
    closed = true;
    open(
        "* DONE Walk\nCLOSED: [2024-02-29 Thu 14:00] SCHEDULED: <2024-02-28 Wed 10:00>\n",
        "[agenda]\nskip_scheduled_if_done = false");
    List<EntryChip> chips = chips("Walk");

    assertEquals(2, chips.size());
    for (EntryChip chip : chips) {
      assertRefused(
          chip,
          chip.item().isClosed()
              ? "Closed on Thursday 29 February 2024: there is nothing to move."
              : messages.text("calendar.move.closed"));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "<2024-02-29 Thu 10:00 some words>",
        "<2024-02-29 Thu 10:00>-<2024-02-29 Thu 11:00>",
        "<2024-02-29 Thu 10:00-09:00>"
      })
  void whatAnOperationWouldRefuseIsRefusedBefore(String stamp) {
    open("* Walk\n" + stamp + "\n");

    assertRefused(
        chip("Walk"),
        messages.text(
            stamp.endsWith("09:00>") ? "calendar.move.end-before-start" : "calendar.move.unusual"));
  }

  /** What replaces the first would leave the second, which the agenda shows. */
  @Test
  void twoDatesOfOneKindAreRefused() {
    open("* TODO Walk\nSCHEDULED: <2024-02-28 Wed> SCHEDULED: <2024-02-29 Thu>\n");

    assertRefused(chip("Walk"), messages.text("calendar.move.unusual"));
  }

  // --- On its way --------------------------------------------------------------------

  /** Holds the first write until the latch opens. */
  private CountDownLatch holdWrites(WritePolicy.Answer then) {
    CountDownLatch answer = new CountDownLatch(1);
    files.policy =
        _ ->
            (_, _) -> {
              try {
                answer.await();
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
              return then;
            };
    return answer;
  }

  @Test
  void theChipLooksPendingUntilTheSnapshotArrives() {
    CountDownLatch answer = holdWrites(new WritePolicy.Answer.Allow());
    open("* Walk\n<2024-02-29 Thu 10:00>\n* Run\n<2024-02-29 Thu 15:00>\n");
    drag(chip("Walk"), At.MIDDLE, 1, 1);
    assertTrue(has(ghost(), WRITING));
    assertTrue(has(chip("Walk"), AWAY));

    // A second change of the same entry waits for the first; the others are free.
    press(chip("Walk"), At.MIDDLE);
    move(-1, 0);
    assertEquals(messages.text("calendar.move.writing"), notice());
    release();
    press(chip("Run"), At.MIDDLE);
    move(-1, 0);
    assertEquals(2, ghosts().size());
    HeadlessFx.type(KeyCode.ESCAPE);
    release();

    // The days shown again from the files as they were.
    TimeGridModel old = HeadlessFx.call(() -> shown.model());
    showLatest();
    HeadlessFx.waitUntil("again", () -> shown.model() != old);
    assertTrue(has(ghost(), WRITING));

    showing = false;
    CountDownLatch told = new CountDownLatch(1);
    HeadlessFx.run(() -> session.writer().setOnOutcome((_, _) -> told.countDown()));
    answer.countDown();
    awaitFile("* Walk\n<2024-03-01 Fri 11:00>\n* Run\n<2024-02-29 Thu 15:00>\n");
    HeadlessFx.waitUntil("told", () -> told.getCount() == 0);
    assertTrue(has(ghost(), WRITING));

    showLatest();
    awaitSettled();
    Bounds at = bounds(chip("Walk"));
    assertFalse(has(chip("Walk"), AWAY));
    assertEquals(across(bounds(chip("Run"))) + day(), across(at), 1);
    assertEquals(along(bounds(chip("Run"))) - 4 * hour(), along(at), 1);
  }

  @Test
  void aRefusalBringsTheChipBackWithItsText() {
    String text = "* TODO Walk\nSCHEDULED: <2024-02-29 Thu 10:00> some words\n";
    open(text);

    drag(chip("Walk"), At.MIDDLE, 1, 1);

    HeadlessFx.waitUntil("told", () -> !shown.gestures().noticeProperty().get().text().isEmpty());
    assertEquals("The line of the dates holds a text that would be lost.", notice());
    assertEquals(List.of(), ghosts());
    assertFalse(has(chip("Walk"), AWAY));
    assertEquals(text, files.read(file));
    assertEquals(notice(), HeadlessFx.call(() -> chipHelp()));
  }

  private String chipHelp() {
    return ((Node) view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM))
        .getAccessibleHelp();
  }

  /** The user is asked for the note that the preferences want, and may say no. */
  @Test
  void aNoteThatIsNotGivenBringsTheChipBack() {
    String text = "* TODO Walk\nSCHEDULED: <2024-02-29 Thu 10:00>\n";
    open(text, "log.reschedule = \"note\"");
    AtomicInteger outcomes = new AtomicInteger();
    HeadlessFx.run(() -> session.writer().setOnOutcome((_, _) -> outcomes.incrementAndGet()));

    drag(chip("Walk"), At.MIDDLE, 1, 1);

    HeadlessFx.waitUntil("given up", () -> outcomes.get() == 1);
    awaitSettled();
    assertEquals("", notice());
    assertEquals(text, files.read(file));
  }

  /** Another program changes the file while the user drags. */
  @Test
  void aDragGoesOnIfItsDateIsStillThereAndElseEnds() {
    open("* Walk\n<2024-02-29 Thu 10:00>\n* Run\n");
    press(chip("Walk"), At.MIDDLE);
    move(1, 1);
    files.edit(file, "* Run\n", "* Run fast\n");
    refreshShown();
    assertEquals(1, ghosts().size());
    move(0, 1);
    release();
    awaitFile("* Walk\n<2024-03-01 Fri 12:00>\n* Run fast\n");
    awaitSettled();

    press(chip("Walk"), At.MIDDLE);
    move(-1, 0);
    files.edit(file, "12:00", "13:00");
    refreshShown();
    assertEquals(List.of(), ghosts());
    assertEquals(messages.text("calendar.move.changed"), notice());
    move(-1, 0);
    release();
    assertEquals("* Walk\n<2024-03-01 Fri 13:00>\n* Run fast\n", files.read(file));
  }

  private void refreshShown() {
    TimeGridModel old = HeadlessFx.call(() -> shown.model());
    files.refresh(session, file);
    HeadlessFx.waitUntil("shown", () -> shown.model() != old);
    HeadlessFx.awaitLayout(scene);
  }

  // --- Scrolling ----------------------------------------------------------------------

  /** The chip that was pressed shows another entry by then: the drag holds the first one. */
  @Test
  void aDragScrollsAtTheEdgeAndHoldsItsItem() {
    StringBuilder text = new StringBuilder("* Walk\n<2024-02-29 Thu 08:00-08:30>\n");
    for (int hour = 12; hour < 24; hour++) {
      text.append("* E" + hour + "\n<2024-02-29 Thu " + hour + ":00-" + hour + ":30>\n");
    }
    open(text.toString());
    on(() -> bar().setValue(7.5 * shown.hour()));
    EntryChip chip = chip("Walk");
    press(chip, At.MIDDLE);
    Bounds hours = bounds(HeadlessFx.call(() -> view.lookup(".grid-viewport")));
    pointer =
        shown.isTurned()
            ? new Point2D(hours.getMaxX() - 10, pointer.getY())
            : new Point2D(pointer.getX(), hours.getMaxY() - 10);
    on(() -> fire(MouseEvent.MOUSE_DRAGGED, false));

    HeadlessFx.waitUntil("the end", () -> bar().getValue() == bar().getMax());
    HeadlessFx.awaitLayout(scene);
    assertFalse(chip.isVisible() && chip.item().row().plainTitle().equals("Walk"));
    assertEquals("Walk", ghost().item().row().plainTitle());
    release();

    awaitFile(text.toString().replace("08:00-08:30", "23:30-24:00"));
  }

  @Test
  void itStopsScrollingAwayFromTheEdge() {
    open("* Walk\n<2024-02-29 Thu 10:00>\n");
    press(chip("Walk"), At.MIDDLE);
    Point2D middle = pointer;
    double start = along(bounds(HeadlessFx.call(() -> view.lookup(".grid-viewport"))));
    pointer =
        shown.isTurned()
            ? new Point2D(start + 5, pointer.getY())
            : new Point2D(pointer.getX(), start + 5);
    double before = bar().getValue();
    on(() -> fire(MouseEvent.MOUSE_DRAGGED, false));
    HeadlessFx.waitUntil("scrolled", () -> bar().getValue() < before);
    pointer = middle;
    on(() -> fire(MouseEvent.MOUSE_DRAGGED, false));
    double now = HeadlessFx.call(() -> bar().getValue());
    for (int i = 0; i < 5; i++) {
      HeadlessFx.awaitLayout(scene);
    }
    assertEquals(now, HeadlessFx.call(() -> bar().getValue()));
    release();
  }

  @Test
  void theEdgesOfAChipShowThatTheyResizeIt() {
    open("* Walk\n<2024-02-29 Thu 10:00-12:00>\n* Run\n<2024-02-29 Thu 14:00>\n");
    point(chip("Walk"), At.TOP);
    assertEquals(
        shown.isTurned() ? Cursor.H_RESIZE : Cursor.V_RESIZE, HeadlessFx.call(view::getCursor));
    point(chip("Walk"), At.MIDDLE);
    assertNull(HeadlessFx.call(view::getCursor));
    point(chip("Run"), At.BOTTOM);
    assertEquals(
        shown.isTurned() ? Cursor.H_RESIZE : Cursor.V_RESIZE, HeadlessFx.call(view::getCursor));
    // Without an end there is no range whose start could move.
    point(chip("Run"), At.TOP);
    assertNull(HeadlessFx.call(view::getCursor));
  }

  // --- Repeats (M6-T07) ------------------------------------------------------------------

  /** Oracle {@code repeat-plus-week}: a repeat stands for its entry. */
  @Test
  void completingARepeatCompletesItsEntry() {
    first = WEEK.plusDays(7);
    open(oracle("repeat-plus-week", "input.org"));
    select("Walk");
    assertTrue(HeadlessFx.call(() -> shown.cursor().item().orElseThrow().isRepeat()));
    HeadlessFx.run(() ->
        session
            .writer()
            .submit(
                Change.state(shown.cursor().entry().orElseThrow(), Optional.of("DONE")), _ -> {}));

    awaitFile(oracle("repeat-plus-week", "expected.org"));
  }

  // --- Logs and images ---------------------------------------------------------------------

  @Test
  void noDescriptionHasTextOfAnEntry() {
    open("* Secretword\n<2024-02-29 Thu 10:00>\n");
    press(chip("Secretword"), At.MIDDLE);
    move(1, 1);
    List<String> texts =
        HeadlessFx.call(() ->
            Stream.of(
                    shown.gestures().ghosts().toString(),
                    shown.gestures().toString(),
                    new MovableDate(shown.gestures().ghosts().getFirst().origin()).toString(),
                    shown.gestures().noticeProperty().get().toString())
                .toList());
    release();

    assertTrue(texts.stream().noneMatch(text -> text.toLowerCase(Locale.ROOT).contains("secret")));
  }

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    CountDownLatch answer = holdWrites(new WritePolicy.Answer.Allow());
    open(
        "* TODO Call the printer\nSCHEDULED: <2024-02-27 Tue 10:00-11:30>\n"
            + "* Choir\n<2024-02-26 Mon 13:00-14:00 +2d>\n"
            + "* Water the plants\n<2024-02-27 Tue +2d>\n"
            + "* TODO Report\nDEADLINE: <2024-02-29 Thu 17:00>\n"
            + "* Standing meeting\n<2024-02-29 Thu 9:00-9:30 +1d>\n"
            + "* TODO Read the draft\nSCHEDULED: <2024-02-29 Thu 11:00>\n");
    String name = imageName() + "-move-" + language.name().toLowerCase(Locale.ROOT);
    Snapshots.save(imageName() + "-repeats-" + language.name().toLowerCase(Locale.ROOT), scene);

    press(chip("Call the printer"), At.MIDDLE);
    move(2, 5);
    Snapshots.save(name + "-drag", scene);
    release();
    press(chip("Report"), At.MIDDLE);
    move(1, 0);
    release();
    assertEquals(2, ghosts().size());
    Snapshots.save(name + "-pending", scene);
    press(chips("Choir").get(1), At.MIDDLE);
    move(1, 0);
    release();
    Snapshots.save(name + "-refused", scene);
    answer.countDown();
    awaitSettled();
  }
}
