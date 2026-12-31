package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.DEMO_WEEK;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.model;
import static orgami.app.calendar.SampleGrid.stamp;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;

@ExtendWith(HeadlessFx.class)
class TimeGridViewTest {
  private static final double WIDTH = 900;
  private static final double HEIGHT = 700;

  private final List<RowIntent> intents = new ArrayList<>();
  private volatile LocalDateTime now = SampleGrid.DEMO_TODAY.atTime(10, 24);
  private TimeGridView view;
  private Scene scene;

  // --- Help ------------------------------------------------------------------

  private void show(TimeGridModel model) {
    show(model, Language.ENGLISH, WIDTH, HEIGHT);
  }

  private void show(TimeGridModel model, Language language, double width, double height) {
    view =
        HeadlessFx.call(() -> {
          TimeGridView grid = new TimeGridView(Messages.load(language), () -> now);
          grid.setHandler(intents::add);
          grid.show(model);
          return grid;
        });
    // In a pane, as in the window: the density is a class of the root.
    scene = Snapshots.show(HeadlessFx.call(() -> new StackPane(view)), width, height);
    on(view::requestFocus);
  }

  private void on(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    HeadlessFx.type(keys);
    HeadlessFx.awaitLayout(scene);
  }

  private void click(Node node) {
    HeadlessFx.click(node);
    HeadlessFx.awaitLayout(scene);
  }

  private TimeGridSkin skin() {
    return (TimeGridSkin) view.getSkin();
  }

  private ScrollBar bar() {
    return (ScrollBar) view.lookup(".scroll-bar");
  }

  private static Stream<Node> all(Node node) {
    return Stream.concat(
        Stream.of(node),
        node instanceof Parent parent
            ? parent.getChildrenUnmodifiable().stream().flatMap(TimeGridViewTest::all)
            : Stream.of());
  }

  private <T extends Node> List<T> visible(Class<T> type) {
    return HeadlessFx.call(
        () -> all(view).filter(type::isInstance).map(type::cast).filter(Node::isVisible).toList());
  }

  private List<EntryChip> chips(String title) {
    return visible(EntryChip.class).stream()
        .filter(chip -> chip.item().row().plainTitle().equals(title))
        .toList();
  }

  private EntryChip chip(String title) {
    List<EntryChip> found = chips(title);
    assertEquals(1, found.size(), "chips of the entry");
    return found.getFirst();
  }

  private Bounds bounds(Node node) {
    return HeadlessFx.call(() -> view.sceneToLocal(node.localToScene(node.getLayoutBounds())));
  }

  private Bounds bounds(String selector) {
    return bounds(HeadlessFx.call(() -> view.lookup(selector)));
  }

  private String selected() {
    return HeadlessFx.call(() ->
        view.selectionProperty()
            .get()
            .row()
            .map(EntryRow::plainTitle)
            .orElse(view.selectionProperty().get().more() ? "+N" : "none"));
  }

  private LocalDate day() {
    return HeadlessFx.call(() -> view.selectionProperty().get().day().orElseThrow());
  }

  private ContextMenu menu() {
    return HeadlessFx.call(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .findFirst()
            .orElse(null));
  }

  private static String entry(String title, LocalDate day, String time) {
    return "* " + title + "\n" + stamp(day, time) + "\n";
  }

  private static String many(int entries, String time) {
    StringBuilder text = new StringBuilder();
    for (int i = 1; i <= entries; i++) {
      text.append(entry("e" + i, MONDAY, time));
    }
    return text.toString();
  }

  // --- Lanes -----------------------------------------------------------------

  /** Every item of the model that is in sight is in its lane, under its day. */
  @Test
  void theDemoWeekIsInItsLanes() {
    TimeGridModel model = SampleGrid.demo(DEMO_WEEK, 7, Language.ENGLISH);
    show(model);
    List<EntryChip> chips = visible(EntryChip.class);
    List<DayHeading> headings = visible(DayHeading.class);
    Bounds hours = bounds(".grid-viewport");
    List<Node> names =
        HeadlessFx.call(
            () -> view.lookupAll(".lane-name").stream().filter(Node::isVisible).toList());
    assertEquals(2, names.size());
    double deadlines = Math.max(bounds(names.get(0)).getMinY(), bounds(names.get(1)).getMinY());

    assertEquals(7, headings.size());
    int timed = 0;
    for (int i = 0; i < 7; i++) {
      GridDay day = model.days().get(i);
      Bounds column = bounds(headings.get(i));
      for (EntryChip chip : chips) {
        GridItem item = chip.item();
        if (!day.contains(item)) {
          continue;
        }
        Bounds at = bounds(chip);
        assertTrue(
            at.getMinX() > column.getMinX() && at.getMaxX() < column.getMaxX(), "under its day");
        boolean onGrid = !day.allDay().contains(item) && !day.deadlines().contains(item);
        assertEquals(onGrid, at.getMaxY() > hours.getMinY(), "on the grid or above it");
        if (onGrid) {
          timed++;
        } else {
          assertEquals(day.allDay().contains(item), at.getMinY() < deadlines, "in its lane");
        }
      }
    }
    assertEquals(3, timed);
    assertEquals(model.days().stream().mapToInt(GridDay::count).sum(), chips.size());
  }

  @Test
  void aLaneThatIsEmptyTakesNoRoom() {
    show(model(entry("a", MONDAY, "09:00"), MONDAY, 3));
    double without = bounds(".grid-viewport").getMinY();

    on(() -> view.show(model(entry("a", MONDAY, "09:00") + entry("b", MONDAY, ""), MONDAY, 3)));

    assertTrue(bounds(".grid-viewport").getMinY() > without + 15);
  }

