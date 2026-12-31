package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleMonth.MARCH;
import static orgami.app.calendar.SampleMonth.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** A day opened in the month: the band of its owner under its week (plan/UI.md §3). */
@ExtendWith(HeadlessFx.class)
class MonthBandTest extends ShownView<MonthGridView> {
  private static final String ENTRIES =
      "* Choir\n" + stamp(MONDAY, "09:00") + "\n* Ferns\n" + stamp(MONDAY, "") + "\n";

  private final List<String> told = new ArrayList<>();
  private SampleBand band;

  // --- Help ------------------------------------------------------------------

  /** As an owner does it: what the grid asks for is done. */
  private void show(MonthGridModel model, double width, double height) {
    show(
        () -> {
          MonthGridView grid = new MonthGridView(Messages.load(Language.ENGLISH));
          grid.show(model);
          grid.setOnOpenDay(day -> {
            told.add("open " + day);
            open(grid, day);
          });
          grid.setOnCloseDay(() -> {
            told.add("close");
            grid.closeDay();
          });
          grid.setOnCreate(date -> told.add("create"));
          return grid;
        },
        width,
        height);
  }

  private void open(MonthGridView grid, LocalDate day) {
    band =
        new SampleBand(
            day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                + " "
                + day.getDayOfMonth());
    band.close.setOnAction(_ -> grid.closeDay());
    grid.openDay(day, band);
  }

  private void open(LocalDate day) {
    on(() -> open(view, day));
  }

  private MonthCell cell(LocalDate day) {
    return visible(MonthCell.class).stream()
        .filter(cell -> cell.day().date().equals(day))
        .findFirst()
        .orElseThrow();
  }

  private Node number(LocalDate day) {
    MonthCell cell = cell(day);
    return HeadlessFx.call(() -> cell.lookup(".cell-number"));
  }

  private MonthBand shownBand() {
    return visible(MonthBand.class).getFirst();
  }

  private boolean isBandShown() {
    return !visible(MonthBand.class).isEmpty();
  }

  private GridCursor cursor() {
    return HeadlessFx.call(() -> view.selectionProperty().get());
  }

  private Node focused() {
    return HeadlessFx.call(scene::getFocusOwner);
  }

