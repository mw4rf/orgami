package orgami.app.spike.editor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import orgami.app.spike.editor.text.SampleNote;
import orgami.app.spike.editor.text.TextPoint;

/**
 * Types characters into every candidate and measures, for each one:
 *
 * <ul>
 *   <li><b>latency</b>: from the key event to the end of the layout pass of the next pulse. It
 *       contains the wait for the pulse, up to 16.7 ms at 60 Hz.
 *   <li><b>work</b>: the time spent on the JavaFX Application Thread for the key, that is the
 *       dispatch of the events plus the style and layout passes of that pulse, without the wait.
 * </ul>
 *
 * Rendering and the display come after both and are not measured.
 */
final class LatencyMeasurement {
  private static final int WARM_UP = 200;
  private static final int WIDTH = 900;
  private static final int HEIGHT = 700;
  private static final String TYPED = "lorem ipsum ";

  /** Where the keys go. */
  private enum Place {
    TOP("line 1"),
    MIDDLE("line 4,000"),
    FOLD("above a fold of 2,000 lines");

    private final String label;

    Place(String label) {
      this.label = label;
    }
  }

  private static final class Results {
    final Map<Place, List<double[]>> latencies = new EnumMap<>(Place.class);
    final Map<Place, List<double[]>> works = new EnumMap<>(Place.class);
    final List<Double> loads = new ArrayList<>();
  }

  private record Samples(double[] latencies, double[] works) {}

  private final SpikeOptions options;
  private final Map<Candidate, Results> results = new EnumMap<>(Candidate.class);
  private Stage stage;

  LatencyMeasurement(SpikeOptions options) {
    this.options = options;
  }

  /** Runs on a thread of its own, after the start of the toolkit. */
  void run() {
    onFxThread(() -> {
      stage = new Stage();
      stage.setTitle("orgami note editor prototype");
      stage.setScene(NoteEditorSpike.scene(new Region(), WIDTH, HEIGHT));
      stage.setX(0);
      stage.setY(0);
      stage.show();
      return null;
    });
    options.candidates().forEach(candidate -> results.put(candidate, new Results()));
    for (int round = 0; round < options.rounds(); round++) {
      List<Candidate> order = new ArrayList<>(options.candidates());
      Collections.rotate(order, -round);
      for (Candidate candidate : order) {
        System.err.printf("round %d: %s%n", round + 1, candidate.label());
        measure(candidate, results.get(candidate));
      }
    }
    print();
  }

  private void measure(Candidate candidate, Results result) {
    String text = SampleNote.text(options.lines());
    CompletableFuture<Double> loaded = new CompletableFuture<>();
    OrgEditor editor =
        onFxThread(() -> {
          long start = System.nanoTime();
          OrgEditor created = candidate.create();
          new KeyLayer(created);
          created.load(text);
          Scene scene = NoteEditorSpike.scene(created.view(), WIDTH, HEIGHT);
          afterNextLayout(scene, () -> loaded.complete((System.nanoTime() - start) / 1e6));
          stage.setScene(scene);
          created.keyTarget().requestFocus();
          return created;
        });
    result.loads.add(await(loaded));

    for (Place place : Place.values()) {
      TextPoint start =
          onFxThread(() -> {
            int line = paragraphFrom(editor, place == Place.MIDDLE ? options.lines() * 4 / 5 : 0);
            if (place == Place.FOLD) {
              editor.fold(line, line + options.lines() * 2 / 5);
            }
            TextPoint end = new TextPoint(line, editor.line(line).length());
            editor.moveTo(end);
            return end;
          });
      Typist typist = onFxThread(() -> new Typist(editor, start, options.samples()));
      Platform.runLater(typist::next);
      Samples samples = await(typist.done);
      result.latencies.computeIfAbsent(place, key -> new ArrayList<>()).add(samples.latencies());
      result.works.computeIfAbsent(place, key -> new ArrayList<>()).add(samples.works());
    }
  }

  /** The first line of plain text from a line on. */
  private static int paragraphFrom(OrgEditor editor, int from) {
    int line = from;
    while (!editor.line(line).endsWith(".") || editor.line(line).startsWith("*")) {
      line++;
    }
    return line;
  }

  private static void afterNextLayout(Scene scene, Runnable action) {
    scene.addPostLayoutPulseListener(
        new Runnable() {
          @Override
          public void run() {
            scene.removePostLayoutPulseListener(this);
            action.run();
          }
        });
  }

  /** Types one character per pulse, and puts the line back every sixty characters. */
  private static final class Typist {
    final CompletableFuture<Samples> done = new CompletableFuture<>();
    private final OrgEditor editor;
    private final Node target;
    private final Scene scene;
    private final TextPoint start;
    private final String line;
    private final double[] latencies;
    private final double[] works;
    private int count = -WARM_UP;
    private long pulseStart;

