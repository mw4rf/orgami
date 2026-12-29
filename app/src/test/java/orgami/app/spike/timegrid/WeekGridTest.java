package orgami.app.spike.timegrid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import javafx.application.ColorScheme;
import javafx.scene.Scene;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.spike.timegrid.layout.Box;
import orgami.app.spike.timegrid.layout.SampleWeek;
import orgami.app.spike.timegrid.layout.TimedEntry;
import orgami.app.testing.HeadlessFx;

/** The prototype behaves in the same way with every renderer. */
@ExtendWith(HeadlessFx.class)
class WeekGridTest {
  private static final List<TimedEntry> SAMPLE = SampleWeek.entries(500, WeekGrid.DAYS);

  /** An entry of two hours on day 2 at 10:00, over a day where another one overlaps it. */
  private static final TimedEntry TARGET = new TimedEntry(1, "Entry 1", 0, 2, 600, 720);

  private static final List<TimedEntry> SMALL =
      List.of(
          TARGET,
          new TimedEntry(2, "Entry 2", 1, 2, 660, 780),
          new TimedEntry(3, "Entry 3", 2, 3, 0, 30),
          new TimedEntry(4, "Entry 4", 3, 5, 1410, 1440));

  private WeekGrid grid;
  private Scene scene;

  @ParameterizedTest
  @EnumSource
  void showsTheEntriesOfTheVisibleHours(Approach approach) {
    show(approach, SAMPLE);

    for (double top : new double[] {2, 482, 10_000}) {
      scrollTo(top);

      double first = HeadlessFx.call(() -> grid.state().top);
      double last = HeadlessFx.call(() -> grid.state().bottom());
      assertEquals(Math.min(top, 1440 - (last - first)), first, 0.01);
      // One minute is one pixel; an entry is displayed over 15 minutes at least.
      long expected =
          SAMPLE.stream()
              .filter(entry -> Math.min(entry.start(), 1425) < last)
              .filter(
                  entry -> Math.max(entry.end(), Math.min(entry.start(), 1425) + 15) > first + 1)
              .count();
      assertTrue(expected > 150 && expected < 450, "" + expected);
      assertEquals(expected, HeadlessFx.call(() -> (long) grid.renderer().shownEntries()));
    }
  }

  @ParameterizedTest
  @EnumSource
  void scrollingChangesTheVisibleHours(Approach approach) {
    show(approach, SMALL);
    assertTrue(isInView(3));
    assertFalse(isInView(4));

    scrollTo(1440);

    assertFalse(isInView(3));
    assertTrue(isInView(4));
  }

  @ParameterizedTest
  @EnumSource
  void draggingMovesAnEntryByWholeSteps(Approach approach) {
    show(approach, SMALL);
    scrollTo(400);
    Box before = shownBox(1);

    // 50 minutes and one day; the grid snaps to 45.
    double dayWidth = HeadlessFx.call(() -> grid.state().geometry.dayWidth());
    SyntheticMouse mouse = press(before, 0.5);
    dragBy(mouse, before, 0.5, dayWidth, 50);
    Box during = shownBox(1);
    TimedEntry modelDuring = entry(1);
    release(mouse, before, 0.5, dayWidth, 50);

    assertEquals(before.x() + dayWidth, during.x(), 0.01);
    assertEquals(before.y() + 45, during.y(), 0.01);
    assertEquals(TARGET, modelDuring, "the entry changes on release only");
    assertEquals(TARGET.at(3, 645, 765), entry(1));
    // Alone in its new day, and so is the one left behind.
    assertEquals(before.y() + 45, shownBox(1).y(), 0.01);
    assertTrue(shownBox(1).width() > 1.9 * before.width());
    assertTrue(shownBox(2).width() > 1.9 * before.width());
  }

