package orgami.app.spike.timegrid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.stage.Screen;
import javafx.stage.Stage;
import orgami.app.spike.timegrid.FrameRecorder.Samples;
import orgami.app.spike.timegrid.layout.SampleWeek;
import orgami.app.spike.timegrid.layout.TimedEntry;

/** Runs every scenario on every renderer in one window and prints the results. */
final class Measurement {
  private static final int WARM_UP = 60;

  private record Subject(int entries, Approach approach) {}

  private record Opened(WeekGrid grid, double buildMillis) {}

  private static final class Results {
    final Map<Scenario, List<Samples>> samples = new LinkedHashMap<>();
    final List<Double> buildMillis = new ArrayList<>();
    final List<Double> heapMegabytes = new ArrayList<>();
    int nodes;
    int shown;
  }

  private final SpikeOptions options;
  private final Map<Subject, Results> results = new LinkedHashMap<>();
  private Stage stage;

  Measurement(SpikeOptions options) {
    this.options = options;
  }

  /** Runs on a thread of its own, after the start of the toolkit. */
  void run() {
    List<Subject> subjects =
        options.entries().stream()
            .flatMap(count -> options.approaches().stream().map(a -> new Subject(count, a)))
            .toList();
    subjects.forEach(subject -> results.put(subject, new Results()));
    onFxThread(() -> {
      stage = new Stage();
      stage.setTitle("orgami time grid prototype");
      stage.setScene(TimeGridSpike.scene(new Region(), options));
      stage.setX(0);
      stage.setY(0);
      stage.show();
      return null;
    });
    printConditions();

    for (int round = 0; round < options.rounds(); round++) {
      List<Subject> order = new ArrayList<>(subjects);
      Collections.rotate(order, -round);
      for (Subject subject : order) {
        System.err.printf(
            "round %d: %s, %d entries%n", round + 1, subject.approach().label(), subject.entries());
        measure(subject, results.get(subject));
      }
    }
    printFrames("Interval between pulses (ms)", Samples::intervals, true);
    printFrames("Work on the JavaFX Application Thread per pulse (ms)", Samples::work, false);
    printScenes();
  }

  private void measure(Subject subject, Results result) {
    List<TimedEntry> entries = SampleWeek.entries(subject.entries(), WeekGrid.DAYS);
    onFxThread(() -> {
      stage.setScene(TimeGridSpike.scene(new Region(), options));
      return null;
    });
    double heapBefore = usedHeap();
    Opened opened = open(subject.approach(), entries);
    result.buildMillis.add(opened.buildMillis());
    result.heapMegabytes.add(usedHeap() - heapBefore);
    WeekGrid grid = opened.grid();
    onFxThread(() -> {
      result.nodes = countNodes(grid);
      result.shown = grid.renderer().shownEntries();
      return null;
    });
    for (Scenario scenario : Scenario.values()) {
      Samples samples =
          await(
              callFx(() ->
                  FrameRecorder.record(
                      grid, scenario.steps(grid), WARM_UP, options.seconds() * 60)));
      result.samples.computeIfAbsent(scenario, key -> new ArrayList<>()).add(samples);
    }
  }

  /** Shows a new grid; the time runs until the layout pass that has placed its entries. */
  private Opened open(Approach approach, List<TimedEntry> entries) {
    CompletableFuture<Opened> opened = new CompletableFuture<>();
    onFxThread(() -> {
      long start = System.nanoTime();
      WeekGrid grid = new WeekGrid(approach, entries, options.look());
      Scene scene = TimeGridSpike.scene(grid, options);
      scene.addPostLayoutPulseListener(
          new Runnable() {
            @Override
            public void run() {
              if (grid.renderCount() > 0) {
                scene.removePostLayoutPulseListener(this);
                opened.complete(new Opened(grid, (System.nanoTime() - start) / 1e6));
              }
            }
          });
      stage.setScene(scene);
      return null;
    });
    return await(opened);
  }

  private static int countNodes(Node node) {
    int count = 1;
    if (node instanceof Parent parent) {
      for (Node child : parent.getChildrenUnmodifiable()) {
        count += countNodes(child);
      }
    }
    return count;
  }

