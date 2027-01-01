package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.model;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.DayReminders;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.testing.FakeEventSource;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.testing.Typeface;
import orgami.app.theme.Theme;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.When;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.timestamp.OrgDate;

/** Where the week by lines puts things, and what differs from the time grid. */
@ExtendWith(HeadlessFx.class)
class WeekLineViewTest extends ShownView<WeekLineView> {
  private static final double WIDTH = 1000;
  private static final double HEIGHT = 420;

  /** Accepts every change and makes none. */
  private static final CalendarChanges CHANGES =
      new CalendarChanges() {
        @Override
        public Optional<String> obstacle(SelectedEntry entry) {
          return Optional.empty();
        }

        @Override
        public void submit(Change change, Consumer<Result> done) {
          done.accept(new Result.Nothing());
        }
      };

  private final List<RowIntent> intents = new ArrayList<>();
  private volatile LocalDateTime now = MONDAY.minusDays(30).atTime(10, 24);

  // --- Help ------------------------------------------------------------------

  private void show(TimeGridModel model) {
    show(model, Language.ENGLISH, WIDTH, HEIGHT);
  }

  private void show(TimeGridModel model, Language language, double width, double height) {
    show(
        () -> {
          WeekLineView lines = new WeekLineView(Messages.load(language), () -> now);
          lines.setHandler(intents::add);
          lines.setDateChanges(CHANGES);
          lines.show(model);
          return lines;
        },
        width,
        height);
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

  private WeekLineSkin skin() {
    return (WeekLineSkin) view.getSkin();
  }

  private double hour() {
    return HeadlessFx.call(() -> skin().hourWidth());
  }

  private ScrollBar bar() {
    return (ScrollBar) view.lookup(".scroll-bar:horizontal");
  }

  private ScrollBar dayBar() {
    return (ScrollBar) view.lookup(".scroll-bar:vertical");
  }

  private Bounds bounds(String selector) {
    return bounds(HeadlessFx.call(() -> view.lookup(selector)));
  }

  private List<EntryChip> chips(String title) {
    return visible(EntryChip.class).stream()
        .filter(chip -> chip.item().title().equals(title))
        .toList();
  }

  private EntryChip chip(String title) {
    List<EntryChip> found = chips(title);
    assertEquals(1, found.size(), "chips of the entry");
    return found.getFirst();
  }

  /** The place of a minute of the day in the control. */
  private double x(double minute) {
    return bounds(".grid-viewport").getMinX()
        + HeadlessFx.call(() -> minute * skin().hourWidth() / 60 - Math.round(bar().getValue()));
  }

  private Bounds line(int day) {
    return bounds(visible(DayHeading.class).get(day));
  }

  private void assertOnLine(int day, Node node) {
    Bounds line = line(day);
    Bounds at = bounds(node);
    assertTrue(at.getMinY() > line.getMinY() && at.getMaxY() < line.getMaxY(), "on its line");
  }

  private void assertFromTo(double from, double to, Node node) {
    Bounds at = bounds(node);
    assertEquals(x(from) + 1, at.getMinX(), 1, "start");
    assertEquals(x(to), at.getMaxX(), 1, "end");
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

  private static boolean isShown(EntryChip chip, String part) {
    return HeadlessFx.call(() -> chip.lookup(part) != null && chip.lookup(part).isVisible());
  }

  private static String text(EntryChip chip, String part) {
    return HeadlessFx.call(() -> ((ChipText) chip.lookup(part)).getText());
  }

  private static ContextMenu menu() {
    return HeadlessFx.call(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .findFirst()
            .orElse(null));
  }

  private void fire(Node node, EventType<MouseEvent> type, double x, double y, int clicks) {
    on(() -> {
      Point2D at = view.localToScene(x, y);
      Point2D screen = view.localToScreen(x, y);
      boolean down = type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED;
      Event.fireEvent(
          node,
          new MouseEvent(
              type,
              at.getX(),
              at.getY(),
              screen.getX(),
              screen.getY(),
              MouseButton.PRIMARY,
              clicks,
              false,
              false,
              false,
              false,
              down,
              false,
              false,
              true,
              false,
              type != MouseEvent.MOUSE_DRAGGED,
              new PickResult(node, at.getX(), at.getY())));
    });
  }

  // --- Where a bar is (plan/UI.md §5) ------------------------------------------

  @Test
  void aBarGoesFromItsStartToItsEndOnTheLineOfItsDay() {
    show(
        model(
            entry("range", MONDAY, "09:00-11:30")
                + entry("time", MONDAY.plusDays(2), "13:00")
                + entry("short", MONDAY.plusDays(6), "15:00-15:05"),
            MONDAY,
            7));

    assertFromTo(9 * 60, 11.5 * 60, chip("range"));
    assertOnLine(0, chip("range"));
    // The default length of the preferences.
    assertFromTo(13 * 60, 14 * 60, chip("time"));
    assertOnLine(2, chip("time"));
    // As wide as a few letters.
    assertEquals(x(15 * 60) + 1, bounds(chip("short")).getMinX(), 1);
    assertTrue(bounds(chip("short")).getWidth() >= 28);
    assertOnLine(6, chip("short"));
  }

  @Test
  void whatGoesOverMidnightIsABarOnEachOfItsDays() {
    show(model(entry("night", MONDAY, "22:00-26:00"), MONDAY, 2));
    on(() -> bar().setValue(bar().getMax()));
    EntryChip evening = chip("night");
    assertOnLine(0, evening);
    assertFromTo(22 * 60, 24 * 60, evening);
    assertTrue(states(evening).contains("continues-after"));
    assertFalse(states(evening).contains("continues-before"));
    assertTrue(isShown(evening, ".chip-arrow-after"));
    assertTrue(evening.getAccessibleText().endsWith("goes on the next day"));

    on(() -> bar().setValue(0));
    EntryChip morning = chip("night");
    assertOnLine(1, morning);
    assertFromTo(0, 2 * 60, morning);
    assertTrue(states(morning).contains("continues-before"));
    assertTrue(isShown(morning, ".chip-arrow-before"));
    assertFalse(isShown(morning, ".chip-arrow-after"));
  }

  @Test
  void whatEndsAtMidnightIsNotOnTheNextDay() {
    show(model(entry("late", MONDAY, "22:00-24:00"), MONDAY, 2));
    on(() -> bar().setValue(bar().getMax()));

    assertFromTo(22 * 60, 24 * 60, chip("late"));
    assertFalse(states(chip("late")).contains("continues-after"));
    on(() -> bar().setValue(0));
    assertEquals(List.of(), chips("late"));
  }

  @Test
  void whatHasNoTimeIsAtTheStartOfItsLineAndADeadlineHasItsSignAndItsTime() {
    show(
        model(
            entry("whole", MONDAY, "") + "* TODO due\nDEADLINE: " + stamp(MONDAY, "17:00") + "\n",
            MONDAY,
            7));
    double hours = bounds(".grid-viewport").getMinX();
    for (String title : List.of("whole", "due")) {
      assertOnLine(0, chip(title));
      assertTrue(bounds(chip(title)).getMaxX() < hours, "before the hours");
      assertTrue(bounds(chip(title)).getMinX() >= line(0).getMaxX(), "after the day");
    }
    assertTrue(bounds(chip("whole")).getMaxY() <= bounds(chip("due")).getMinY());
    assertFalse(isShown(chip("whole"), ".chip-limit"));
    assertTrue(isShown(chip("due"), ".chip-limit"));
    assertTrue(isShown(chip("due"), ".chip-time"));
    assertEquals("17:00", text(chip("due"), ".chip-time"));
    assertEquals("deadline", chip("due").getAccessibleRoleDescription());
  }

  @Test
  void aRepeatAndAClosedEntryLookAsInTheTimeGrid() {
    show(
        model(
            "* TODO Rent\nDEADLINE: <2026-03-02 Mon +1d>\n* Walk\n<2026-03-02 Mon 9:00 +1d>\n",
            MONDAY,
            2,
            MONDAY));
    assertFalse(hasDashedFrame(chips("Rent").getFirst()));
    assertTrue(hasDashedFrame(chips("Rent").getLast()));
    assertFalse(states(chips("Walk").getFirst()).contains("repeat"));
    assertTrue(states(chips("Walk").getLast()).contains("repeat"));
    // It has no handles: only the date itself is moved.
    click(chips("Walk").getLast());
    assertEquals(0, handles());
    click(chips("Walk").getFirst());
    assertEquals(1, handles());

    String text = "* DONE Done\nCLOSED: [2026-03-02 Mon 11:00]\n";
    List<FileOutline> files = List.of(SampleAgenda.outline(Preferences.DEFAULTS, text));
    TimeGridRequest request =
        new TimeGridRequest(
            MONDAY,
            7,
            Filter.NONE,
            Preferences.DEFAULTS,
            files,
            WorkspaceAgenda.of(files, Preferences.DEFAULTS.agenda()),
            MONDAY,
            true,
            Set.of());
    TimeGridModel closed =
        CompletableFuture.supplyAsync(
                () -> request.evaluate(Messages.load(Language.ENGLISH), EntryColors.byCategory()))
            .join();
    show(closed);
    assertTrue(states(chip("Done")).contains("closed"));
    assertTrue(isShown(chip("Done"), ".chip-check"));
    assertFalse(isShown(chip("Done"), ".chip-bar"));
  }

  private int handles() {
    return (int)
        visible(Region.class).stream()
            .filter(node -> node.getStyleClass().contains("bar-handle"))
            .count();
  }

  // --- Overlaps ----------------------------------------------------------------

  /** One row after the other in the order of the time grid; a free row is taken too. */
  @Test
  void overlappingBarsShareTheHeightOfTheirLine() {
    show(
        model(
            entry("a", MONDAY, "09:00-12:00")
                + entry("b", MONDAY, "09:00-10:00")
                + entry("c", MONDAY, "09:30-10:30")
                + entry("d", MONDAY, "11:00-12:00")
                + entry("alone", MONDAY, "15:00-16:00"),
            MONDAY,
            7));

    Bounds a = bounds(chip("a"));
    Bounds b = bounds(chip("b"));
    Bounds c = bounds(chip("c"));
    Bounds d = bounds(chip("d"));
    assertTrue(a.getMaxY() <= b.getMinY() && b.getMaxY() <= c.getMinY(), "rows");
    assertEquals(b.getMinY(), d.getMinY());
    assertEquals(c.getMaxY(), d.getMaxY());
    assertTrue(a.getHeight() >= 14, "a line of text");
    assertTrue(bounds(chip("alone")).getHeight() > 2 * a.getHeight());
    for (String title : List.of("a", "b", "c", "d", "alone")) {
      assertOnLine(0, chip(title));
    }
  }

  @Test
  void whatFindsNoRowIsBehindAMarkUnderTheOthers() {
    show(model(many(12, "09:00-10:00"), MONDAY, 7));
    int shown = visible(EntryChip.class).size();
    MoreMark mark = visible(MoreMark.class).getFirst();

    assertTrue(shown >= 1, shown + " bars");
    assertEquals(12 - shown, mark.items().size());
    assertOnLine(0, mark);
    for (EntryChip chip : visible(EntryChip.class)) {
      assertFalse(bounds(chip).intersects(bounds(mark)), "the mark covers a bar");
    }
    type(KeyCode.HOME, KeyCode.END);
    assertEquals("+N", selected());
    type(KeyCode.ENTER);
    assertEquals(12 - shown, menu().getItems().size());
    MenuItem last = menu().getItems().getLast();
    HeadlessFx.run(last::fire);
    assertEquals(1, intents.size());
    assertEquals(((RowIntent.Open) intents.getFirst()).row().plainTitle(), selected());

    // More room gives more rows.
    show(model(many(5, "09:00-10:00"), MONDAY, 1));
    assertEquals(5, visible(EntryChip.class).size());
  }

  @Test
  void theMarkStaysInSightAsLongAsWhatItStandsFor() {
    show(model(many(12, "06:00-22:00"), MONDAY, 7));
    Bounds hours = bounds(".grid-viewport");

    for (double value : new double[] {0, 300, 500}) {
      on(() -> bar().setValue(value));
      Bounds mark = bounds(visible(MoreMark.class).getFirst());
      assertTrue(
          mark.getMinX() >= hours.getMinX() && mark.getMaxX() <= hours.getMaxX(), "at " + value);
    }
  }

  @Test
  void theLaneHasAMarkToo() {
    show(model(many(5, "") + "* TODO due\nDEADLINE: " + stamp(MONDAY, "") + "\n", MONDAY, 7));
    MoreMark mark = visible(MoreMark.class).getFirst();

    assertEquals(1, visible(EntryChip.class).size());
    assertEquals(5, mark.items().size());
    assertOnLine(0, mark);
    assertEquals("5 more entries", mark.getAccessibleText());
  }

  // --- Frame, now, sizes -----------------------------------------------------------

  @Test
  void theHoursOfTheWorkingDayFillTheWidthAndTheNightIsShaded() {
    show(model("* Nothing\n", MONDAY, 7));
    Bounds hours = bounds(".grid-viewport");
    double first = x(7 * 60);
    double last = x(20 * 60);

    assertTrue(first >= hours.getMinX() + 8 && first <= hours.getMinX() + 40, first + " px");
    assertTrue(last <= hours.getMaxX() && last >= hours.getMaxX() - 40, last + " px");
    List<Bounds> night =
        HeadlessFx.call(() -> view.lookupAll(".outside-hours").stream().toList()).stream()
            .map(this::bounds)
            .toList();
    assertEquals(first, night.getFirst().getMaxX(), 1);
    assertEquals(last, night.getLast().getMinX(), 1);
    on(() -> bar().setValue(100));
    on(() -> view.show(model("* Nothing\n", MONDAY.plusDays(7), 7)));
    assertEquals(100, bar().getValue());
  }

  @Test
  void todayIsTintedAndTheLineOfNowIsBehindTheBarsWithItsTimeAbove() {
    now = MONDAY.plusDays(1).atTime(10, 10);
    show(model(entry("long", MONDAY.plusDays(1), "09:30-12:00"), MONDAY, 7, MONDAY.plusDays(1)));

    assertEquals(line(1).getMinY(), bounds(".today-line").getMinY());
    assertTrue(bounds(".today-line").getWidth() > 900);
    Bounds line = bounds(".now-line");
    assertEquals(x(610), line.getMinX(), 1);
    assertEquals(bounds(".grid-viewport").getHeight(), line.getHeight());
    Label time = (Label) HeadlessFx.call(() -> view.lookup(".now-time"));
    assertEquals("10:10", HeadlessFx.call(time::getText));
    assertEquals(line.getMinX() + 1, bounds(time).getCenterX(), 1);
    // The names of the hours that it would cover give way.
    assertFalse(hourName("10:00").isVisible());
    assertTrue(hourName("9:00").isVisible());
    Node bar = chip("long");
    HeadlessFx.run(() -> {
      Node drawn = view.lookup(".now-line");
      assertSame(drawn.getParent(), bar.getParent());
      List<Node> all = drawn.getParent().getChildrenUnmodifiable();
      assertTrue(all.indexOf(drawn) < all.indexOf(bar), "behind the bar");
      assertEquals(bar.getViewOrder(), drawn.getViewOrder());
    });
    assertEquals("9:30", text(chip("long"), ".chip-time"));
    assertTrue(isShown(chip("long"), ".chip-time"));

    now = now.plusDays(9);
    on(view::updateNow);
    assertFalse(HeadlessFx.call(() -> view.lookup(".now-line").isVisible()));
    assertFalse(HeadlessFx.call(time::isVisible));
    assertTrue(hourName("10:00").isVisible());
  }

  /** Beside the label of now, a name of an hour that it does not reach stays. */
  @ParameterizedTest
  @EnumSource(Typeface.class)
  void onlyTheNamesUnderTheTimeOfNowGiveWay(Typeface font) {
    now = MONDAY.atTime(9, 0);
    show(model("* Nothing\n", MONDAY, 7, MONDAY));
    on(() -> Theme.apply(view.getScene(), font.in(TestWorkspace.PANES)));
    assertOnlyTheNamesUnderNowGiveWay();
    // An hour is now wider than two names, whatever the face: between two hours both stay.
    on(() -> view.zoomProperty().set(TimeGridView.MAX_ZOOM));
    assertOnlyTheNamesUnderNowGiveWay();
    now = MONDAY.atTime(9, 30);
    on(view::updateNow);
    assertTrue(hourName("9:00").isVisible());
    assertTrue(hourName("10:00").isVisible());
  }

  private void assertOnlyTheNamesUnderNowGiveWay() {
    Label time = (Label) HeadlessFx.call(() -> view.lookup(".now-time"));
    for (int minute = 0; minute <= 60; minute += 5) {
      now = MONDAY.atTime(9, 0).plusMinutes(minute);
      on(view::updateNow);
      for (String hour : List.of("8:00", "9:00", "10:00", "11:00")) {
        Label name = hourName(hour);
        assertEquals(
            HeadlessFx.call(() ->
                name.getLayoutX() + name.getWidth() <= time.getLayoutX()
                    || time.getLayoutX() + time.getWidth() <= name.getLayoutX()),
            name.isVisible(),
            hour + " at " + now);
      }
    }
  }

  private Label hourName(String text) {
    return HeadlessFx.call(() ->
        view.lookupAll(".hour-name").stream()
            .map(Label.class::cast)
            .filter(name -> name.getText().equals(text))
            .findFirst()
            .orElseThrow());
  }

  /** The time goes first, then the keyword. */
  @Test
  void whatDoesNotFitInABarGoesInItsOrder() {
    now = MONDAY.atTime(6, 0);
    String text =
        entry("TODO Long bar", MONDAY, "08:00-12:00")
            + entry("TODO Bar", MONDAY, "13:00-14:00")
            + entry("TODO Some words", MONDAY, "15:00-15:30");
    show(model(text, MONDAY, 7, MONDAY));

    assertTrue(isShown(chip("Long bar"), ".chip-time"));
    assertTrue(isShown(chip("Long bar"), ".chip-keyword"));
    assertFalse(isShown(chip("Bar"), ".chip-time"));
    assertTrue(isShown(chip("Bar"), ".chip-keyword"));
    assertFalse(isShown(chip("Some words"), ".chip-time"));
    assertFalse(isShown(chip("Some words"), ".chip-keyword"));
    assertTrue(isShown(chip("Some words"), ".chip-title"));
    // On another day than today it is the same.
    show(model(text, MONDAY, 7, MONDAY.plusDays(1)));
    assertEquals("8:00", text(chip("Long bar"), ".chip-time"));
    assertTrue(isShown(chip("Long bar"), ".chip-time"));
    assertFalse(isShown(chip("Bar"), ".chip-time"));
  }

  /** From the widest to the narrowest: all, the time and the first words, the title alone. */
  @Test
  void aBarNamesItsStartAsLongAsTheFirstWordOfItsTitleIsWhole() {
    show(
        model(
            entry("Visit of the site by the river", MONDAY, "09:00-12:00")
                + "* Watch\n"
                + stamp(MONDAY.plusDays(1), "15:00")
                + "--"
                + stamp(MONDAY.plusDays(2), "11:00")
                + "\n",
            MONDAY,
            7));
    EntryChip chip = chip("Visit of the site by the river");
    assertTrue(HeadlessFx.call(chip::getAccessibleText).contains("9:00–12:00"));
    String title = "Visit of the site by the river";
    int all = 0;
    int cut = 0;
    int alone = 0;
    for (int width = 320; width > 24; width -= 3) {
      int wide = width;
      List<String> drawn =
          HeadlessFx.call(() -> {
            // Too low for two lines.
            chip.place(0, 0, wide, 22);
            chip.layout();
            ChipText time = (ChipText) chip.lookup(".chip-time");
            ChipText words = (ChipText) chip.lookup(".chip-title");
            words.layout();
            if (time.isVisible()) {
              assertTrue(time.getWidth() >= time.wantedWidth(), "the time is whole");
              assertTrue(time.getLayoutX() + time.getWidth() < words.getLayoutX());
            }
            assertTrue(words.isVisible() && words.getLayoutX() + words.getWidth() <= wide);
            return List.of(
                time.isVisible() ? time.getText() : "", ((Text) words.lookup(".text")).getText());
          });
      if (drawn.getFirst().isEmpty()) {
        alone++;
      } else {
        assertEquals(0, alone, "the time goes once, at " + width);
        assertEquals("9:00", drawn.getFirst());
        assertTrue(drawn.getLast().startsWith("Visit"), drawn.getLast());
        if (drawn.getLast().equals(title)) {
          all++;
        } else {
          cut++;
        }
      }
    }
    assertTrue(all > 5 && cut > 5 && alone > 5, all + " " + cut + " " + alone);

    // The part of the next day does not start there.
    List<EntryChip> watch = chips("Watch");
    assertEquals(2, watch.size());
    assertEquals(List.of("15:00", ""), watch.stream().map(one -> text(one, ".chip-time")).toList());
  }

  @Test
  void aTitleGoesOnTwoLinesOnlyBetweenWords() {
    show(
        model(
            entry("Extraordinarily", MONDAY, "09:00-10:00")
                + entry("Some words", MONDAY, "13:00-14:00"),
            MONDAY,
            7));
    assertFalse(wraps(chip("Extraordinarily")));
    assertTrue(wraps(chip("Some words")));
  }

  private static boolean wraps(EntryChip chip) {
    return HeadlessFx.call(() -> ((ChipText) chip.lookup(".chip-title")).isWrapText());
  }

  @Test
  void daysThatWouldBeTooLowScroll() {
    show(
        model(entry("sunday", MONDAY.plusDays(6), "09:00-10:00"), MONDAY, 7),
        Language.ENGLISH,
        760,
        200);
    assertTrue(HeadlessFx.call(() -> dayBar().isVisible()));
    assertTrue(line(0).getHeight() >= 39);
    double name = bounds(hourName("9:00")).getMinY();

    on(() -> assertTrue(view.select(row -> row.plainTitle().equals("sunday"))));

    Bounds hours = bounds(".grid-viewport");
    assertTrue(bounds(chip("sunday")).getMaxY() <= hours.getMaxY());
    assertTrue(bounds(chip("sunday")).getMinY() >= hours.getMinY());
    assertOnLine(6, chip("sunday"));
    assertEquals(name, bounds(hourName("9:00")).getMinY());

    show(model("* Nothing\n", MONDAY, 1));
    assertFalse(HeadlessFx.call(() -> dayBar().isVisible()));
    assertEquals(bounds(".grid-viewport").getHeight(), line(0).getHeight());
  }

  // --- Scrolling and zoom -------------------------------------------------------------

  @Test
  void zoomKeepsTheMiddleAndHasLimits() {
    show(model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 7));
    double hour = hour();
    double wide = bounds(".grid-viewport").getWidth();
    double middle = (bar().getValue() + wide / 2) / hour;

    on(view::zoomIn);
    assertEquals(hour * 1.25, hour(), 1);
    assertEquals(middle, (bar().getValue() + wide / 2) / hour(), 0.05);
    assertFromTo(9 * 60, 10 * 60, chip("a"));

    on(() -> view.zoomProperty().set(100));
    assertEquals(TimeGridView.MAX_ZOOM, view.zoomProperty().get());
    on(() -> view.zoomProperty().set(0));
    assertEquals(TimeGridView.MIN_ZOOM, view.zoomProperty().get());
    // The names of the hours do not touch.
    List<Bounds> names =
        visible(Label.class).stream()
            .filter(name -> name.getStyleClass().contains("hour-name"))
            .map(this::bounds)
            .toList();
    for (int i = 1; i < names.size(); i++) {
      assertTrue(names.get(i - 1).getMaxX() < names.get(i).getMinX());
    }
  }

  @Test
  void theKeyboardZooms() {
    show(model("* Nothing\n", MONDAY, 7));

    HeadlessFx.typeShortcut(KeyCode.EQUALS);
    assertEquals(1.25, HeadlessFx.call(() -> view.zoomProperty().get()));
    type(KeyCode.MINUS, KeyCode.MINUS);
    assertEquals(0.8, HeadlessFx.call(() -> view.zoomProperty().get()), 1e-9);
    type(KeyCode.DIGIT0);
    assertEquals(1, HeadlessFx.call(() -> view.zoomProperty().get()));
  }

  @Test
  void theWheelScrollsTheHoursAndTheDaysIfTheyDoNotFit() {
    show(model(entry("a", MONDAY, "09:00"), MONDAY, 7));
    double before = bounds(chip("a")).getMinX();
    on(() -> view.fireEvent(wheel(0, -40)));
    assertEquals(before - 40, bounds(chip("a")).getMinX());
    on(() -> view.fireEvent(wheel(40, 3)));
    assertEquals(before, bounds(chip("a")).getMinX());

    show(model("* Nothing\n", MONDAY, 7), Language.ENGLISH, 760, 200);
    double at = bar().getValue();
    on(() -> view.fireEvent(wheel(0, -30)));
    assertEquals(30, dayBar().getValue());
    assertEquals(at, bar().getValue());
  }

  private static ScrollEvent wheel(double deltaX, double deltaY) {
    return new ScrollEvent(
        ScrollEvent.SCROLL,
        400,
        100,
        400,
        100,
        false,
        false,
        false,
        false,
        false,
        false,
        deltaX,
        deltaY,
        deltaX,
        deltaY,
        ScrollEvent.HorizontalTextScrollUnits.NONE,
        0,
        ScrollEvent.VerticalTextScrollUnits.NONE,
        0,
        0,
        null);
  }

  // --- Going through the entries ---------------------------------------------------------

  private void showThreeDays() {
    show(
        model(
            entry("early", MONDAY, "08:00-09:00")
                + entry("late", MONDAY, "23:00-23:30")
                + entry("whole", MONDAY, "")
                + entry("other", MONDAY.plusDays(2), "22:00-23:00"),
            MONDAY,
            3));
  }

  @Test
  void leftAndRightGoThroughTheBarsUpAndDownThroughTheDays() {
    showThreeDays();

    type(KeyCode.RIGHT);
    assertEquals("whole", selected());
    type(KeyCode.RIGHT, KeyCode.RIGHT);
    assertEquals("late", selected());
    // It was at the right of the hours in sight.
    assertTrue(bounds(chip("late")).getMaxX() <= WIDTH);
    type(KeyCode.DOWN);
    assertEquals("none", selected());
    assertEquals(MONDAY.plusDays(1), day());
    assertTrue(states(visible(DayHeading.class).get(1)).contains("cursor"));
    type(KeyCode.DOWN, KeyCode.END);
    assertEquals("other", selected());
    type(KeyCode.LEFT);
    assertEquals("none", selected());
    HeadlessFx.typeShortcut(KeyCode.UP);
    assertEquals(MONDAY, day());
    HeadlessFx.typeShortcut(KeyCode.END);
    assertEquals("other", selected());
    HeadlessFx.typeShortcut(KeyCode.HOME);
    assertEquals("whole", selected());
  }

  @Test
  void clicksSelectOpenAndAskForTheMenu() {
    showThreeDays();
    click(chip("early"));
    assertEquals("early", selected());
    assertEquals(MONDAY, day());
    assertEquals(
        new SelectedEntry(chip("early").item().row().entry()),
        HeadlessFx.call(() -> view.selectionProperty().get().entry().orElseThrow()));
    assertEquals(List.of(), intents);

    type(KeyCode.ENTER);
    EntryChip early = chip("early");
    HeadlessFx.run(() -> {
      Bounds at = early.localToScreen(early.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    assertEquals(2, intents.size());
    assertTrue(intents.stream().allMatch(RowIntent.Open.class::isInstance));

    intents.clear();
    requestMenu(chip("whole"), false);
    assertEquals("whole", selected());
    requestMenu(view, true);
    assertEquals(2, intents.size());
    assertTrue(intents.stream().allMatch(RowIntent.ShowMenu.class::isInstance));

    click(visible(DayHeading.class).get(1));
    assertEquals("none", selected());
    assertEquals(MONDAY.plusDays(1), day());
    click(chip("early"));
    click(bar());
    click(hourName("10:00"));
    assertEquals("early", selected());
  }

  private void requestMenu(Node node, boolean keys) {
    on(() -> {
      Bounds at = node.localToScene(node.getLayoutBounds());
      Event.fireEvent(
          node,
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              at.getCenterX(),
              at.getCenterY(),
              at.getCenterX(),
              at.getCenterY(),
              keys,
              new PickResult(node, at.getCenterX(), at.getCenterY())));
    });
  }

  // --- Events of the system calendar ----------------------------------------------------------

  @Test
  void anEventIsShownAndNeverSelectedForACommand() {
    TimeGridModel entries = model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 7);
    SystemEvent event =
        new SystemEvent(
            "Dentist",
            MONDAY.atTime(11, 0),
            MONDAY.atTime(12, 0),
            false,
            "Home",
            Optional.of("#336699"),
            Optional.empty(),
            false);
    show(new SystemEventItems(List.of(event), Messages.load(Language.ENGLISH)).in(entries));

    assertFromTo(11 * 60, 12 * 60, chip("Dentist"));
    assertTrue(states(chip("Dentist")).contains("event"));
    click(chip("Dentist"));
    assertEquals(1, intents.size());
    assertTrue(intents.getFirst() instanceof RowIntent.ShowEvent);
    assertEquals(Optional.empty(), HeadlessFx.call(() -> view.selectionProperty().get().entry()));
    assertEquals(0, handles());

    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      robot.keyType(KeyCode.RIGHT);
      robot.keyRelease(KeyCode.ALT);
    });
    Label notice = (Label) HeadlessFx.call(() -> view.lookup(".grid-notice"));
    assertTrue(HeadlessFx.call(notice::isVisible));
    assertTrue(HeadlessFx.call(notice::getText).startsWith("This is an event"));
  }