  @ParameterizedTest
  @EnumSource
  void draggingTheBottomEdgeChangesTheEnd(Approach approach) {
    show(approach, SMALL);
    scrollTo(400);
    Box before = shownBox(1);
    double edge = (before.height() - 2) / before.height();

    SyntheticMouse mouse = press(before, edge);
    dragBy(mouse, before, edge, 0, -34);
    Box during = shownBox(1);
    release(mouse, before, edge, 0, -34);

    assertEquals(before.height() - 30, during.height(), 0.01);
    assertEquals(TARGET.at(2, 600, 690), entry(1));
  }

  @ParameterizedTest
  @EnumSource
  void aPressBesideTheEntriesMovesNothing(Approach approach) {
    show(approach, SMALL);
    scrollTo(400);
    Box free = new Box(shownBox(1).x(), 450, 100, 60);

    SyntheticMouse mouse = press(free, 0.5);
    dragBy(mouse, free, 0.5, 0, 60);
    release(mouse, free, 0.5, 0, 60);

    SMALL.forEach(entry -> assertEquals(entry, entry(entry.id())));
  }

  @ParameterizedTest
  @EnumSource
  void aDraggedEntryFollowsWhileTheGridScrolls(Approach approach) {
    show(approach, SMALL);
    scrollTo(0);
    Box before = shownBox(3);

    SyntheticMouse mouse = press(before, 0.5);
    dragBy(mouse, before, 0.5, 0, 60);
    scrollTo(1440);
    dragBy(mouse, before, 0.5, 0, 1200);
    release(mouse, before, 0.5, 0, 1200);

    assertEquals(SMALL.get(2).at(3, 1200, 1230), entry(3));
    assertTrue(isInView(3));
  }

  @ParameterizedTest
  @EnumSource
  void drawsEntriesAndLinesInTheColoursOfTheStylesheets(Approach approach) {
    show(approach, SMALL);
    scrollTo(400);
    Box box = shownBox(1);

    selectScheme(ColorScheme.LIGHT);
    assertColor("#3f6fb5", box.x() + box.width() - 3, box.y() + 60);
    // On the line of 10:00 in the first day.
    double lineX = HeadlessFx.call(() -> grid.state().geometry.xOf(0)) + 50;
    assertColor("#ececee", lineX, 600);
    assertColor("#ffffff", lineX, 620);

    selectScheme(ColorScheme.DARK);
    assertColor("#3a3a3d", lineX, 600);
    assertColor("#1e1e20", lineX, 620);
  }