    Typist(OrgEditor editor, TextPoint start, int samples) {
      this.editor = editor;
      this.target = editor.keyTarget();
      this.scene = target.getScene();
      this.start = start;
      this.line = editor.line(start.line());
      latencies = new double[samples];
      works = new double[samples];
      scene.addPreLayoutPulseListener(() -> pulseStart = System.nanoTime());
    }

    void next() {
      try {
        if (count == latencies.length) {
          restoreLine();
          done.complete(new Samples(latencies, works));
          return;
        }
        if (Math.floorMod(count, 60) == 0) {
          restoreLine();
          // The restored text is laid out before the next key.
          afterNextLayout(scene, () -> Platform.runLater(this::type));
          Platform.requestNextPulse();
        } else {
          type();
        }
      } catch (RuntimeException | Error e) {
        done.completeExceptionally(e);
      }
    }

    private void restoreLine() {
      int column = editor.line(start.line()).length();
      editor.replace(new TextPoint(start.line(), 0), new TextPoint(start.line(), column), line);
      editor.moveTo(start);
    }

    private void type() {
      char character = TYPED.charAt(Math.floorMod(count, TYPED.length()));
      KeyCode code =
          character == ' '
              ? KeyCode.SPACE
              : KeyCode.valueOf(String.valueOf(character).toUpperCase(Locale.ROOT));
      long before = System.nanoTime();
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code);
      fire(KeyEvent.KEY_TYPED, String.valueOf(character), KeyCode.UNDEFINED);
      fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code);
      long dispatched = System.nanoTime();
      afterNextLayout(
          scene,
          () -> {
            long end = System.nanoTime();
            if (count >= 0) {
              latencies[count] = (end - before) / 1e6;
              works[count] = (dispatched - before + end - pulseStart) / 1e6;
            }
            count++;
            Platform.runLater(this::next);
          });
      Platform.requestNextPulse();
    }

    private void fire(javafx.event.EventType<KeyEvent> type, String character, KeyCode code) {
      target.fireEvent(new KeyEvent(type, character, "", code, false, false, false, false));
    }
  }

  private void print() {
    System.out.printf(
        "Conditions: %s; JavaFX %s, Java %s, %s %s; window %dx%d; %d lines; %d round(s) of %d keys"
            + " per place after %d keys of warm-up%n",
        options.headless() ? "HEADLESS, SOFTWARE PIPELINE" : "window",
        System.getProperty("javafx.runtime.version"),
        Runtime.version(),
        System.getProperty("os.name"),
        System.getProperty("os.arch"),
        WIDTH,
        HEIGHT,
        options.lines(),
        options.rounds(),
        options.samples(),
        WARM_UP);
    System.out.printf(
        "%n%-24s %-28s | %25s | %25s%n", "", "", "work per key (ms)", "event to layout (ms)");
    System.out.printf(
        "%-24s %-28s | %8s %8s %7s | %8s %8s %7s%n",
        "candidate", "typing at", "median", "p99", "max", "median", "p99", "max");
    results.forEach((candidate, result) -> {
      for (Place place : Place.values()) {
        double[] work = join(result.works.get(place));
        double[] latency = join(result.latencies.get(place));
        System.out.printf(
            Locale.ROOT,
            "%-24s %-28s | %8.2f %8.2f %7.2f | %8.2f %8.2f %7.2f%n",
            candidate.label(),
            place.label,
            percentile(work, 50),
            percentile(work, 99),
            percentile(work, 100),
            percentile(latency, 50),
            percentile(latency, 99),
            percentile(latency, 100));
      }
    });
    System.out.printf("%nFrom the creation of the editor to the first layout, per round (ms)%n");
    results.forEach((candidate, result) ->
        System.out.printf(
            "%-24s %s%n",
            candidate.label(),
            result.loads.stream()
                .map(value -> String.format(Locale.ROOT, "%.0f", value))
                .toList()));
  }

  private static double[] join(List<double[]> rounds) {
    return rounds.stream().flatMapToDouble(Arrays::stream).sorted().toArray();
  }

  /** Nearest rank in sorted values. */
  private static double percentile(double[] sorted, int percent) {
    return sorted[Math.max(1, (sorted.length * percent + 99) / 100) - 1];
  }

  private static <T> T onFxThread(Supplier<T> action) {
    CompletableFuture<T> result = new CompletableFuture<>();
    Platform.runLater(() -> {
      try {
        result.complete(action.get());
      } catch (RuntimeException | Error e) {
        result.completeExceptionally(e);
      }
    });
    return await(result);
  }

  private static <T> T await(CompletableFuture<T> future) {
    try {
      return future.orTimeout(120, TimeUnit.SECONDS).join();
    } catch (java.util.concurrent.CompletionException e) {
      if (e.getCause() instanceof TimeoutException) {
        throw new IllegalStateException("No answer from the JavaFX Application Thread", e);
      }
      throw e;
    }
  }
}