  private static double usedHeap() {
    System.gc();
    Runtime runtime = Runtime.getRuntime();
    return (runtime.totalMemory() - runtime.freeMemory()) / 1e6;
  }

  private void printConditions() {
    onFxThread(() -> {
      Screen screen = Screen.getPrimary();
      System.out.printf(
          Locale.ROOT,
          "Conditions: %s, %s; JavaFX %s, Java %s, %s %s; screen %.0fx%.0f, window scale %.2f;"
              + " grid %dx%d, corner radius %s, viewport cache %s; %d round(s) of %d s per scenario%n",
          options.headless() ? "HEADLESS, SOFTWARE PIPELINE" : "window",
          options.uncapped() ? "UNCAPPED" : "60 Hz pulses",
          System.getProperty("javafx.runtime.version"),
          Runtime.version(),
          System.getProperty("os.name"),
          System.getProperty("os.arch"),
          screen.getBounds().getWidth(),
          screen.getBounds().getHeight(),
          stage.getOutputScaleY(),
          options.width(),
          options.height(),
          options.look().radius(),
          options.look().viewportCache() ? "on" : "off",
          options.rounds(),
          options.seconds());
      return null;
    });
    System.out.println(
        "Valid for the frame budget only in a window on a display that is on, not covered by"
            + " another window.");
  }

  private void printFrames(String title, Function<Samples, double[]> series, boolean counts) {
    System.out.printf("%n%s%n", title);
    System.out.printf(
        "%-9s %7s %-8s %7s %7s | %7s %7s %7s %7s%s%n",
        "renderer",
        "entries",
        "scenario",
        "frames",
        "renders",
        "median",
        "p95",
        "p99",
        "max",
        counts ? " | %7s %7s %7s".formatted(">16.7", ">25", ">33") : "");
    results.forEach((subject, result) ->
        result.samples.forEach((scenario, rounds) -> {
          double[] values = rounds.stream().map(series).flatMapToDouble(Arrays::stream).toArray();
          FrameStats stats = FrameStats.of(values);
          System.out.printf(
              Locale.ROOT,
              "%-9s %7d %-8s %7d %7d | %7.2f %7.2f %7.2f %7.2f%s%n",
              subject.approach().label(),
              subject.entries(),
              scenario.label(),
              values.length,
              rounds.stream().mapToInt(Samples::renders).sum(),
              stats.median(),
              stats.p95(),
              stats.p99(),
              stats.max(),
              counts
                  ? " | %7d %7d %7d"
                      .formatted(
                          FrameStats.countOver(values, 16.7),
                          FrameStats.countOver(values, 25),
                          FrameStats.countOver(values, 33))
                  : "");
        }));
    if (counts) {
      System.out.println(
          "At 60 Hz a frame on time lasts 16.7 ms give or take the timer, so about half of them"
              + " exceed it; a value over 25 ms is a missed frame.");
    }
  }

  private void printScenes() {
    System.out.printf("%nScene%n");
    System.out.printf(
        "%-9s %7s | %7s %7s | %11s %12s | %9s%n",
        "renderer", "entries", "nodes", "shown", "first build", "median build", "heap (MB)");
    results.forEach((subject, result) ->
        System.out.printf(
            Locale.ROOT,
            "%-9s %7d | %7d %7d | %8.1f ms %9.1f ms | %9.1f%n",
            subject.approach().label(),
            subject.entries(),
            result.nodes,
            result.shown,
            result.buildMillis.getFirst(),
            median(result.buildMillis),
            median(result.heapMegabytes)));
  }

  private static double median(List<Double> values) {
    return FrameStats.of(values.stream().mapToDouble(Double::doubleValue).toArray()).median();
  }

  private static void onFxThread(Supplier<Void> action) {
    await(CompletableFuture.supplyAsync(action, Platform::runLater));
  }

  private static <T> CompletableFuture<T> callFx(Supplier<CompletableFuture<T>> action) {
    return CompletableFuture.supplyAsync(action, Platform::runLater).thenCompose(future -> future);
  }

  /** Fails when JavaFX sends no pulse at all. */
  private static <T> T await(CompletableFuture<T> future) {
    return future.orTimeout(120, TimeUnit.SECONDS).join();
  }
}
