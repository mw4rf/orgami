package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.Preferences;

@ExtendWith(HeadlessFx.class)
class YearViewTest extends ShownView<YearView> {
  private static final Year YEAR = Year.of(2026);
  private static final LocalDate TODAY = SampleGrid.DEMO_TODAY;

  private final List<LocalDate> opened = new ArrayList<>();
  private final List<LocalDate> asked = new ArrayList<>();

  // --- Help ------------------------------------------------------------------

  private void show(YearModel model) {
    show(model, Language.ENGLISH, 980, 700);
  }

  private void show(YearModel model, Language language, double width, double height) {
    show(
        () -> {
          YearView year = new YearView(Messages.load(language));
          year.setOnDay(opened::add);
          year.setOnOtherYear(asked::add);
          year.show(model);
          return year;
        },
        width,
        height);
  }

  private static YearModel model(String text, Year year) {
    return YearRequestTest.model(text, year, DayOfWeek.MONDAY, TODAY);
  }

  private static YearModel empty(Year year) {
    return model("* Nothing\n", year);
  }

  private static LocalDate date(int month, int day) {
    return YEAR.atMonth(month).atDay(day);
  }

  private YearDay node(LocalDate day) {
    return visible(YearDay.class).stream()
        .filter(node -> node.date().equals(day))
        .findFirst()
        .orElseThrow();
  }

  private LocalDate day() {
    return HeadlessFx.call(() -> view.dayProperty().get().orElseThrow());
  }

  private ScrollBar bar() {
    return (ScrollBar) view.lookup(".scroll-bar");
  }

  // --- Months ----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"2026, MONDAY", "2026, SUNDAY", "2028, MONDAY"})
  void everyDayOfTheYearIsUnderItsName(int number, DayOfWeek weekStart) {
    Year year = Year.of(number);
    show(YearRequestTest.model("* Nothing\n", year, weekStart, TODAY));
    List<YearDay> days = visible(YearDay.class);

    assertEquals(
        IntStream.rangeClosed(1, year.length()).mapToObj(year::atDay).toList(),
        days.stream().map(YearDay::date).toList());
    for (YearDay day : days) {
      Bounds at = bounds(day);
      YearDay first = days.get(day.date().withDayOfMonth(1).getDayOfYear() - 1);
      int before = Math.floorMod(first.date().getDayOfWeek().getValue() - weekStart.getValue(), 7);
      int place = before + day.date().getDayOfMonth() - 1;
      double left = bounds(first).getMinX() - before * at.getWidth();
      assertEquals(left + place % 7 * at.getWidth(), at.getMinX());
      assertEquals(bounds(first).getMinY() + place / 7 * at.getHeight(), at.getMinY());
    }
    List<String> names =
        HeadlessFx.call(() ->
            view.lookupAll(".year-day-name").stream()
                .map(node -> ((Label) node).getText())
                .toList());
    assertEquals(84, names.size());
    assertEquals(weekStart == DayOfWeek.MONDAY ? "M" : "S", names.getFirst());
  }

  @Test
  void noTwoDaysAreInTheSamePlace() {
    for (double[] size : new double[][] {{980, 700}, {420, 600}, {300, 250}, {1000, 200}}) {
      show(empty(YEAR), Language.ENGLISH, size[0], size[1]);
      List<Bounds> places = visible(YearDay.class).stream().map(this::bounds).toList();
      for (int i = 0; i < places.size(); i++) {
        Bounds a = places.get(i);
        assertTrue(a.getMinX() >= 0 && a.getMaxX() <= size[0]);
        assertTrue(a.getWidth() >= 14 && a.getHeight() >= 14, a.getWidth() + "x" + a.getHeight());
        for (Bounds b : places.subList(i + 1, places.size())) {
          assertFalse(
              a.getMinX() < b.getMaxX()
                  && b.getMinX() < a.getMaxX()
                  && a.getMinY() < b.getMaxY()
                  && b.getMinY() < a.getMaxY());
        }
      }
    }
  }