  @Test
  void aReminderIsAFlagAtItsTimeAndInTheLaneWithoutOne() {
    TimeGridModel entries = model(entry("a", MONDAY, "11:30-13:00"), MONDAY, 7);
    FakeEventSource source =
        new FakeEventSource()
            .with(
                SystemReminder.at("Call", MONDAY.atTime(11, 0), "Errands"),
                SystemReminder.at("Lock up", MONDAY.plusDays(3).atTime(14, 0), "Errands"),
                SystemReminder.onDay("Bread", MONDAY, "Errands"));
    show(
        new SystemReminderItems(
                source,
                MONDAY,
                MONDAY.plusDays(6),
                entries.today(),
                DayReminders.Rule.DEFAULT,
                Messages.load(Language.ENGLISH),
                CalendarEntries.DEFAULTS)
            .in(entries));

    Bounds call = bounds(chip("Call"));
    assertEquals(x(11 * 60) + 1, call.getMinX(), 1);
    assertOnLine(0, chip("Call"));
    // Beside what its title overlaps.
    Bounds entry = bounds(chip("a"));
    assertTrue(call.getMaxX() > entry.getMinX());
    assertTrue(call.getMaxY() <= entry.getMinY() || entry.getMaxY() <= call.getMinY());
    assertTrue(bounds(chip("Lock up")).getHeight() < 26, "one line");
    assertOnLine(3, chip("Lock up"));
    assertOnLine(0, chip("Bread"));
    assertTrue(bounds(chip("Bread")).getMaxX() < bounds(".grid-viewport").getMinX());
    assertEquals(0, handles());
    click(chip("Lock up"));
    assertTrue(intents.getFirst() instanceof RowIntent.ShowReminder);
    assertEquals("none", selected());
  }