  @Test
  void theHeightOfAChipIsItsLength() {
    show(model(entry("long", MONDAY, "09:00-11:30") + entry("none", MONDAY, "13:00"), MONDAY, 1));
    double hour = HeadlessFx.call(() -> view.hourHeight());

    assertEquals(2.5 * hour - 2, bounds(chip("long")).getHeight(), 1);
    // The default length of the preferences.
    assertEquals(hour - 2, bounds(chip("none")).getHeight(), 1);
    assertEquals(4 * hour, bounds(chip("none")).getMinY() - bounds(chip("long")).getMinY(), 0.5);
  }

  @Test
  void aTimeOfNoLengthIsAsHighAsALineOfText() {
    show(model(entry("short", MONDAY, "09:00-09:05"), MONDAY, 1));

    assertTrue(bounds(chip("short")).getHeight() >= 20);
  }

  // --- Midnight and days without anything --------------------------------------

  @Test
  void whatGoesOverMidnightIsMarkedOnBothSides() {
    show(model(entry("night", MONDAY, "22:00-26:00"), MONDAY, 2));
    on(() -> bar().setValue(bar().getMax()));
    EntryChip evening = chip("night");
    double column = bounds(visible(DayHeading.class).get(1)).getMinX();
    assertTrue(bounds(evening).getMinX() < column);
    assertTrue(states(evening).contains("continues-after"));
    assertFalse(states(evening).contains("continues-before"));
    assertEquals(1, visibleArrows(evening));
    assertTrue(evening.getAccessibleText().endsWith("goes on the next day"));

    on(() -> bar().setValue(0));
    EntryChip morning = chip("night");
    assertTrue(bounds(morning).getMinX() > column);
    assertTrue(states(morning).contains("continues-before"));
    assertFalse(states(morning).contains("continues-after"));
    assertEquals(1, visibleArrows(morning));
    assertTrue(morning.getAccessibleText().endsWith("began the day before"));
  }

  private static Set<String> states(Node node) {
    Set<String> names = new HashSet<>();
    node.getPseudoClassStates().forEach(state -> names.add(state.getPseudoClassName()));
    return names;
  }

  private static long visibleArrows(EntryChip chip) {
    return chip.getChildrenUnmodifiable().stream()
        .filter(node -> node.getStyleClass().contains("chip-arrow") && node.isVisible())
        .count();
  }