  @Test
  void aYearWithoutAModelIsEmpty() {
    show(YearModel.EMPTY);
    type(KeyCode.DOWN, KeyCode.PAGE_DOWN, KeyCode.ENTER);

    assertEquals(List.of(), visible(YearDay.class));
    assertEquals(List.of(), asked);
    assertEquals(List.of(), opened);
  }

  // --- Density ---------------------------------------------------------------

  private static String entries(int count, LocalDate day) {
    return ("* a\n" + stamp(day, "") + "\n").repeat(count);
  }

  @Test
  void aBusyDayHasAStrongerColourAndSaysHowMany() {
    show(
        model(
            entries(1, date(5, 4))
                + entries(3, date(5, 5))
                + entries(5, date(5, 6))
                + entries(9, date(5, 7)),
            YEAR));
    int[] counts = {0, 1, 3, 5, 9};
    double before = 0;
    for (int i = 0; i < counts.length; i++) {
      YearDay day = node(date(5, 3 + i));
      Node background = day.getChildrenUnmodifiable().getFirst();
      assertEquals(i > 0, background.isVisible());
      if (i > 0) {
        assertTrue(states(day).contains("density-" + i));
        assertTrue(background.getOpacity() > before);
        before = background.getOpacity();
      }
      String name = day.getAccessibleText();
      assertTrue(
          name.endsWith(i == 0 ? ", no entries" : i == 1 ? ", 1 entry" : counts[i] + " entries"));
    }

    on(() -> view.show(empty(YEAR)));
    assertFalse(node(date(5, 7)).getChildrenUnmodifiable().getFirst().isVisible());
    assertFalse(states(node(date(5, 7))).contains("density-4"));
  }

  @ParameterizedTest
  @EnumSource
  void aHolidayIsToldAndCounts(Language language) {
    Preferences preferences =
        SampleMonth.preferences(
            "[[agenda.holiday]]\nname = \"Midsummer\"\ndate = \"06-24\"\n"
                + "[[agenda.holiday]]\nname = \"Second Thursday\"\n"
                + "float = { month = 6, weekday = \"thursday\", rank = 2 }\n");
    YearModel model =
        YearRequestTest.model(
            SampleAgenda.outline(preferences, "* a\n<%%(diary-float t 4 2)>\n"),
            preferences,
            YEAR,
            TODAY,
            Filter.NONE);
    show(model, language, 980, 700);

    boolean french = language == Language.FRENCH;
    assertEquals(
        french
            ? "Mercredi 24 juin 2026, jour férié\u00a0: Midsummer, aucune entrée"
            : "Wednesday 24 June 2026, holiday: Midsummer, no entries",
        node(date(6, 24)).getAccessibleText());
    assertTrue(states(node(date(6, 24))).contains("density-1"));
    assertEquals(
        french
            ? "Jeudi 11 juin 2026, jour férié\u00a0: Second Thursday, 1 entrée"
            : "Thursday 11 June 2026, holiday: Second Thursday, 1 entry",
        node(date(6, 11)).getAccessibleText());
    assertTrue(states(node(date(6, 11))).contains("density-2"));
    assertTrue(states(node(date(7, 9))).contains("density-1"));
    // In the light and in the dark theme.
    Snapshots.save(
        "year-holidays-" + language.name().toLowerCase(Locale.ROOT),
        HeadlessFx.call(view::getScene));
  }

  @Test
  void theTooltipSaysTheDayAndTheNumber() {
    show(model(entries(3, date(5, 5)), YEAR));
    YearDay day = node(date(5, 5));

    HeadlessFx.run(() -> {
      Bounds at = day.localToScreen(day.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getMinX() - 200, at.getCenterY());
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseMove(at.getCenterX() + 1, at.getCenterY());
    });
    HeadlessFx.waitUntil(
        "tooltip", () -> Window.getWindows().stream().anyMatch(Tooltip.class::isInstance));

    assertEquals(
        "Tuesday 5 May 2026, 3 entries",
        HeadlessFx.call(() ->
            Window.getWindows().stream()
                .filter(Tooltip.class::isInstance)
                .map(window -> ((Tooltip) window).getText())
                .findFirst()
                .orElseThrow()));
  }