  // --- A new entry ------------------------------------------------------------------------------

  private AtomicReference<When> created() {
    AtomicReference<When> created = new AtomicReference<>();
    HeadlessFx.run(() -> view.setOnCreate(created::set));
    return created;
  }

  /** From and to in minutes of the day; what is expected is what {@link Slot} gives a time grid. */
  @ParameterizedTest
  @CsvSource({"545, 640", "640, 545", "545, 549"})
  void aRangeIsDrawnOnAnEmptyPlaceOfALine(double from, double to) {
    show(model("* Nothing\n", MONDAY, 7));
    AtomicReference<When> created = created();
    double y = line(3).getCenterY();
    double start = x(from);
    // A drag has some length, whatever it draws.
    double end = Math.abs(x(to) - start) < 4 ? start + 4 : x(to);
    Node hours = HeadlessFx.call(() -> view.lookup(".grid-viewport"));

    fire(hours, MouseEvent.MOUSE_PRESSED, start, y, 1);
    fire(hours, MouseEvent.MOUSE_DRAGGED, end, y + 60, 1);
    assertTrue(HeadlessFx.call(() -> view.lookup(".drawn-range").isVisible()));
    assertTrue(HeadlessFx.call(() -> view.lookup(".held-time").isVisible()));
    fire(hours, MouseEvent.MOUSE_RELEASED, end, y + 60, 1);

    double drawnTo = from + (end - start) * 60 / hour();
    assertEquals(Slot.drawn(MONDAY.plusDays(3), from, drawnTo, 15).when(), created.get());
    assertFalse(HeadlessFx.call(() -> view.lookup(".drawn-range").isVisible()));
  }