  @Test
  void anEmptyWeekHasItsDaysAndTheKeyboardGoesThroughThem() {
    show(model("* Nothing\n", MONDAY, 7));

    assertEquals(List.of(), visible(EntryChip.class));
    assertEquals(7, visible(DayHeading.class).size());
    type(KeyCode.RIGHT);
    assertEquals(MONDAY, day());
    type(KeyCode.RIGHT, KeyCode.DOWN, KeyCode.ENTER);
    assertEquals(MONDAY.plusDays(1), day());
    assertEquals(List.of(), intents);
    assertEquals(
        "Tuesday 3 March 2026, no entries",
        HeadlessFx.call(() ->
            ((Node) view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM))
                .getAccessibleText()));
  }

  @Test
  void aGridWithoutAModelIsEmpty() {
    show(TimeGridModel.EMPTY);
    type(KeyCode.DOWN, KeyCode.RIGHT, KeyCode.HOME, KeyCode.ENTER);

    assertEquals(List.of(), visible(DayHeading.class));
    assertEquals(GridCursor.NONE, HeadlessFx.call(() -> view.selectionProperty().get()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"2026-03-29", "2026-10-25"})
  void theDayOnWhichTheClocksChangeHas24Hours(String date) {
    LocalDate sunday = LocalDate.parse(date);
    now = sunday.atTime(4, 0);
    show(
        model(
            entry("before", sunday, "01:00-02:00") + entry("after", sunday, "04:00-05:00"),
            sunday.minusDays(1),
            2));
    on(() -> bar().setValue(0));
    double hour = HeadlessFx.call(() -> view.hourHeight());

    assertEquals(3 * hour, bounds(chip("after")).getMinY() - bounds(chip("before")).getMinY());
    assertEquals(bounds(chip("after")).getMinY() - 1, bounds(".now-line").getMinY());
  }

  // --- Overflow --------------------------------------------------------------

  @Test
  void fortyEntriesAtOnceShowSomeAndListTheOthers() {
    show(model(many(40, "09:00-10:00"), MONDAY, 7));
    int shown = visible(EntryChip.class).size();
    List<MoreMark> marks = visible(MoreMark.class);

    assertTrue(shown >= 2 && shown <= 8, shown + " chips");
    assertEquals(1, marks.size());
    assertEquals(40 - shown, marks.getFirst().items().size());
    Bounds mark = bounds(marks.getFirst());
    for (EntryChip chip : visible(EntryChip.class)) {
      assertFalse(bounds(chip).intersects(mark), "the mark covers a chip");
    }

    click(marks.getFirst());
    ContextMenu menu = menu();
    assertNotNull(menu);
    assertEquals(40 - shown, menu.getItems().size());
    assertEquals("+N", selected());
    MenuItem last = menu.getItems().getLast();
    assertTrue(last.getText().startsWith("9:00–10:00  e"));

    HeadlessFx.run(last::fire);
    assertEquals(1, intents.size());
    assertEquals(
        last.getText().substring("9:00–10:00  ".length()),
        ((RowIntent.Open) intents.getFirst()).row().plainTitle());
    // The entry chosen is selected, although it has no chip.
    assertEquals(((RowIntent.Open) intents.getFirst()).row().plainTitle(), selected());
  }

  @Test
  void theKeyboardOpensTheListOfWhatIsHidden() {
    show(model(many(40, ""), MONDAY, 7));
    assertEquals(3, visible(EntryChip.class).size());

    type(KeyCode.HOME, KeyCode.END);
    assertEquals("+N", selected());
    type(KeyCode.ENTER);

    assertEquals(37, menu().getItems().size());
    assertEquals(List.of(), intents);
  }

  @Test
  void theMarkStaysInSightAsLongAsWhatItStandsFor() {
    show(model(many(12, "06:00-22:00"), MONDAY, 7));
    double top = bounds(".grid-viewport").getMinY();

    for (double value : new double[] {0, 500, 700}) {
      on(() -> bar().setValue(value));
      Bounds mark = bounds(visible(MoreMark.class).getFirst());
      assertTrue(mark.getMinY() >= top && mark.getMaxY() <= HEIGHT, "at " + value);
    }
  }

  // --- Now -------------------------------------------------------------------

  @Test
  void theLineOfNowDoesNotCrossTheTitleOfAnEntry() {
    LocalDate day = LocalDate.of(2026, 12, 2);
    now = day.atTime(10, 9);
    show(model(entry("long", day, "10:00-12:00"), day, 1));
    Bounds line = bounds(".now-line");
    Bounds entry = bounds(chip("long"));
    assertTrue(entry.contains(line.getCenterX(), line.getCenterY()), "it is where the entry is");
    Node chip = chip("long");
    HeadlessFx.run(() -> {
      Node drawn = view.lookup(".now-line");
      assertSame(drawn.getParent(), chip.getParent());
      assertEquals(chip.getViewOrder(), drawn.getViewOrder());
      List<Node> all = drawn.getParent().getChildrenUnmodifiable();
      assertTrue(all.indexOf(drawn) < all.indexOf(chip), "behind the entry");
      assertTrue(view.lookup(".now-dot").getViewOrder() < chip.getViewOrder(), "not the dot");
    });
    Snapshots.save("time-grid-now-in-an-entry", view.getScene());
  }

  @Test
  void theLineOfNowFollowsTheClockThatIsGiven() {
    show(SampleGrid.demo(DEMO_WEEK, 7, Language.ENGLISH));
    double hour = HeadlessFx.call(() -> view.hourHeight());
    Bounds wednesday = bounds(visible(DayHeading.class).get(2));
    Bounds before = bounds(".now-line");
    assertEquals(wednesday.getMinX(), before.getMinX());
    assertEquals(wednesday.getWidth(), before.getWidth());

    now = now.plusHours(1);
    on(view::updateNow);
    assertEquals(before.getMinY() + hour, bounds(".now-line").getMinY(), 1);

    now = now.plusDays(1);
    on(view::updateNow);
    assertEquals(bounds(visible(DayHeading.class).get(3)).getMinX(), bounds(".now-line").getMinX());

    now = now.plusDays(7);
    on(view::updateNow);
    assertFalse(HeadlessFx.call(() -> view.lookup(".now-line").isVisible()));
  }

  // --- Scrolling and zoom ----------------------------------------------------

  @Test
  void theGridOpensAtTheFirstHourOfThePreferences() {
    show(model("* Nothing\n", MONDAY, 1));

    double above = 7 * HeadlessFx.call(() -> view.hourHeight()) - bar().getValue();
    // The name of that hour, which is centred on its line, is whole.
    assertTrue(above >= 8 && above <= 20, above + " px above the line");
    on(() -> bar().setValue(100));
    on(() -> view.show(model("* Nothing\n", MONDAY.plusDays(1), 1)));
    assertEquals(100, bar().getValue());
  }

  @Test
  void theWheelScrollsAndStopsAtTheEnds() {
    show(model(entry("a", MONDAY, "09:00"), MONDAY, 1));
    double before = bounds(chip("a")).getMinY();
    on(() -> view.fireEvent(wheel(-40)));
    assertEquals(before - 40, bounds(chip("a")).getMinY());

    on(() -> view.fireEvent(wheel(1e6)));
    assertEquals(0, bar().getValue());
    on(() -> view.fireEvent(wheel(-1e6)));
    assertEquals(bar().getMax(), bar().getValue());
  }

  private static ScrollEvent wheel(double delta) {
    return new ScrollEvent(
        ScrollEvent.SCROLL,
        400,
        400,
        400,
        400,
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
        null);
  }

  @Test
  void zoomKeepsTheMiddleAndHasLimits() {
    show(model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 1));
    double hour = HeadlessFx.call(() -> view.hourHeight());
    double viewHeight = bounds(".grid-viewport").getHeight();
    double middle = (bar().getValue() + viewHeight / 2) / hour;

    on(view::zoomIn);
    double zoomed = HeadlessFx.call(() -> view.hourHeight());
    assertEquals(Math.round(hour * 1.25), zoomed);
    assertEquals(middle, (bar().getValue() + viewHeight / 2) / zoomed, 0.05);
    assertEquals(zoomed - 2, bounds(chip("a")).getHeight(), 1);

    on(() -> view.zoomProperty().set(100));
    assertEquals(TimeGridView.MAX_ZOOM, view.zoomProperty().get());
    on(() -> view.zoomProperty().set(0));
    assertEquals(TimeGridView.MIN_ZOOM, view.zoomProperty().get());
  }

  @Test
  void theKeyboardZooms() {
    show(model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 1));

    HeadlessFx.typeShortcut(KeyCode.EQUALS);
    assertEquals(1.25, HeadlessFx.call(() -> view.zoomProperty().get()));
    HeadlessFx.typeShortcut(KeyCode.MINUS);
    HeadlessFx.typeShortcut(KeyCode.MINUS);
    assertEquals(0.8, HeadlessFx.call(() -> view.zoomProperty().get()), 1e-9);
    HeadlessFx.typeShortcut(KeyCode.DIGIT0);
    assertEquals(1, HeadlessFx.call(() -> view.zoomProperty().get()));
    type(KeyCode.MINUS);
    assertEquals(0.8, HeadlessFx.call(() -> view.zoomProperty().get()), 1e-9);
  }

  /** What was behind a "+N" may have a chip once the hours are higher, and is then selected. */
  @Test
  void zoomGivesAChipToWhatWasHidden() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 12; i++) {
      text.append(entry("e" + i, MONDAY, "09:%02d-09:%02d".formatted(i * 5, i * 5 + 5)));
    }
    show(model(text.toString(), MONDAY, 7));
    assertFalse(visible(MoreMark.class).isEmpty());
    click(visible(MoreMark.class).getFirst());
    ContextMenu menu = menu();
    HeadlessFx.run(menu::hide);
    assertEquals("+N", selected());

    on(() -> view.zoomProperty().set(4));

    assertTrue(visible(MoreMark.class).isEmpty());
    assertTrue(selected().startsWith("e"));
  }

  // --- Five hundred entries ----------------------------------------------------

  /** Durations are printed for the report; a busy machine must not fail the test. */
  @Test
  void fiveHundredEntriesHaveTheNodesOfWhatIsVisible() {
    TimeGridModel model = model(SampleGrid.week(500), MONDAY, 7);
    assertEquals(500, model.days().stream().mapToInt(GridDay::count).sum());
    now = MONDAY.atTime(11, 0);
    show(model);
    int most = chipsInSight();
    PulseRecorder.Work wheel =
        PulseRecorder.record(
            scene,
            120,
            300,
            pulse -> {
              // Down and up again: the grid is shorter than what is scrolled.
              double at = (pulse * 23) % (2 * bar().getMax());
              bar().setValue(at > bar().getMax() ? 2 * bar().getMax() - at : at);
            });
    PulseRecorder.Work jumps =
        PulseRecorder.record(
            scene, 60, 300, pulse -> bar().setValue(bar().getMax() * ((pulse * 37) % 331) / 331));
    PulseRecorder.Work zoom =
        PulseRecorder.record(
            scene, 60, 300, pulse -> view.zoomProperty().set(1.5 + Math.sin(pulse / 20.0)));
    TimeGridModel same = model(SampleGrid.week(500), MONDAY, 7);
    int before = HeadlessFx.call(() -> skin().bindings());
    PulseRecorder.Work reload =
        PulseRecorder.record(scene, 20, 100, pulse -> view.show(pulse % 2 == 0 ? same : model));
    int after = HeadlessFx.call(() -> skin().bindings());
    for (double factor : new double[] {TimeGridView.MIN_ZOOM, 1, TimeGridView.MAX_ZOOM}) {
      on(() -> view.zoomProperty().set(factor));
      for (double part : new double[] {0, 0.3, 0.7, 1}) {
        on(() -> bar().setValue(bar().getMax() * part));
        most = Math.max(most, chipsInSight());
      }
    }

    System.out.println("TimeGridView: 500 entries, 23 px per pulse: " + wheel);
    System.out.println("TimeGridView: 500 entries, another place per pulse: " + jumps);
    System.out.println("TimeGridView: 500 entries, another zoom per pulse: " + zoom);
    System.out.println("TimeGridView: 500 entries, another model per pulse: " + reload);
    System.out.println("TimeGridView: " + most + " chips at most");
    // The same texts: no chip is written again.
    assertEquals(before, after);
  }

  /** Counts the chips, each of which must be in a lane or touch the hours in sight. */
  private int chipsInSight() {
    return HeadlessFx.call(() -> {
      Bounds sight = view.lookup(".grid-viewport").localToScene(boundsOfHours());
      List<Node> live =
          all(view).filter(EntryChip.class::isInstance).filter(Node::isVisible).toList();
      for (Node chip : live) {
        Bounds at = chip.localToScene(chip.getLayoutBounds());
        assertTrue(
            chip.getParent().getStyleClass().contains("grid-lanes") || at.intersects(sight),
            "a chip out of sight");
      }
      return live.size();
    });
  }

  /** Without the chips, which reach out of it and are cut. */
  private Bounds boundsOfHours() {
    return view.lookup(".grid-viewport").getClip().getLayoutBounds();
  }

  /** Taking a node out of the scene and putting it back makes JavaFX style it again. */
  @Test
  void scrollingAndZoomRecycleTheChips() {
    show(model(SampleGrid.week(500), MONDAY, 7));
    // As many as there can be: the lowest hours.
    on(() -> view.zoomProperty().set(TimeGridView.MIN_ZOOM));
    on(() -> bar().setValue(0));
    Set<Node> before = HeadlessFx.call(() -> chipNodes());

    for (double zoom : new double[] {1, 3, 0.7}) {
      on(() -> view.zoomProperty().set(zoom));
      on(() -> bar().setValue(0));
      on(() -> bar().setValue(bar().getMax()));
    }

    assertTrue(HeadlessFx.call(() -> chipNodes()).containsAll(before));
    int bindings = HeadlessFx.call(() -> skin().bindings());
    // Three pixels further, nearly every chip is the one that was there.
    on(() -> bar().setValue(bar().getMax() - 3));
    assertTrue(HeadlessFx.call(() -> skin().bindings()) - bindings <= 7);
  }

  private Set<Node> chipNodes() {
    return new HashSet<>(all(view).filter(EntryChip.class::isInstance).toList());
  }

  // --- Going through the entries -----------------------------------------------

  private void showThreeDays() {
    show(
        model(
            entry("early", MONDAY, "08:00-09:00")
                + entry("late", MONDAY, "23:00-23:30")
                + entry("whole", MONDAY, "")
                + "* TODO due\nDEADLINE: "
                + stamp(MONDAY, "")
                + "\n"
                + entry("other", MONDAY.plusDays(2), "22:00-23:00"),
            MONDAY,
            3));
  }

  @Test
  void theKeyboardGoesThroughEntriesAndDays() {
    showThreeDays();

    type(KeyCode.DOWN);
    assertEquals("whole", selected());
    type(KeyCode.DOWN);
    assertEquals("due", selected());
    type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("late", selected());
    // It was below the hours in sight.
    assertTrue(bounds(chip("late")).getMaxY() <= HEIGHT);

    type(KeyCode.RIGHT);
    assertEquals("none", selected());
    assertEquals(MONDAY.plusDays(1), day());
    type(KeyCode.RIGHT, KeyCode.END);
    assertEquals("other", selected());
    type(KeyCode.RIGHT);
    assertEquals("other", selected());
    type(KeyCode.UP);
    assertEquals("none", selected());
    HeadlessFx.typeShortcut(KeyCode.LEFT);
    assertEquals(MONDAY, day());
    type(KeyCode.HOME);
    assertEquals("whole", selected());
    HeadlessFx.typeShortcut(KeyCode.END);
    assertEquals("other", selected());
    HeadlessFx.typeShortcut(KeyCode.HOME);
    assertEquals("whole", selected());
  }

  @Test
  void theKeyboardStartsToday() {
    show(SampleGrid.demo(DEMO_WEEK, 7, Language.ENGLISH));

    type(KeyCode.LEFT);

    assertEquals(SampleGrid.DEMO_TODAY, day());
  }

  @Test
  void enterAndADoubleClickOpenAnEntry() {
    showThreeDays();
    click(chip("early"));
    assertEquals("early", selected());
    assertEquals(MONDAY, day());
    assertEquals(List.of(), intents);

    type(KeyCode.ENTER);
    HeadlessFx.run(() -> {
      Bounds at = chipNow("early").localToScreen(chipNow("early").getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });

    assertEquals(
        List.of("early", "early"),
        intents.stream().map(intent -> ((RowIntent.Open) intent).row().plainTitle()).toList());
  }

  private EntryChip chipNow(String title) {
    return all(view)
        .filter(EntryChip.class::isInstance)
        .map(EntryChip.class::cast)
        .filter(chip -> chip.isVisible() && chip.item().row().plainTitle().equals(title))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void aClickBesideTheEntriesGoesToTheDay() {
    showThreeDays();
    click(chip("early"));

    click(visible(DayHeading.class).get(1));

    assertEquals("none", selected());
    assertEquals(MONDAY.plusDays(1), day());
    assertTrue(states(visible(DayHeading.class).get(1)).contains("cursor"));
  }

  @Test
  void theNamesOfTheHoursAndTheScrollBarBelongToNoDay() {
    showThreeDays();
    click(chip("early"));

    click(bar());
    click(
        HeadlessFx.call(() ->
            view.lookupAll(".hour-name").stream()
                .filter(node -> ((Label) node).getText().equals("10:00"))
                .findFirst()
                .orElseThrow()));

    assertEquals("early", selected());
  }

  /** A key may come between a new model and the pulse that draws it. */
  @Test
  void aKeyRightAfterAModelWithFewerDaysDoesNothing() {
    showThreeDays();
    HeadlessFx.typeShortcut(KeyCode.END);
    TimeGridModel one = model(entry("a", MONDAY, "09:00"), MONDAY, 1);

    on(() -> {
      view.show(one);
      for (KeyCode code : List.of(KeyCode.LEFT, KeyCode.END, KeyCode.DOWN, KeyCode.ENTER)) {
        view.fireEvent(
            new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
      }
    });
    assertEquals("none", selected());
    type(KeyCode.DOWN);

    assertEquals("a", selected());
  }

  @Test
  void anEntryIsSelectedAndBroughtIntoViewFromOutside() {
    showThreeDays();
    assertEquals(List.of(), chips("other"));

    on(() -> assertTrue(view.select(row -> row.plainTitle().equals("other"))));

    assertEquals("other", selected());
    assertTrue(states(chip("other")).contains("selected"));
    assertFalse(HeadlessFx.call(() -> view.select(row -> false)));
    on(() -> view.goTo(MONDAY));
    assertEquals(MONDAY, day());
    on(() -> view.goTo(MONDAY.plusDays(9)));
    assertEquals(MONDAY, day());
  }

  @Test
  void theCompactDensityLowersTheHoursAndTheLanes() {
    show(model(entry("a", MONDAY, "09:00-10:00") + entry("b", MONDAY, ""), MONDAY, 1));
    double hour = bounds(chip("a")).getHeight();
    double line = bounds(chip("b")).getHeight();

    on(() -> scene.getRoot().getStyleClass().add("compact"));

    assertTrue(bounds(chip("a")).getHeight() < hour - 10);
    assertTrue(bounds(chip("b")).getHeight() < line);
  }

  // --- Another model -----------------------------------------------------------

  @Test
  void theSelectionStaysWhenTheFilesChange(@TempDir Path directory) {
    try (TestWorkspace files = new TestWorkspace(directory)) {
      files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
      Path file =
          files.write("a.org", entry("a", MONDAY, "09:00-10:00") + entry("b", MONDAY, "11:00"));
      Session session = files.open();
      TimeGridModel first = evaluate(HeadlessFx.call(() -> session.stateProperty().get()));
      show(first);
      on(() -> view.select(row -> row.plainTitle().equals("b")));
      on(() -> bar().setValue(0));

      files.edit(file, "11:00", "15:00");
      SessionState state = files.refresh(session, file);
      TimeGridModel second = evaluate(state);
      EntryMatches matches =
          CompletableFuture.supplyAsync(
                  () -> EntryMatches.between(first.rows(), state.content().listedFiles()))
              .join();
      int before = HeadlessFx.call(() -> skin().bindings());
      on(() -> view.show(second, matches));

      assertEquals("b", selected());
      assertTrue(
          second
              .days()
              .getFirst()
              .contains(
                  HeadlessFx.call(() -> view.selectionProperty().get().item().orElseThrow())));
      // The user did not move: neither does the grid.
      assertEquals(0, bar().getValue());
      on(() -> bar().setValue(7 * view.hourHeight()));
      assertTrue(HeadlessFx.call(() -> skin().bindings()) - before <= 2);

      on(() -> view.show(model("* c\n", MONDAY.plusDays(20), 1)));
      assertEquals(GridCursor.NONE, HeadlessFx.call(() -> view.selectionProperty().get()));
    }
  }

  private static TimeGridModel evaluate(SessionState state) {
    TimeGridRequest request = TimeGridRequest.of(MONDAY, 1, Filter.NONE, state);
    return CompletableFuture.supplyAsync(
            () -> request.evaluate(Messages.load(Language.ENGLISH), EntryColors.byCategory()))
        .join();
  }

  @Test
  void eachChipShowsTheEntryThatBelongsThere() {
    TimeGridModel model = model(SampleGrid.week(200), MONDAY, 7);
    show(model);
    for (double part : new double[] {0, 0.4, 0.9, 0.2}) {
      on(() -> bar().setValue(bar().getMax() * part));
      double hour = HeadlessFx.call(() -> view.hourHeight());
      double top = bounds(".grid-viewport").getMinY() - bar().getValue();
      for (EntryChip chip : visible(EntryChip.class)) {
        GridItem item = chip.item();
        String shown =
            chip.getChildrenUnmodifiable().stream()
                .filter(node -> node.getStyleClass().contains("chip-title"))
                .map(node -> ((ChipText) node).getText())
                .findFirst()
                .orElseThrow();
        assertEquals(item.row().plainTitle(), shown);
        int start = item.reason().time().map(time -> time.start().toMinutes()).orElse(-1);
        if (start >= 0) {
          assertEquals(top + start * hour / 60 + 1, bounds(chip).getMinY(), 1);
        }
      }
    }
  }

  // --- Screen readers and logs ---------------------------------------------------

  @Test
  void aScreenReaderFindsTheGridAndItsEntries() {
    showThreeDays();
    HeadlessFx.run(() -> {
      assertEquals(AccessibleRole.LIST_VIEW, view.getAccessibleRole());
      assertEquals(
          "Calendar, Monday 2 March 2026 to Wednesday 4 March 2026", view.getAccessibleText());
      assertFalse(view.getAccessibleHelp().isEmpty());
      assertEquals(5, view.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT));
      EntryChip first =
          (EntryChip) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 0);
      assertEquals(AccessibleRole.LIST_ITEM, first.getAccessibleRole());
      assertEquals("whole, all day, Monday 2 March 2026, demo", first.getAccessibleText());
      assertEquals("entry", first.getAccessibleRoleDescription());
      assertEquals(0, first.queryAccessibleAttribute(AccessibleAttribute.INDEX));
      EntryChip due =
          (EntryChip) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 1);
      assertEquals("deadline", due.getAccessibleRoleDescription());
      // Far below the hours in sight, it has no node.
      assertNull(view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 3));
      assertNull(view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
    });

    type(KeyCode.DOWN, KeyCode.DOWN);

    HeadlessFx.run(() -> {
      EntryChip focus = (EntryChip) view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM);
      assertEquals("due", focus.item().row().plainTitle());
      assertEquals(true, focus.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
      assertEquals(
          List.of(focus), view.queryAccessibleAttribute(AccessibleAttribute.SELECTED_ITEMS));
    });
  }

  @Test
  void theHiddenEntriesHaveANameToo() {
    show(model(many(40, ""), MONDAY, 7));
    MoreMark mark = visible(MoreMark.class).getFirst();

    assertEquals("37 more entries", mark.getAccessibleText());
    assertEquals("hidden entries", mark.getAccessibleRoleDescription());
    assertEquals(3, mark.queryAccessibleAttribute(AccessibleAttribute.INDEX));
  }

  @Test
  void noDescriptionOfANodeHasTextOfAnEntry() {
    show(
        SampleGrid.model(
            SampleAgenda.outline(
                Preferences.DEFAULTS,
                "* TODO Secretword :secrettag:\n" + stamp(MONDAY, "09:00") + "\n"),
            Preferences.DEFAULTS,
            MONDAY,
            1,
            MONDAY,
            Filter.NONE,
            Language.ENGLISH));
    click(chip("Secretword"));

    List<String> texts =
        HeadlessFx.call(() ->
            Stream.concat(
                    // JavaFX puts a Text in each label, and describes it with its content.
                    all(view).filter(node -> !(node instanceof Text)).map(Node::toString),
                    Stream.of(
                        view.selectionProperty().get().toString(),
                        view.modelProperty().get().toString()))
                .toList());

    assertTrue(texts.size() > 40, texts.size() + " nodes");
    assertTrue(texts.stream().noneMatch(text -> text.toLowerCase(Locale.ROOT).contains("secret")));
  }

  /** The colours are the tokens of orgami.css, which have both appearances. */
  @Test
  void theStylesheetNamesNoColor() {
    String css =
        TestWorkspace.resource("/orgami/app/theme/calendar.css").replaceAll("(?s)/\\*.*?\\*/", "");

    assertTrue(css.contains(".time-grid"));
    assertFalse(css.matches("(?s).*(#[0-9a-fA-F]{3}|rgba?\\(|hsba?\\(|white|black).*"));
  }

  // --- Images for the review -----------------------------------------------------

  @Test
  void snapshots() {
    for (Language language : Language.values()) {
      String name = "time-grid-" + language.name().toLowerCase(Locale.ROOT);
      save(name + "-week", SampleGrid.demo(DEMO_WEEK, 7, language), language, 980, 700);
      save(name + "-week-narrow", SampleGrid.demo(DEMO_WEEK, 7, language), language, 420, 600);
      save(
          name + "-3-days",
          SampleGrid.demo(DEMO_WEEK.plusDays(1), 3, language),
          language,
          760,
          640);
      save(name + "-day", SampleGrid.demo(DEMO_WEEK.plusDays(2), 1, language), language, 560, 640);
    }
  }

  /** The agenda has only a reminder of it: a repeat of a late date, due today. */
  @Test
  void aLateRepeatDueTodayLooksLikeARepeat() {
    now = SampleGrid.LATE_TODAY.atTime(10, 30);
    show(model(SampleGrid.LATE, SampleGrid.LATE_TODAY, 1, SampleGrid.LATE_TODAY));
    List<EntryChip> chips = visible(EntryChip.class);

    assertEquals(5, chips.size());
    for (EntryChip chip : chips) {
      boolean late = !List.of("Walk", "Shop").contains(chip.item().row().plainTitle());
      assertEquals(
          late,
          HeadlessFx.call(
              () -> chip.getPseudoClassStates().contains(PseudoClass.getPseudoClass("repeat"))));
    }
    for (Language language : Language.values()) {
      save(
          "time-grid-late-repeats-" + language.name().toLowerCase(Locale.ROOT),
          SampleGrid.model(
              SampleAgenda.outline(Preferences.DEFAULTS, SampleGrid.LATE),
              Preferences.DEFAULTS,
              SampleGrid.LATE_TODAY.minusDays(2),
              7,
              SampleGrid.LATE_TODAY,
              Filter.NONE,
              language),
          language,
          980,
          700);
    }
  }

  private static boolean isVisible(EntryChip chip, String part) {
    return HeadlessFx.call(() -> chip.lookup(part).isVisible());
  }

  /** In the lanes, in an hour of one line and in one of two; a wide day has room for both. */
  @Test
  void theKeywordComesBeforeTheSignOfARepeat() {
    String text =
        "#+TODO: TODO UNCONFIRMED | DONE\n* TODO Lane\n<2026-03-01 Sun +1d>\n"
            + "* TODO Rent\nDEADLINE: <2026-03-01 Sun +1d>\n"
            + "* TODO Line\n<2026-03-01 Sun 10:00-10:20 +1d>\n"
            + "* UNCONFIRMED Lines\n<2026-03-01 Sun 12:00-14:00 +1d>\n";
    List<String> titles = List.of("Lane", "Rent", "Line", "Lines");
    now = MONDAY.atTime(9, 0);

    LocalDate today = MONDAY.minusDays(1);
    show(model(text, MONDAY, 1, today), Language.ENGLISH, 500, 700);
    for (String title : titles) {
      assertTrue(isVisible(chip(title), ".chip-keyword"), title);
      assertTrue(isVisible(chip(title), ".chip-repeat"), title);
    }

    // At any width, a repeat has its keyword if the same entry without a sign has it.
    String once = text.replace("2026-03-01 Sun", "2026-03-02 Mon").replace(" +1d", "");
    Set<String> keywordAlone = new TreeSet<>();
    for (int width = 1000; width >= 300; width -= 50) {
      show(model(once, MONDAY, 7, today), Language.ENGLISH, width, 700);
      List<Boolean> expected =
          titles.stream().map(title -> isVisible(chip(title), ".chip-keyword")).toList();
      show(model(text, MONDAY, 7, today), Language.ENGLISH, width, 700);
      for (int i = 0; i < titles.size(); i++) {
        EntryChip repeat = chips(titles.get(i)).getFirst();
        boolean keyword = isVisible(repeat, ".chip-keyword");
        assertEquals(expected.get(i), keyword, titles.get(i) + " at " + width);
        if (keyword && !isVisible(repeat, ".chip-repeat")) {
          keywordAlone.add(titles.get(i));
        }
      }
    }
    assertEquals(new TreeSet<>(titles), keywordAlone);
  }

  /** A deadline has no bar that could be paler. */
  @Test
  void aRepeatedDeadlineHasADashedFrame() {
    String text = "* TODO Rent\nDEADLINE: <2026-03-02 Mon +1d>\n* Walk\n<2026-03-02 Mon +1d>\n";
    show(model(text, MONDAY, 2, MONDAY));

    assertFalse(ShownView.hasDashedFrame(chips("Rent").getFirst()));
    assertTrue(ShownView.hasDashedFrame(chips("Rent").getLast()));
    assertFalse(ShownView.hasDashedFrame(chips("Walk").getLast()));
    // Also while it is selected.
    click(chips("Rent").getLast());
    assertTrue(ShownView.hasDashedFrame(chips("Rent").getLast()));
    Snapshots.save("time-grid-repeated-deadline-selected", scene);
    // With the ring, for who comes with the keyboard: here from a field.
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      field.setManaged(false);
      ((StackPane) scene.getRoot()).getChildren().addFirst(field);
      field.requestFocus();
    });
    type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    assertTrue(ShownView.hasDashedFrame(chips("Rent").getLast()));
    Snapshots.save("time-grid-repeated-deadline-focus", scene);
  }

  @Test
  void snapshotsOfWhatIsRare() {
    now = MONDAY.plusDays(1).atTime(15, 40);
    StringBuilder text = new StringBuilder(many(9, "09:00-10:30"));
    text.append(many(6, ""));
    LocalDate tuesday = MONDAY.plusDays(1);
    text.append(entry("Night train to the sea", tuesday, "21:00-31:00"));
    text.append(
        "* Return trip\n"
            + stamp(tuesday, "19:30")
            + "--"
            + stamp(tuesday.plusDays(1), "09:45")
            + "\n");
    text.append("* TODO A long title that needs several lines to be read in full\n");
    text.append(stamp(tuesday, "12:00-14:00") + "\n");
    text.append("* DONE Finished\n" + stamp(tuesday, "14:30-14:45") + "\n");
    text.append("* Short\n" + stamp(tuesday, "17:00-17:05") + "\n");
    text.append(
        "* Conference\n"
            + stamp(tuesday, "09:00")
            + "--"
            + stamp(tuesday.plusDays(2), "17:00")
            + "\n");
    text.append("* TODO Send it\nDEADLINE: " + stamp(tuesday, "12:00") + "\n");
    save("time-grid-rare", model(text.toString(), MONDAY, 4, tuesday), Language.ENGLISH, 900, 960);
    on(() -> bar().setValue(0));
    Snapshots.save("time-grid-rare-top", scene);
    on(() -> view.select(row -> row.plainTitle().startsWith("A long")));
    type(KeyCode.DOWN, KeyCode.UP);
    // The ring is for who comes with the keyboard: here from a field.
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      field.setManaged(false);
      ((StackPane) scene.getRoot()).getChildren().addFirst(field);
      field.requestFocus();
    });
    type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    Snapshots.save("time-grid-rare-focus", scene);

    now = MONDAY.atTime(11, 0);
    save(
        "time-grid-500",
        model(SampleGrid.week(500), MONDAY, 7, MONDAY),
        Language.ENGLISH,
        980,
        700);
    on(() -> Theme.apply(scene, compact()));
    Snapshots.save("time-grid-500-compact", scene);

    show(model(many(12, "09:00-10:00"), MONDAY, 7));
    click(visible(MoreMark.class).getFirst());
    Scene hidden = menu().getScene();
    HeadlessFx.run(() -> Theme.apply(hidden, TestWorkspace.PANES));
    Snapshots.save("time-grid-hidden", hidden);
  }

  private static InterfacePreferences compact() {
    return TestWorkspace.PANES.with(InterfacePreferences.Density.COMPACT);
  }

  private void save(
      String name, TimeGridModel model, Language language, double width, double height) {
    show(model, language, width, height);
    Snapshots.save(name, scene);
  }

  @Test
  void theHoursFollowTheClockThatIsAskedFor() {
    show(model("* Walk\n" + stamp(MONDAY, "13:00-14:30") + "\n", MONDAY, 7));
    assertTrue(hourNames().contains("13:00"));
    HeadlessFx.run(() -> view.messages().setDates(TWELVE));
    HeadlessFx.awaitLayout(scene);
    List<String> names = hourNames();
    assertTrue(names.containsAll(List.of("10:00 AM", "1:00 PM")), names.toString());
    assertFalse(names.contains("13:00"));
    for (Label name : visible(Label.class)) {
      if (name.getStyleClass().contains("hour-name")) {
        assertTrue(name.getWidth() >= Math.floor(name.prefWidth(-1)), name.getText() + " is cut");
        assertTrue(name.getLayoutX() >= 0, name.getText() + " begins before the window");
      }
    }
  }

  static final DatePreferences TWELVE =
      new PreferencesReader().read("dates.clock = \"12h\"").preferences().dates();

  private List<String> hourNames() {
    return visible(Label.class).stream()
        .filter(name -> name.getStyleClass().contains("hour-name"))
        .map(Label::getText)
        .toList();
  }
}