  @Test
  void todayIsMarkedInItsYearOnly() {
    show(empty(YEAR));
    assertEquals(
        List.of(TODAY),
        visible(YearDay.class).stream()
            .filter(day -> states(day).contains("today"))
            .map(YearDay::date)
            .toList());

    on(() -> view.show(empty(YEAR.plusYears(1))));
    assertTrue(visible(YearDay.class).stream().noneMatch(day -> states(day).contains("today")));
  }

  // --- Going through the days --------------------------------------------------

  @Test
  void theArrowsGoByDayAndByWeek() {
    show(empty(YEAR));

    type(KeyCode.DOWN);
    assertEquals(TODAY, day());
    type(KeyCode.DOWN);
    assertEquals(TODAY.plusDays(7), day());
    type(KeyCode.RIGHT, KeyCode.UP, KeyCode.LEFT);
    assertEquals(TODAY, day());
    // A Wednesday.
    type(KeyCode.HOME);
    assertEquals(TODAY.minusDays(2), day());
    type(KeyCode.END);
    assertEquals(TODAY.plusDays(4), day());
    HeadlessFx.typeShortcut(KeyCode.HOME);
    assertEquals(date(1, 1), day());
    // The Monday of that week is in the other year.
    type(KeyCode.HOME);
    assertEquals(date(1, 1), day());
    HeadlessFx.typeShortcut(KeyCode.END);
    assertEquals(date(12, 31), day());
    assertEquals(List.of(), asked);
    assertEquals(List.of(), opened);
  }

  @Test
  void theKeysAskForTheOtherYears() {
    show(empty(YEAR));
    HeadlessFx.typeShortcut(KeyCode.END);

    type(KeyCode.RIGHT);
    assertEquals(List.of(LocalDate.of(2027, 1, 1)), asked);
    assertEquals(date(12, 31), day());
    on(() -> view.show(empty(Year.of(2027))));
    assertEquals(LocalDate.of(2027, 1, 1), day());

    type(KeyCode.PAGE_UP, KeyCode.PAGE_UP);
    assertEquals(LocalDate.of(2025, 1, 1), asked.getLast());
    // An answer that is late changes nothing.
    on(() -> view.show(empty(YEAR)));
    on(() -> view.show(empty(Year.of(2025))));
    assertEquals(LocalDate.of(2025, 1, 1), day());
  }

