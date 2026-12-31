package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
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
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.WriterChanges;
import orgami.engine.view.AgendaItem;
import orgami.store.WritePolicy;

/**
 * Entries moved to other days of a month, down to the bytes of the file, as {@link
 * TimeGridMoveTest} does for the week. What is expected is what Emacs wrote in the cases of the
 * oracle.
 */
@ExtendWith(HeadlessFx.class)
class MonthGridMoveTest extends ShownView<MonthGridView> {
  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final LocalDate THURSDAY = LocalDate.of(2024, 2, 29);
  private static final YearMonth FEBRUARY = YearMonth.of(2024, 2);
  private static final String LOG = "log.reschedule = \"time\"\nlog.redeadline = \"time\"";
  private static final String WALK = "* Walk\n<2024-02-14 Wed 10:00>\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Path file;

  /** One model after the other, in the order of the states. */
  private final ExecutorService background = Executors.newSingleThreadExecutor();

  private AgendaList rows = AgendaList.EMPTY;
  private volatile boolean showing = true;
  private boolean closed;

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

  private void open(String text, String settings) {
    file = files.write("a.org", text);
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    session = files.open();
    show(
        () -> {
          MonthGridView grid = new MonthGridView(messages);
          grid.setDateChanges(
              new WriterChanges(session.writer(), () -> session.stateProperty().get(), messages));
          session.stateProperty().subscribe(state -> next(grid, state));
          return grid;
        },
        1000,
        800);
    HeadlessFx.waitUntil("days", () -> !view.modelProperty().get().days().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void next(MonthGridView grid, SessionState state) {
    if (!showing) {
      return;
    }
    background.execute(() -> {
      MonthGridModel model =
          MonthGridRequest.of(FEBRUARY, Filter.NONE, state)
              .withClosed(closed)
              .evaluate(messages, EntryColors.byCategory());
      EntryMatches matches = EntryMatches.between(rows, state.content().listedFiles());
      rows = model.rows();
      Platform.runLater(() -> grid.show(model, matches));
    });
  }

  private List<EntryChip> chips(boolean ghosts) {
    HeadlessFx.awaitLayout(scene);
    return visible(EntryChip.class).stream()
        .filter(chip -> chip.getStyleClass().contains("chip-ghost") == ghosts)
        .toList();
  }

  /** The chips of an entry, in the order of the days. */
  private List<EntryChip> chips(String title) {
    return chips(false).stream()
        .filter(chip -> chip.item().row().plainTitle().equals(title))
        .toList();
  }

  private EntryChip chip(String title) {
    List<EntryChip> found = chips(title);
    assertEquals(1, found.size(), "chips of the entry");
    return found.getFirst();
  }

  private LocalDate dayOf(Node chip) {
    Bounds bounds = bounds(chip);
    return HeadlessFx.call(
        () -> view.dayAt(bounds.getCenterX(), bounds.getCenterY()).orElseThrow());
  }

  private String notice() {
    return HeadlessFx.call(() -> {
      Label label = (Label) view.lookup(".grid-notice");
      String told = view.gestures().noticeProperty().get().text();
      assertEquals(told.isEmpty(), !label.isVisible());
      assertEquals(told, label.getText());
      return told;
    });
  }

  private void awaitFile(String expected) {
    HeadlessFx.waitUntil("content of the file", () -> files.read(file).equals(expected));
  }

  private void awaitSettled() {
    HeadlessFx.waitUntil("nothing pending", () -> view.gestures().ghosts().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private String oracle(String name, String text) {
    return files.read(CASES.resolve(name).resolve(text));
  }

  private String selected() {
    return HeadlessFx.call(
        () -> view.selectionProperty().get().row().map(row -> row.plainTitle()).orElse(""));
  }

  private Node held;
  private Point2D pointer;

  private void fire(EventType<MouseEvent> type) {
    Point2D screen = held.getScene().getRoot().localToScreen(pointer);
    Event.fireEvent(
        held,
        new MouseEvent(
            type,
            pointer.getX(),
            pointer.getY(),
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
            new PickResult(held, pointer.getX(), pointer.getY())));
  }

  private void press(Node node) {
    held = node;
    pointer =
        HeadlessFx.call(() -> {
          Bounds bounds = node.localToScene(node.getLayoutBounds());
          return new Point2D(bounds.getCenterX(), bounds.getCenterY());
        });
    on(() -> fire(MouseEvent.MOUSE_PRESSED));
  }

  private void move(int days, int weeks) {
    Bounds cell = bounds(visible(MonthCell.class).getFirst());
    pointer = pointer.add(days * cell.getWidth(), weeks * cell.getHeight());
    on(() -> fire(MouseEvent.MOUSE_DRAGGED));
  }

  private void moveTo(Node node) {
    Bounds bounds = HeadlessFx.call(() -> node.localToScene(node.getLayoutBounds()));
    pointer = new Point2D(bounds.getCenterX(), bounds.getCenterY());
    on(() -> fire(MouseEvent.MOUSE_DRAGGED));
  }

  private void release() {
    on(() -> fire(MouseEvent.MOUSE_RELEASED));
  }

  private void drag(Node node, int days, int weeks) {
    press(node);
    move(days, weeks);
    release();
  }

  private void holdAlt(KeyCode... keys) {
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      for (KeyCode key : keys) {
        robot.keyType(key);
      }
    });
  }

  private void releaseAlt() {
    on(() -> new Robot().keyRelease(KeyCode.ALT));
  }

  // --- What Emacs writes (plan/FIDELITY.md F07) --------------------------------

  /** Any day of a range moves the whole of it, and a time stays. */
  @ParameterizedTest
  @CsvSource({
    "move-deadline-keeps-time, 0, 2",
    "move-day-body, 0, 3",
    "move-day-range-both, 1, 2",
    "schedule-typed-keeps-range, 0, 1"
  })
  void aDragAndTheKeysWriteWhatEmacsWrites(String name, int which, int days) throws IOException {
    String input = oracle(name, "input.org");
    byte[] expected = Files.readAllBytes(CASES.resolve(name).resolve("expected.org"));
    open(input, name.startsWith("move-deadline") ? LOG : "");
    LocalDate from = dayOf(chips("Walk").get(which));
    drag(chips("Walk").get(which), days, 0);
    awaitFile(oracle(name, "expected.org"));
    assertArrayEquals(expected, Files.readAllBytes(file));
    awaitSettled();
    assertEquals("", notice());
    assertEquals("Walk", selected());
    assertEquals(from.plusDays(days), dayOf(chips("Walk").get(which)));

    files.write("a.org", input);
    files.refresh(session, file);
    HeadlessFx.waitUntil(
        "back",
        () ->
            view.modelProperty().get().days().stream()
                .filter(day -> day.date().equals(from))
                .anyMatch(day -> !day.items().isEmpty()));
    click(chips("Walk").get(which));
    for (int i = 0; i < days; i++) {
      holdAlt(KeyCode.RIGHT);
    }
    assertEquals(input, files.read(file));
    assertFalse(notice().isEmpty());
    releaseAlt();
    awaitFile(oracle(name, "expected.org"));
    awaitSettled();
    assertEquals("", notice());
  }

  @Test
  void theArrowsUpAndDownMoveByAWeek() {
    open(WALK, "");
    click(chip("Walk"));
    holdAlt(KeyCode.DOWN, KeyCode.DOWN, KeyCode.LEFT);
    assertEquals(LocalDate.of(2024, 2, 27), dayOf(chips(true).getFirst()));
    // Not out of the days shown.
    holdAlt(KeyCode.DOWN, KeyCode.DOWN, KeyCode.UP);
    releaseAlt();
    awaitFile("* Walk\n<2024-02-27 Tue 10:00>\n");
  }

  /** The user stays with the date that was moved, not with the entry on the day before. */
  @Test
  void theCursorGoesWithTheDateAndNotWithAnotherOfTheEntry() {
    open("* TODO Walk\nSCHEDULED: <2024-02-14 Wed>\nMeet <2024-02-14 Wed 10:00> there.\n", "");
    EntryChip planned =
        chips("Walk").stream()
            .filter(chip -> chip.item().reason().kind() == AgendaItem.Kind.SCHEDULED)
            .findFirst()
            .orElseThrow();
    drag(planned, 2, 0);
    awaitFile("* TODO Walk\nSCHEDULED: <2024-02-16 Fri>\nMeet <2024-02-14 Wed 10:00> there.\n");
    awaitSettled();
    assertEquals(
        LocalDate.of(2024, 2, 16),
        HeadlessFx.call(() -> view.selectionProperty().get().day().orElseThrow()));
    assertEquals("Walk", selected());
  }

  // --- While it is held --------------------------------------------------------

  @Test
  void theChipFollowsThePointerFromDayToDay() {
    open(WALK, "");
    EntryChip chip = chip("Walk");
    press(chip);
    assertEquals(List.of(), chips(true));
    move(2, 1);
    EntryChip ghost = chips(true).getFirst();
    assertEquals(LocalDate.of(2024, 2, 23), dayOf(ghost));
    assertEquals(bounds(chip).getWidth(), bounds(ghost).getWidth(), 1);
    assertEquals(bounds(chip).getHeight(), bounds(ghost).getHeight());
    assertTrue(states(chip).contains("away"));
    assertFalse(states(ghost).contains("waiting"));
    assertEquals("Walk", selected());

    // Outside the days it is in its place, and stays there.
    move(-20, 0);
    assertEquals(List.of(), chips(true));
    assertFalse(states(chip).contains("away"));
    release();
    assertEquals(WALK, files.read(file));
    assertEquals("", notice());
  }

  /** The weeks below a band are lower, and the band itself is of no day. */
  @ParameterizedTest
  @CsvSource({"2024-02-14, 2024-02-27", "2024-02-27, 2024-02-14"})
  void aDragOverTheBandOfADayWritesWhatItWritesWithoutIt(LocalDate from, LocalDate to) {
    open("* Walk\n" + SampleGrid.stamp(from, "10:00") + "\n", "");
    on(() -> view.openDay(LocalDate.of(2024, 2, 15), new SampleBand("Thursday")));
    press(chip("Walk"));
    moveTo(view.lookup(".month-band"));
    assertEquals(List.of(), chips(true));
    assertFalse(states(chip("Walk")).contains("away"));
    moveTo(
        visible(MonthCell.class).stream()
            .filter(cell -> cell.day().date().equals(to))
            .findFirst()
            .orElseThrow());
    assertEquals(to, dayOf(chips(true).getFirst()));
    release();
    awaitFile("* Walk\n" + SampleGrid.stamp(to, "10:00") + "\n");
    awaitSettled();
    assertEquals(to, dayOf(chip("Walk")));

    holdAlt(KeyCode.LEFT);
    releaseAlt();
    awaitFile("* Walk\n" + SampleGrid.stamp(to.minusDays(1), "10:00") + "\n");
    awaitSettled();
  }

  /** The day may be out of sight when the drag starts. */
  @Test
  void aDragScrollsTheWeeksThatDoNotFit() {
    open("* Walk\n<2024-01-30 Tue 10:00>\n", "");
    on(() -> view.setMaxHeight(420));
    on(() -> view.openDay(LocalDate.of(2024, 1, 31), new SampleBand("Wednesday")));
    MonthCell last = visible(MonthCell.class).getLast();
    assertTrue(bounds(last).getMinY() > 420);
    press(chip("Walk"));
    Bounds edge = HeadlessFx.call(() -> view.localToScene(view.getLayoutBounds()));
    pointer = new Point2D(pointer.getX(), edge.getMaxY() - 3);
    on(() -> fire(MouseEvent.MOUSE_DRAGGED));
    HeadlessFx.waitUntil(
        "the last week",
        () ->
            view.sceneToLocal(last.localToScene(last.getLayoutBounds())).getMaxY() <= 421
                && view.gestures().ghosts().stream()
                    .anyMatch(ghost ->
                        ghost.slot().start().toLocalDate().equals(LocalDate.of(2024, 3, 5))));
    release();
    awaitFile("* Walk\n<2024-03-05 Tue 10:00>\n");
    awaitSettled();
  }

  @Test
  void escapeAndAnotherFocusWriteNothing() {
    open(WALK, "");
    press(chip("Walk"));
    move(1, 0);
    type(KeyCode.ESCAPE);
    assertEquals(List.of(), chips(true));
    move(1, 0);
    release();
    assertEquals("Walk", selected());

    holdAlt(KeyCode.RIGHT);
    assertEquals(1, chips(true).size());
    on(() -> view.setFocusTraversable(false));
    on(() -> scene.getRoot().requestFocus());
    assertEquals(List.of(), chips(true));
    releaseAlt();
    assertEquals(WALK, files.read(file));
  }

  /** Another program changes the file while the user drags. */
  @Test
  void aDragGoesOnIfItsDateIsStillThereAndElseEnds() {
    open(WALK + "* Run\n", "");
    press(chip("Walk"));
    move(1, 0);
    files.edit(file, "* Run\n", "* Run fast\n");
    refreshShown();
    assertEquals(1, chips(true).size());
    move(1, 0);
    release();
    awaitFile("* Walk\n<2024-02-16 Fri 10:00>\n* Run fast\n");
    awaitSettled();

    press(chip("Walk"));
    move(-1, 0);
    files.edit(file, "10:00", "13:00");
    refreshShown();
    assertEquals(List.of(), chips(true));
    assertEquals(messages.text("calendar.move.changed"), notice());
    move(-1, 0);
    release();
    assertEquals("* Walk\n<2024-02-16 Fri 13:00>\n* Run fast\n", files.read(file));
  }

  private void refreshShown() {
    MonthGridModel old = HeadlessFx.call(() -> view.modelProperty().get());
    files.refresh(session, file);
    HeadlessFx.waitUntil("shown", () -> view.modelProperty().get() != old);
    HeadlessFx.awaitLayout(scene);
  }

  // --- What cannot be moved ----------------------------------------------------

  private void assertRefused(EntryChip chip, String text) {
    String before = files.read(file);
    press(chip);
    // It is at hand before the drag starts.
    assertEquals(text, HeadlessFx.call(chip::getAccessibleHelp));
    assertEquals("", notice());
    move(1, 0);
    assertEquals(List.of(), chips(true));
    assertEquals(text, notice());
    release();
    holdAlt(KeyCode.RIGHT);
    releaseAlt();
    assertEquals(text, notice());
    type(KeyCode.ESCAPE);
    assertEquals("", notice());
    assertEquals(before, files.read(file));
  }

  @Test
  void aRepeatRefusesAndNamesItsDate() {
    open("* Walk\n<2024-02-13 Tue 10:00 +1w>\n", "");
    assertRefused(
        chips("Walk").get(1),
        "This is a repeat of Tuesday 13 February 2024. Move the entry on that day: its repeats"
            + " follow.");
  }

  @Test
  void aClosingDateIsNothingToMove() {
    closed = true;
    open("* DONE Walk\nCLOSED: [2024-02-14 Wed 11:00]\n", "");
    assertRefused(chip("Walk"), "Closed on Wednesday 14 February 2024: there is nothing to move.");
  }

  @Test
  void aReadOnlyFileRefusesBeforeTheDragStarts() {
    Path protectedFile = files.write("b.org", WALK);
    assertTrue(protectedFile.toFile().setWritable(false));
    open("* Nothing\n", "");
    file = protectedFile;
    assertRefused(chip("Walk"), messages.text("read-only.protected"));
  }

  @Test
  void aRefusalBringsTheChipBackWithItsText() {
    String text = "* TODO Walk\nSCHEDULED: <2024-02-14 Wed 10:00> some words\n";
    open(text, "");
    drag(chip("Walk"), 1, 0);
    HeadlessFx.waitUntil("told", () -> !view.gestures().noticeProperty().get().text().isEmpty());
    HeadlessFx.awaitLayout(scene);
    assertEquals("The line of the dates holds a text that would be lost.", notice());
    assertEquals(List.of(), chips(true));
    assertFalse(states(chip("Walk")).contains("away"));
    assertEquals(text, files.read(file));
  }

  // --- On its way --------------------------------------------------------------

  private CountDownLatch holdWrites() {
    CountDownLatch answer = new CountDownLatch(1);
    files.policy =
        _ ->
            (_, _) -> {
              try {
                answer.await();
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
              return new WritePolicy.Answer.Allow();
            };
    return answer;
  }

  @Test
  void theChipLooksPendingUntilTheFileIsShown() {
    CountDownLatch answer = holdWrites();
    open(WALK, "");
    drag(chip("Walk"), 1, 1);
    assertTrue(states(chips(true).getFirst()).contains("waiting"));
    assertTrue(states(chip("Walk")).contains("away"));

    // A second change of the same entry waits for the first.
    press(chip("Walk"));
    move(-1, 0);
    assertEquals(messages.text("calendar.move.writing"), notice());
    release();
    assertEquals(1, chips(true).size());
    answer.countDown();
    awaitFile("* Walk\n<2024-02-22 Thu 10:00>\n");
    awaitSettled();
    assertFalse(states(chip("Walk")).contains("away"));
    assertEquals(LocalDate.of(2024, 2, 22), dayOf(chip("Walk")));
  }

  // --- For the eye -------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    CountDownLatch answer = holdWrites();
    open(
        "* TODO Call the printer\nSCHEDULED: <2024-02-13 Tue 10:00-11:30>\n"
            + "* Choir\n<2024-02-14 Wed 13:00-14:00 +1w>\n"
            + "* Water the plants\n<2024-02-13 Tue>\n"
            + "* TODO Report\nDEADLINE: <2024-02-20 Tue 17:00>\n",
        "");
    String name = "month-move-" + language.name().toLowerCase(Locale.ROOT);
    press(chip("Call the printer"));
    move(2, 1);
    Snapshots.save(name + "-drag", scene);
    release();
    drag(chips("Choir").get(1), 1, 0);
    Snapshots.save(name + "-refused", scene);
    answer.countDown();
    awaitSettled();
  }
}