  private ScrollBar scrollBar() {
    return HeadlessFx.call(() ->
        view.getChildrenUnmodifiable().stream()
            .filter(ScrollBar.class::isInstance)
            .map(ScrollBar.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private List<Bounds> weeks() {
    List<MonthCell> cells = visible(MonthCell.class);
    return IntStream.range(0, 6).mapToObj(week -> bounds(cells.get(7 * week))).toList();
  }

  // --- Places ------------------------------------------------------------------

  /** The first, a middle and the last column; the first, a middle and the last week. */
  @ParameterizedTest
  @CsvSource({"0, 0", "2, 3", "5, 6", "1, 6", "4, 0"})
  void theBandIsUnderTheWeekOfItsDay(int week, int column) {
    show(model(ENTRIES, MARCH), 980, 800);
    List<Bounds> without = weeks();
    LocalDate day = LocalDate.of(2026, 2, 23).plusDays(7L * week + column);
    open(day);

    assertFalse(HeadlessFx.call(scrollBar()::isVisible));
    List<Bounds> weeks = weeks();
    Bounds at = bounds(shownBand());
    assertEquals(0, at.getMinX());
    assertEquals(980, at.getMaxX());
    assertEquals(weeks.get(week).getMaxY(), at.getMinY());
    assertTrue(at.getHeight() >= HeadlessFx.call(() -> band.prefHeight(-1)));
    for (int i = 0; i < 6; i++) {
      assertEquals(weeks.getFirst().getHeight(), weeks.get(i).getHeight(), 1);
      if (i > 0) {
        double before = weeks.get(i - 1).getMaxY();
        // The line at the end of the band is that of the week below.
        assertEquals(i == week + 1 ? at.getMaxY() - 1 : before, weeks.get(i).getMinY());
      }
    }
    assertEquals(800, Math.max(at.getMaxY(), weeks.getLast().getMaxY()));

    Bounds cell = bounds(cell(day));
    Bounds mark = bounds(HeadlessFx.call(() -> view.lookup(".month-band-mark")));
    assertEquals(cell.getCenterX(), mark.getCenterX(), 1);
    assertEquals(MonthBand.MARK, cell.getMaxY() - mark.getMinY());
    for (EntryChip chip : visible(EntryChip.class)) {
      assertFalse(bounds(chip).intersects(mark), "an entry under the mark");
    }
    assertEquals(
        List.of(day),
        visible(MonthCell.class).stream()
            .filter(one -> states(one).contains("opened"))
            .map(one -> one.day().date())
            .toList());

    on(view::closeDay);
    assertEquals(without, weeks());
    assertFalse(isBandShown());
  }

  @Test
  void theBandIsThereOnlyWithADayOfTheWeeksShown() {
    show(model(ENTRIES, MARCH), 980, 800);
    on(() -> view.openedDayProperty().set(Optional.of(MONDAY)));
    assertFalse(isBandShown());
    on(() -> view.bandProperty().set(new SampleBand("Monday")));
    assertTrue(isBandShown());

    on(() -> view.show(model(ENTRIES, YearMonth.of(2026, 7))));
    assertFalse(isBandShown());
    on(() -> view.show(model(ENTRIES, MARCH)));
    assertTrue(isBandShown());
    on(() -> view.bandProperty().set(null));
    assertFalse(isBandShown());
  }

  /** The band is higher than its part, and the weeks keep room for two lines. */
  @Test
  void theWeeksScrollIfTheyAndTheBandDoNotFit() {
    show(model(ENTRIES, MARCH), 900, 600);
    LocalDate last = LocalDate.of(2026, 4, 2);
    Region high =
        HeadlessFx.call(() -> {
          Region region = new Region();
          region.setPrefHeight(2000);
          return region;
        });
    on(() -> view.openDay(last, high));

    ScrollBar bar = scrollBar();
    assertTrue(HeadlessFx.call(bar::isVisible));
    double top =
        HeadlessFx.call(() -> view.lookup(".month-day-name").getBoundsInParent().getMaxY());
    double height = 600 - top;
    Bounds at = bounds(shownBand());
    assertEquals(Math.round(MonthGridSkin.BAND_SHARE * height), at.getHeight(), 1);
    assertEquals(bounds(bar).getMinX(), at.getMaxX());
    // The week and its band are in sight.
    assertTrue(bounds(cell(last)).getMinY() >= top);
    assertTrue(at.getMaxY() <= 600);
    assertTrue(weeks().getFirst().getHeight() >= 60, "two lines");

    // The first week comes with the keyboard.
    on(() -> view.goTo(LocalDate.of(2026, 3, 3)));
    type(KeyCode.UP);
    assertEquals(LocalDate.of(2026, 2, 24), cursor().day().orElseThrow());
    assertEquals(top, weeks().getFirst().getMinY(), 1);

    // What is cut is at no place of the view, and a place is of the day that is seen there.
    Bounds first = weeks().getFirst();
    assertEquals(
        Optional.of(LocalDate.of(2026, 2, 23)),
        HeadlessFx.call(() -> view.dayAt(first.getMinX() + 2, first.getMinY() + 2)));
    on(() -> bar.setValue(bar.getMax()));
    MonthCell second = cell(LocalDate.of(2026, 3, 10));
    Bounds seen = bounds(second);
    assertEquals(
        Optional.of(LocalDate.of(2026, 3, 10)),
        HeadlessFx.call(() -> view.dayAt(seen.getCenterX(), seen.getMaxY() - 2)));
    assertEquals(Optional.empty(), HeadlessFx.call(() -> view.dayAt(seen.getCenterX(), top - 2)));

    on(view::closeDay);
    assertFalse(HeadlessFx.call(bar::isVisible));
    assertEquals(top, weeks().getFirst().getMinY(), 1);
  }

  @Test
  void thePlacesAreThoseOfTheDaysAndTheBandIsOfNone() {
    show(model(ENTRIES, MARCH), 980, 800);
    open(MONDAY.plusDays(9));

    for (MonthCell cell : visible(MonthCell.class)) {
      Bounds at = bounds(cell);
      Optional<LocalDate> day = Optional.of(cell.day().date());
      assertEquals(day, HeadlessFx.call(() -> view.dayAt(at.getMinX(), at.getMinY() + 1)));
      assertEquals(day, HeadlessFx.call(() -> view.dayAt(at.getMaxX() - 1, at.getMaxY() - 1)));
    }
    Bounds at = bounds(shownBand());
    for (double y : new double[] {at.getMinY(), at.getCenterY(), at.getMaxY() - 2}) {
      assertEquals(Optional.empty(), HeadlessFx.call(() -> view.dayAt(at.getCenterX(), y)));
    }
  }

  // --- Pointer -------------------------------------------------------------------

  @Test
  void aClickOnADayOpensItAndAnotherOneClosesIt() {
    show(model(ENTRIES, MARCH), 980, 800);
    click(number(MONDAY));
    assertEquals(List.of("open " + MONDAY), told);
    assertEquals(MONDAY, cursor().day().orElseThrow());

    told.clear();
    click(number(MONDAY.plusDays(8)));
    assertEquals(List.of("open " + MONDAY.plusDays(8)), told);
    assertTrue(states(cell(MONDAY.plusDays(8))).contains("opened"));
    assertFalse(states(cell(MONDAY)).contains("opened"));

    told.clear();
    HeadlessFx.run(() -> new Robot().mouseMove(0, 0));
    click(number(MONDAY.plusDays(8)));
    assertEquals(List.of("close"), told);
    assertFalse(isBandShown());

    // An entry is selected, and its day stays closed.
    told.clear();
    click(visible(EntryChip.class).getFirst());
    assertEquals(List.of(), told);
  }

  @Test
  void whatIsClickedInTheBandIsOfTheBand() {
    show(model(ENTRIES, MARCH), 980, 800);
    on(() -> view.goTo(MONDAY.plusDays(1)));
    open(MONDAY);

    click(band.box);
    assertTrue(HeadlessFx.call(band.box::isSelected));
    assertEquals(band.box, focused());
    click(band);
    assertEquals(MONDAY.plusDays(1), cursor().day().orElseThrow());
    assertEquals(List.of(), told);

    click(band.close);
    assertFalse(isBandShown());
    assertEquals(view, focused());
    assertEquals(GridCursor.on(MONDAY), cursor());
  }

  /** The first click moves the band away from above the day, so that another is there. */
  @Test
  void aDoubleClickStaysWithItsFirstDay() {
    show(model(ENTRIES, MARCH), 980, 800);
    open(MONDAY);
    LocalDate below = MONDAY.plusDays(14);
    Node number = number(below);
    HeadlessFx.run(() -> {
      Bounds at = number.localToScreen(number.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      scene.getRoot().applyCss();
      scene.getRoot().layout();
      robot.mouseClick(MouseButton.PRIMARY);
    });
    HeadlessFx.awaitLayout(scene);

    assertEquals(List.of("open " + below, "create"), told);
    assertEquals(below, cursor().day().orElseThrow());
    assertFalse(HeadlessFx.call(band.box::isSelected));
  }

  // --- Keyboard --------------------------------------------------------------------

  @Test
  void theKeyboardGoesIntoTheBandAndComesBack() {
    show(model(ENTRIES, MARCH), 980, 800);
    on(() -> view.goTo(MONDAY));
    type(KeyCode.ENTER);
    assertEquals(List.of("open " + MONDAY), told);
    assertEquals(view, focused());

    type(KeyCode.TAB);
    assertEquals(band.box, focused());
    // The arrows and the space are of the band.
    type(KeyCode.SPACE);
    assertTrue(HeadlessFx.call(band.box::isSelected));
    assertEquals(GridCursor.on(MONDAY), cursor());
    type(KeyCode.ESCAPE);
    assertEquals(view, focused());
    assertTrue(HeadlessFx.call(view::isFocusVisible), "the ring");
    assertTrue(isBandShown());

    // Enter goes to the entries of the open day, as without a band.
    type(KeyCode.ENTER);
    assertTrue(cursor().item().isPresent());
    type(KeyCode.ESCAPE);
    assertEquals(GridCursor.on(MONDAY), cursor());
    assertTrue(isBandShown());

    // The arrows go over the band.
    type(KeyCode.DOWN);
    assertEquals(MONDAY.plusWeeks(1), cursor().day().orElseThrow());
    type(KeyCode.TAB, KeyCode.ESCAPE);
    assertEquals(GridCursor.on(MONDAY), cursor());

    type(KeyCode.ESCAPE);
    assertEquals(List.of("open " + MONDAY, "close"), told);
    assertFalse(isBandShown());
    type(KeyCode.ESCAPE);
    assertEquals(2, told.size());
  }

  @ParameterizedTest
  @EnumSource
  void aScreenReaderIsToldTheDayOfTheBand(Language language) {
    show(
        () -> {
          MonthGridView grid = new MonthGridView(Messages.load(language));
          grid.show(model(ENTRIES, MARCH));
          return grid;
        },
        980,
        800);
    String closed = HeadlessFx.call(cell(MONDAY)::getAccessibleText);
    open(MONDAY);

    boolean english = language == Language.ENGLISH;
    assertEquals(
        english
            ? "Monday 2 March 2026, open under its week"
            : "lundi 2 mars 2026, ouvert sous sa semaine",
        HeadlessFx.call(shownBand()::getAccessibleText).replaceFirst("^L", "l"));
    assertEquals(
        closed + (english ? ", open" : ", ouvert"),
        HeadlessFx.call(cell(MONDAY)::getAccessibleText));
    on(view::closeDay);
    assertEquals(closed, HeadlessFx.call(cell(MONDAY)::getAccessibleText));
  }

  // --- For the eye -------------------------------------------------------------------

  @Test
  void snapshots() {
    show(SampleMonth.demo(YearMonth.of(2026, 9), Language.ENGLISH), 1000, 700);
    open(SampleGrid.DEMO_TODAY);
    Snapshots.save("month-band-today", scene);
    LocalDate day = LocalDate.of(2026, 9, 17);
    open(day);
    Snapshots.save("month-band-middle", scene);
    on(() -> view.goTo(day));
    type(KeyCode.TAB, KeyCode.ESCAPE);
    Snapshots.save("month-band-focus", scene);

    show(model(SampleMonth.entries(230, LocalDate.of(2026, 2, 23)), MARCH), 1000, 500);
    open(LocalDate.of(2026, 3, 22));
    Snapshots.save("month-band-scrolled", scene);
  }
}