  @Test
  void aClickAndEnterOpenTheDay() {
    show(empty(YEAR));
    type(KeyCode.ENTER);
    assertEquals(List.of(), opened);

    click(node(date(3, 9)));
    assertEquals(List.of(date(3, 9)), opened);
    assertEquals(date(3, 9), day());
    type(KeyCode.RIGHT);
    assertEquals(1, opened.size());
    type(KeyCode.ENTER);
    assertEquals(date(3, 10), opened.getLast());

    HeadlessFx.run(() -> {
      Node day = view.lookup(".year-day");
      Bounds at = day.localToScreen(day.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(at.getCenterX(), at.getCenterY());
      robot.mouseClick(MouseButton.PRIMARY);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    assertEquals(3, opened.size());

    // The names of the months belong to no day.
    click(HeadlessFx.call(() -> view.lookup(".year-month-title")));
    assertEquals(3, opened.size());
  }

  @Test
  void aSmallWindowScrollsToTheDayOfTheCursor() {
    show(empty(YEAR), Language.ENGLISH, 300, 250);
    assertTrue(HeadlessFx.call(() -> bar().isVisible()));

    HeadlessFx.typeShortcut(KeyCode.END);
    HeadlessFx.awaitLayout(scene);
    Bounds last = bounds(node(date(12, 31)));
    assertTrue(last.getMinY() >= 0 && last.getMaxY() <= 250, "in sight");
    HeadlessFx.typeShortcut(KeyCode.HOME);
    HeadlessFx.awaitLayout(scene);
    assertTrue(bounds(node(date(1, 1))).getMinY() >= 0);

    show(empty(YEAR), Language.ENGLISH, 420, 600);
    assertFalse(HeadlessFx.call(() -> bar().isVisible()));
  }

  // --- Screen readers ----------------------------------------------------------

  @Test
  void aScreenReaderFindsTheDays() {
    show(model(entries(2, date(5, 5)), YEAR));
    HeadlessFx.run(() -> {
      assertEquals(AccessibleRole.LIST_VIEW, view.getAccessibleRole());
      assertEquals("Calendar, 2026", view.getAccessibleText());
      assertFalse(view.getAccessibleHelp().isEmpty());
      assertEquals(365, view.queryAccessibleAttribute(AccessibleAttribute.ITEM_COUNT));
      for (int i = 0; i < 365; i++) {
        YearDay day = item(i);
        assertEquals(YEAR.atDay(i + 1), day.date());
        assertEquals(i, day.queryAccessibleAttribute(AccessibleAttribute.INDEX));
      }
      assertNull(item(365));
      YearDay busy = item(date(5, 5).getDayOfYear() - 1);
      assertEquals(AccessibleRole.LIST_ITEM, busy.getAccessibleRole());
      assertEquals("day", busy.getAccessibleRoleDescription());
      assertEquals("Tuesday 5 May 2026, 2 entries", busy.getAccessibleText());
      assertNull(view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM));
    });

    on(() -> view.goTo(date(5, 5)));

    HeadlessFx.run(() -> {
      YearDay focus = (YearDay) view.queryAccessibleAttribute(AccessibleAttribute.FOCUS_ITEM);
      assertEquals(date(5, 5), focus.date());
      assertEquals(true, focus.queryAccessibleAttribute(AccessibleAttribute.SELECTED));
      assertEquals(
          List.of(focus), view.queryAccessibleAttribute(AccessibleAttribute.SELECTED_ITEMS));
    });
  }

  private YearDay item(int index) {
    return (YearDay) view.queryAccessibleAttribute(AccessibleAttribute.ITEM_AT_INDEX, index);
  }

  // --- Durations -----------------------------------------------------------------

  /** Durations are printed for the report; a busy machine must not fail the test. */
  @Test
  void theNodesOfAYearNeverChange() {
    YearModel demo = YearRequestTest.demo(YEAR);
    YearModel before = YearRequestTest.demo(YEAR.minusYears(1));
    show(demo);
    long nodes = nodes();
    PulseRecorder.Work years =
        PulseRecorder.record(scene, 60, 300, pulse -> view.show(pulse % 2 == 0 ? before : demo));
    on(() -> view.show(demo));
    PulseRecorder.Work days =
        PulseRecorder.record(
            scene, 60, 300, pulse -> view.goTo(YEAR.atDay(1 + (pulse * 31) % 365)));
    PulseRecorder.Work sizes =
        PulseRecorder.record(scene, 60, 300, pulse -> view.setMaxHeight(200 + (pulse * 7) % 500));

    System.out.println("YearView: demo, another year per pulse: " + years);
    System.out.println("YearView: demo, another day per pulse: " + days);
    System.out.println("YearView: demo, another height per pulse: " + sizes);
    System.out.println("YearView: " + nodes + " nodes");
    assertEquals(nodes, nodes());
  }

  // --- Images for the review -------------------------------------------------------

  @Test
  void snapshots() {
    for (Language language : Language.values()) {
      String name = "year-" + language.name().toLowerCase(Locale.ROOT);
      show(YearRequestTest.demo(YEAR), language, 980, 700);
      Snapshots.save(name, scene);
      show(YearRequestTest.demo(YEAR), language, 420, 600);
      Snapshots.save(name + "-narrow", scene);
    }
    show(empty(YEAR), Language.ENGLISH, 300, 250);
    Snapshots.save("year-scrolled", scene);

    StringBuilder text = new StringBuilder(SampleMonth.REPEATERS);
    for (int i = 0; i < 700; i++) {
      text.append(entries(1, YEAR.atDay(1 + (i * i) % 365)));
    }
    show(model(text.toString(), YEAR));
    on(() -> view.goTo(date(6, 17)));
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      field.setManaged(false);
      ((StackPane) scene.getRoot()).getChildren().addFirst(field);
      field.requestFocus();
    });
    type(KeyCode.TAB);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    Snapshots.save("year-busy-focus", scene);
  }
}