  @Test
  void aDoubleClickGivesATimeOrTheDay() {
    show(model("* Nothing\n", MONDAY, 7));
    AtomicReference<When> created = created();
    Node hours = HeadlessFx.call(() -> view.lookup(".grid-viewport"));

    fire(hours, MouseEvent.MOUSE_CLICKED, x(620), line(2).getCenterY(), 2);
    assertEquals(Slot.at(MONDAY.plusDays(2), 620, 15).when(), created.get());
    Node name = visible(DayHeading.class).get(4);
    fire(name, MouseEvent.MOUSE_CLICKED, 5, line(4).getCenterY(), 2);
    assertEquals(When.day(OrgDate.of(MONDAY.plusDays(4))), created.get());
  }

  @Test
  void theKeyboardDrawsARangeAlongTheLine() {
    show(model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 7));
    AtomicReference<When> created = created();
    on(() -> view.select(row -> true));

    shift(KeyCode.RIGHT, KeyCode.RIGHT);
    type(KeyCode.DOWN, KeyCode.RIGHT);
    Node focus =
        HeadlessFx.call(() -> (Node) view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
    assertEquals(
        "Tuesday 3 March 2026, 9:15–9:45. Enter makes a new entry, Escape gives up.",
        focus.getAccessibleText());
    type(KeyCode.ENTER);

    assertEquals(
        new Slot(MONDAY.plusDays(1).atTime(9, 15), Optional.of(MONDAY.plusDays(1).atTime(9, 45)))
            .when(),
        created.get());
    created.set(null);
    shift(KeyCode.LEFT);
    type(KeyCode.ESCAPE, KeyCode.ENTER);
    assertNull(created.get());
  }