  /** See time-grid.css: a radius of 4 or less, but not 0, is drawn many times slower. */
  @ParameterizedTest
  @ValueSource(ints = {500, 2000})
  void chipsAvoidTheSlowBackgroundOfJavafx(int count) {
    show(Approach.RECYCLED, SampleWeek.entries(count, WeekGrid.DAYS));

    List<Double> radii =
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".entry-chip").stream()
                .map(Region.class::cast)
                .flatMap(chip ->
                    chip.getBackground().getFills().stream()
                        .map(fill -> effectiveRadius(chip, fill)))
                .toList());

    assertTrue(radii.size() > 500, "" + radii.size());
    assertEquals(List.of(), radii.stream().filter(radius -> radius > 0 && radius <= 4).toList());
    // With 2,000 entries every chip is narrow, so only the smaller week has round corners.
    assertEquals(count == 500, radii.stream().anyMatch(radius -> radius > 4));
  }

  /** With its image cache, the scroll pane draws every entry again at each step of a drag. */
  @Test
  void theViewportIsNotCached() {
    show(Approach.NODES, SMALL);

    assertFalse(HeadlessFx.call(() -> grid.lookup(".viewport").isCache()));
  }

  /** JavaFX reduces a radius to half of the smallest side. */
  private static double effectiveRadius(Region chip, BackgroundFill fill) {
    double side =
        Math.min(
            chip.getWidth() - fill.getInsets().getLeft() - fill.getInsets().getRight(),
            chip.getHeight() - fill.getInsets().getTop() - fill.getInsets().getBottom());
    return Math.min(fill.getRadii().getTopLeftHorizontalRadius(), side / 2);
  }

  /**
   * Runs the steps used by the measurement, without measuring. The number of pulses decides when a
   * scenario ends, not the time they take; the limits only end a test that hangs.
   */
  @ParameterizedTest
  @EnumSource
  void scriptedScenariosRun(Approach approach) throws Exception {
    show(approach, SAMPLE);

    for (Scenario scenario : Scenario.values()) {
      FrameRecorder.Samples samples =
          HeadlessFx.call(
                  () -> {
                    IntConsumer steps = scenario.steps(grid);
                    return FrameRecorder.record(grid, steps, 2, 20, Duration.ofHours(1));
                  })
              .get(60, TimeUnit.SECONDS);

      assertEquals(20, samples.intervals().length);
      assertEquals(20, samples.work().length);
      assertEquals(scenario != Scenario.IDLE, samples.renders() > 0, scenario.label());
    }
  }

  private void show(Approach approach, List<TimedEntry> entries) {
    Stage stage =
        HeadlessFx.call(() -> {
          grid = new WeekGrid(approach, entries, WeekGrid.Look.DEFAULT);
          scene = new Scene(grid);
          scene.getStylesheets().setAll(TimeGridSpike.stylesheet(ColorScheme.LIGHT));
          Stage window = new Stage();
          window.setScene(scene);
          return window;
        });
    HeadlessFx.show(stage, 980, 700);
    settle();
  }

  /** The size of the viewport is known after one pulse and drawn by the next. */
  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  private void scrollTo(double top) {
    HeadlessFx.run(() -> grid.scrollTo(top));
    settle();
  }

  private void selectScheme(ColorScheme scheme) {
    HeadlessFx.run(() -> scene.getStylesheets().setAll(TimeGridSpike.stylesheet(scheme)));
    settle();
  }

  private boolean isInView(int id) {
    return HeadlessFx.call(() ->
        grid.renderer()
            .shownBox(id)
            .filter(box -> box.y() < grid.state().bottom() && box.bottom() > grid.state().top)
            .isPresent());
  }

  private Box shownBox(int id) {
    return HeadlessFx.call(() -> grid.renderer().shownBox(id).orElseThrow());
  }

  private TimedEntry entry(int id) {
    return HeadlessFx.call(() -> grid.state().model.slot(id).entry());
  }

  /** Presses in the middle of a box, at a fraction of its height. */
  private SyntheticMouse press(Box box, double grip) {
    return HeadlessFx.call(() -> {
      SyntheticMouse mouse = new SyntheticMouse(grid);
      mouse.press(box.x() + box.width() / 2, box.y() + box.height() * grip);
      return mouse;
    });
  }

  private void dragBy(SyntheticMouse mouse, Box from, double grip, double dx, double dy) {
    for (double part : new double[] {0.5, 1}) {
      HeadlessFx.run(() ->
          mouse.drag(
              from.x() + from.width() / 2 + part * dx,
              from.y() + from.height() * grip + part * dy));
      settle();
    }
  }

  private void release(SyntheticMouse mouse, Box from, double grip, double dx, double dy) {
    HeadlessFx.run(() ->
        mouse.release(from.x() + from.width() / 2 + dx, from.y() + from.height() * grip + dy));
    settle();
  }

  /** Reads one pixel of the scene, at a position of the grid. */
  private void assertColor(String expected, double x, double y) {
    Color actual =
        HeadlessFx.call(() -> {
          var point = grid.content().localToScene(x, y);
          return scene
              .snapshot(null)
              .getPixelReader()
              .getColor((int) point.getX(), (int) point.getY());
        });
    Color wanted = Color.web(expected);
    double distance =
        Math.max(
            Math.abs(actual.getRed() - wanted.getRed()),
            Math.max(
                Math.abs(actual.getGreen() - wanted.getGreen()),
                Math.abs(actual.getBlue() - wanted.getBlue())));
    assertTrue(
        distance < 0.02, () -> "expected " + expected + " at " + x + ", " + y + ": " + actual);
  }
}