  private void shift(KeyCode... keys) {
    on(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      for (KeyCode key : keys) {
        robot.keyType(key);
      }
      robot.keyRelease(KeyCode.SHIFT);
    });
  }

  // --- Entries dragged from a list ----------------------------------------------------------

  @Test
  void entriesOfAListComeToATimeOrToADay() {
    show(model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 7));
    EntryRow row = chip("a").item().row();
    ComingEntries coming = new ComingEntries(List.of(row), chip("a").item().tint(), 60);

    double afternoon = x(14 * 60 + 2);
    double wednesday = line(2).getCenterY();
    double friday = line(4).getCenterY();
    on(() -> view.bring(coming, afternoon, wednesday, false));
    assertEquals(2, chips("a").size(), "the entry and where it would be");
    TimeBlock block = HeadlessFx.call(() -> view.takeIn().orElseThrow());
    assertEquals(MONDAY.plusDays(2), block.day());
    assertEquals(14 * 60, block.start().orElseThrow().toMinutes());
    // The next frame is without them.
    on(() -> {});
    assertEquals(1, chips("a").size());

    // On the lane, the day alone.
    double lane = bounds(".grid-viewport").getMinX() - 20;
    on(() -> view.bring(coming, lane, friday, false));
    assertEquals(
        Optional.of(new TimeBlock(MONDAY.plusDays(4), Optional.empty())),
        HeadlessFx.call(view::takeIn));

    // The ruler is no day.
    on(() -> view.bring(coming, afternoon, 5, false));
    assertEquals(Optional.empty(), HeadlessFx.call(view::takeIn));
    on(() -> view.bring(coming, lane, friday, false));
    on(view::sendAway);
    assertEquals(Optional.empty(), HeadlessFx.call(view::takeIn));
  }

  // --- Handles ---------------------------------------------------------------------------------

  /** A handle reaches out of its bar: pressing it there takes the edge, not the empty place. */
  @Test
  void aHandleTakesTheEdgeOfTheSelectedBar() {
    show(model(entry("a", MONDAY, "09:00-10:00"), MONDAY, 7));
    created();
    click(chip("a"));
    assertEquals(2, handles());
    Bounds bar = bounds(chip("a"));
    Node end = HeadlessFx.call(() -> view.lookupAll(".bar-handle").stream().toList().getLast());
    double x = bar.getMaxX() + 2;
    fire(end, MouseEvent.MOUSE_MOVED, x, bar.getCenterY(), 0);
    assertEquals(Cursor.H_RESIZE, HeadlessFx.call(view::getCursor));

    fire(end, MouseEvent.MOUSE_PRESSED, x, bar.getCenterY(), 1);
    fire(end, MouseEvent.MOUSE_DRAGGED, x + hour(), bar.getCenterY(), 1);

    assertEquals(
        new Slot(MONDAY.atTime(9, 0), Optional.of(MONDAY.atTime(11, 0))),
        HeadlessFx.call(() -> view.gestures().ghosts().getFirst().slot()));
    assertEquals(0, handles());
    assertEquals(
        "9:00–11:00", HeadlessFx.call(() -> ((Label) view.lookup(".held-time")).getText()));
    type(KeyCode.ESCAPE);
    assertEquals(2, handles());
  }

  // --- Models, screen readers, logs --------------------------------------------------------------

  @Test
  void withoutAModelThereIsNothingAndKeysDoNothing() {
    show(TimeGridModel.EMPTY);
    type(KeyCode.DOWN, KeyCode.RIGHT, KeyCode.HOME, KeyCode.ENTER);

    assertEquals(List.of(), visible(DayHeading.class));
    assertEquals(GridCursor.NONE, HeadlessFx.call(() -> view.selectionProperty().get()));
  }

  @Test
  void scrollingRecyclesTheChipsAndTheSameTextsAreNotWrittenAgain() {
    TimeGridModel first = model(SampleGrid.week(300), MONDAY, 7);
    TimeGridModel same = model(SampleGrid.week(300), MONDAY, 7);
    show(first);
    on(() -> bar().setValue(0));
    on(() -> bar().setValue(bar().getMax()));
    int before = HeadlessFx.call(() -> skin().bindings());
    on(() -> view.show(same));
    assertEquals(before, HeadlessFx.call(() -> skin().bindings()));
    Bounds hours = bounds(".grid-viewport");
    for (EntryChip chip : visible(EntryChip.class)) {
      if (chip.where() == DayArrangement.Place.HOURS) {
        assertTrue(bounds(chip).getMaxX() > hours.getMinX(), "out of sight");
        assertTrue(bounds(chip).getMinX() < hours.getMaxX(), "out of sight");
      }
    }
  }

  @Test
  void aScreenReaderFindsTheDaysAndTheirEntries() {
    showThreeDays();
    HeadlessFx.run(() -> {
      assertEquals(AccessibleRole.LIST_VIEW, view.getAccessibleRole());
      assertEquals(
          "Calendar, Monday 2 March 2026 to Wednesday 4 March 2026", view.getAccessibleText());
      assertTrue(view.getAccessibleHelp().startsWith("Left and Right change the entry"));
      assertEquals(4, view.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT));
      EntryChip first =
          (EntryChip) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 0);
      assertEquals("whole, all day, Monday 2 March 2026, demo", first.getAccessibleText());
      assertNull(view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, 2));
    });
    type(KeyCode.RIGHT);
    HeadlessFx.run(() -> {
      EntryChip focus = (EntryChip) view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM);
      assertEquals("whole", focus.item().title());
      assertEquals(
          List.of(focus), view.queryAccessibleAttribute(AccessibleAttribute.SELECTED_ITEMS));
    });
  }

  @Test
  void noDescriptionOfANodeHasTextOfAnEntry() {
    show(model(entry("Secretword", MONDAY, "09:00"), MONDAY, 1));
    click(chip("Secretword"));

    List<String> texts =
        HeadlessFx.call(() ->
            Stream.concat(
                    all(view).filter(node -> !(node instanceof Text)).map(Node::toString),
                    Stream.of(view.selectionProperty().get().toString()))
                .toList());
    assertTrue(texts.stream().noneMatch(text -> text.toLowerCase(Locale.ROOT).contains("secret")));
  }

  /** The colours are the tokens of orgami.css, which have both appearances. */
  @Test
  void theStylesheetNamesNoColor() {
    String css =
        TestWorkspace.resource("/orgami/app/theme/weekline.css").replaceAll("(?s)/\\*.*?\\*/", "");

    assertTrue(css.contains(".week-lines"));
    assertFalse(css.matches("(?s).*(#[0-9a-fA-F]{3}|rgba?\\(|hsba?\\(|white|black).*"));
  }

  // --- Images for the review
  // ------------------------------------------------------------------------

  private static String of(String category, String heading, String planning) {
    return "* "
        + heading
        + "\n"
        + planning
        + "\n:PROPERTIES:\n:CATEGORY: "
        + category
        + "\n:END:\n";
  }

  private static TimeGridModel invented(Language language) {
    LocalDate wednesday = MONDAY.plusDays(2);
    String text =
        of("choir", "Rehearsal", stamp(MONDAY, "09:00-11:00"))
            + of("house", "Plumber", stamp(MONDAY, "13:00-14:00"))
            + of("garden", "Order the seeds", stamp(MONDAY, ""))
            + of("garden", "Greenhouse", stamp(MONDAY.plusDays(1), "09:00-11:30"))
            + of("house", "TODO Paint the door", stamp(MONDAY.plusDays(1), "10:30-13:00"))
            + of("choir", "Scores", stamp(MONDAY.plusDays(1), "11:00-12:00"))
            + of("choir", "DONE Print", stamp(wednesday, "08:00-09:30"))
            + of("garden", "Visit of the nursery", stamp(wednesday, "10:30-12:30"))
            + of("house", "Call Ada", stamp(wednesday, "14:00-15:00"))
            + of("choir", "TODO Programme", "SCHEDULED: " + stamp(wednesday, "16:30-18:30"))
            + of("garden", "Compost", stamp(MONDAY.plusDays(3), "09:00-10:00 +1d"))
            + of("house", "Night train", stamp(MONDAY.plusDays(3), "18:30-26:00"))
            + of("house", "TODO Insurance", "DEADLINE: " + stamp(MONDAY.plusDays(4), "17:00"))
            + of("garden", "Neighbours", stamp(MONDAY.plusDays(4), ""))
            + of("choir", "Lights", stamp(MONDAY.plusDays(4), "14:00-16:00"))
            + of("choir", "Sound", stamp(MONDAY.plusDays(4), "14:00-15:00"))
            + of("house", "Doors", stamp(MONDAY.plusDays(4), "14:30-16:30"))
            + of("house", "Tickets", stamp(MONDAY.plusDays(4), "14:30-15:30"))
            + of("garden", "Posters", stamp(MONDAY.plusDays(4), "14:45-16:00"))
            + of("choir", "Concert", stamp(MONDAY.plusDays(5), "17:00-19:30"));
    TimeGridModel entries =
        SampleGrid.model(
            SampleAgenda.outline(Preferences.DEFAULTS, text),
            Preferences.DEFAULTS,
            MONDAY,
            7,
            wednesday,
            Filter.NONE,
            language);
    return new SystemEventItems(
            List.of(
                new SystemEvent(
                    "Dentist",
                    MONDAY.plusDays(3).atTime(12, 0),
                    MONDAY.plusDays(3).atTime(13, 30),
                    false,
                    "Home",
                    Optional.empty(),
                    Optional.empty(),
                    false)),
            Messages.load(language))
        .in(entries);
  }

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    now = MONDAY.plusDays(2).atTime(10, 50);
    String name = "week-lines-" + language.name().toLowerCase(Locale.ROOT);
    for (int width : new int[] {1000, 760}) {
      show(invented(language), language, width, 420);
      click(chip("Visit of the nursery"));
      // Away, for the look without the pointer.
      HeadlessFx.run(() -> new Robot().mouseMove(0, 0));
      Snapshots.save(name + "-" + width, scene);
    }
    on(() -> bar().setValue(bar().getMax()));
    Snapshots.save(name + "-760-evening", scene);
    show(invented(language), language, 760, 220);
    Snapshots.save(name + "-760-low", scene);
    show(
        SampleGrid.model(
            "* A\n" + stamp(MONDAY, "09:00-11:00") + "\n* B\n" + stamp(MONDAY, "10:00-12:00"),
            MONDAY,
            1),
        language,
        760,
        420);
    Snapshots.save(name + "-one-day", scene);
  }

  /** The ring is for who comes with the keyboard: here from a field. */
  @Test
  void snapshotsWithTheKeyboard() {
    now = MONDAY.plusDays(2).atTime(10, 50);
    show(invented(Language.ENGLISH));
    on(() -> scene.getRoot().getStyleClass().add("compact"));
    on(() -> view.select(row -> row.plainTitle().equals("Paint the door")));
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      field.setManaged(false);
      ((StackPane) scene.getRoot()).getChildren().addFirst(field);
      field.requestFocus();
    });
    type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    Snapshots.save("week-lines-focus-compact", scene);
    created();
    on(() -> view.goTo(MONDAY.plusDays(5)));
    shift(KeyCode.RIGHT, KeyCode.RIGHT, KeyCode.RIGHT, KeyCode.RIGHT);
    Snapshots.save("week-lines-drawn", scene);
  }

  @ParameterizedTest
  @CsvSource({"1000", "700"})
  void theHoursFollowTheClockThatIsAskedForAndDoNotCross(double width) {
    show(model(entry("Walk", MONDAY, "13:00-14:30"), MONDAY, 7), Language.ENGLISH, width, HEIGHT);
    assertTrue(hourNames().stream().anyMatch(name -> name.getText().equals("13:00")));
    HeadlessFx.run(() -> view.messages().setDates(TimeGridViewTest.TWELVE));
    HeadlessFx.awaitLayout(scene);
    List<Label> names = hourNames();
    assertTrue(names.stream().anyMatch(name -> name.getText().equals("1:00 PM")));
    for (int i = 1; i < names.size(); i++) {
      Label name = names.get(i);
      assertTrue(
          bounds(names.get(i - 1)).getMaxX() <= bounds(name).getMinX(),
          names.get(i - 1).getText() + " crosses " + name.getText());
    }
  }

  private List<Label> hourNames() {
    return visible(Label.class).stream()
        .filter(name -> name.getStyleClass().contains("hour-name"))
        .sorted(Comparator.comparingDouble(name -> bounds(name).getMinX()))
        .toList();
  }
}
