package orgami.app.editor;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.testing.HeadlessFx;

/**
 * The work of a key on the JavaFX Application Thread, measured as in M0-T07: the time of the events
 * plus that from the start of the pulse to the end of its layout, one character per pulse. The
 * budget is 4 ms for the 99th percentile (plan/M8.md); it is printed, and the test fails only far
 * above it, because the machine runs other builds.
 */
@ExtendWith(HeadlessFx.class)
class EditorLatencyTest {
  private static final int WARM_UP = 150;
  private static final int SAMPLES = 300;
  private static final String TYPED = "some words typed one after the other ";

  @Test
  void typesInTheMiddleOfALongDocument() {
    List<String> lines = SampleText.lines(5_000);
    EditorDriver driver = EditorDriver.show(String.join("\n", lines));
    int line = 3_999;
    while (lines.get(line).length() < 300) {
      line++;
    }
    TextPoint end = new TextPoint(line, lines.get(line).length());
    driver.run(() -> driver.editor.setStyler(EditorLatencyTest::style));
    driver.run(() -> driver.editor.moveTo(end));
    report("plain paragraph, wrapped", measure(driver, end, lines.get(line)));
  }

  /**
   * The same with the styles and the folds of Org: a file of short entries, then the worst case,
   * one entry of 5,000 lines, all of which is parsed at each key.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void typesInTheMiddleOfALongOrgFile(boolean oneEntry) {
    List<String> lines = SampleText.orgLines(5_000, oneEntry);
    EditorDriver driver = EditorDriver.show(String.join("\n", lines));
    driver.run(() -> OrgMode.install(driver.editor, OrgSample.SETTINGS));
    int line = 3_999;
    while (lines.get(line).length() < 300) {
      line++;
    }
    TextPoint end = new TextPoint(line, lines.get(line).length());
    driver.run(() -> driver.editor.moveTo(end));
    report(
        oneEntry ? "Org, one entry of 5,000 lines" : "Org, 5,000 lines of entries",
        measure(driver, end, lines.get(line)));
  }

  /**
   * The same with the marks of what changed beside every other line, as while a note is written.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void typesInAnOrgFileWithTheMarksOfItsChanges(boolean oneEntry) {
    List<String> lines = SampleText.orgLines(5_000, oneEntry);
    EditorDriver driver = EditorDriver.show(String.join("\n", lines));
    driver.run(() -> OrgMode.install(driver.editor, OrgSample.SETTINGS));
    int line = 3_999;
    while (lines.get(line).length() < 300) {
      line++;
    }
    TextPoint end = new TextPoint(line, lines.get(line).length());
    LineMarks.Mark changed =
        new LineMarks.Mark(
            Optional.of(LineMarks.Kind.CHANGED),
            true,
            List.of(new LineMarks.Range(0, 1)),
            List.of(new LineMarks.Label("TODO → DONE", "a"), new LineMarks.Label("+work", "b")),
            List.of());
    LineMarks marks =
        LineMarks.of(
                IntStream.rangeClosed(0, lines.size())
                    .mapToObj(i -> i % 2 == 0 ? changed : LineMarks.PLAIN)
                    .toList())
            .beside();
    driver.run(() -> {
      driver.editor.setMarks(marks);
      driver.editor.moveTo(end);
    });
    report(
        (oneEntry ? "Org, one entry of 5,000 lines" : "Org, 5,000 lines of entries")
            + ", with marks",
        measure(driver, end, lines.get(line)));
  }

  /** The same with the age of every line, each other than those beside it. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void typesInAnOrgFileWithTheAgesOfItsLines(boolean oneEntry) {
    List<String> lines = SampleText.orgLines(5_000, oneEntry);
    EditorDriver driver = EditorDriver.show(String.join("\n", lines));
    driver.run(() -> OrgMode.install(driver.editor, OrgSample.SETTINGS));
    int line = 3_999;
    while (lines.get(line).length() < 300) {
      line++;
    }
    TextPoint end = new TextPoint(line, lines.get(line).length());
    List<LineAges.Age> ages =
        IntStream.range(0, lines.size())
            .mapToObj(i -> new LineAges.Age("" + i, i % 50 + " weeks ago", "Week " + i))
            .toList();
    driver.run(() -> {
      driver.editor.awaitAges();
      driver.editor.setAges(
          new LineAges(ages, new LineAges.Age("", "not committed yet", "Not committed yet")));
      driver.editor.moveTo(end);
    });
    report(
        (oneEntry ? "Org, one entry of 5,000 lines" : "Org, 5,000 lines of entries")
            + ", with ages",
        measure(driver, end, lines.get(line)));
  }

  /**
   * The same on a page that is written, whose paragraphs are cut by hand at 70 characters: the key
   * goes in the middle of one, the third line of ten.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void typesInAFilledParagraphOfALongPage(boolean oneEntry) {
    List<String> lines = new ArrayList<>();
    while (lines.size() < 5_000) {
      boolean heading = !oneEntry && lines.size() % 48 == 0;
      lines.add(
          heading
              ? "* An entry of the page"
              : lines.size() % 12 == 11
                  ? ""
                  : "A line of *text* that somebody has cut by hand in the file, as Emacs do");
    }
    EditorDriver driver = EditorDriver.show("");
    driver.run(() -> {
      OrgMode mode = OrgMode.install(driver.editor, OrgSample.SETTINGS);
      driver.editor.load(String.join("\n", lines));
      driver.editor.setPage(true, null);
      mode.setPage(true);
      // It asks for the height of the page at each key, as the window does.
      driver.scene.setRoot(new VBox(driver.editor));
      driver.editor.requestFocus();
    });
    int line = 3_996 + 3;
    TextPoint middle = new TextPoint(line, lines.get(line).length());
    driver.run(() -> driver.editor.moveTo(middle));
    report(
        oneEntry ? "page, one entry of 5,000 lines" : "page, 5,000 lines of entries",
        measure(driver, middle, lines.get(line)));
  }

  /** As many runs as an Org line has at most in practice. */
  private static LineStyle style(TextDocument document, int line) {
    String text = document.line(line);
    if (text.length() < 40) {
      return LineStyle.PLAIN;
    }
    return new LineStyle(
        List.of(),
        List.of(
            StyledRange.of(0, 5, "one"),
            StyledRange.of(10, 15, "two"),
            StyledRange.of(20, 25, "three"),
            StyledRange.of(30, 35, "four")));
  }

  private static void report(String name, double[] sorted) {
    double median = percentile(sorted, 50);
    double last = percentile(sorted, 99);
    System.out.printf(
        Locale.ROOT,
        "MEASURE work per key at line 4,000 of 5,000, %s: median %.2f ms, 99th percentile %.2f ms,"
            + " maximum %.2f ms%n",
        name,
        median,
        last,
        sorted[sorted.length - 1]);
    assertTrue(median < 10, "median " + median + " ms");
    assertTrue(last < 50, "99th percentile " + last + " ms");
  }

  private static double percentile(double[] sorted, int percent) {
    return sorted[Math.max(1, (sorted.length * percent + 99) / 100) - 1];
  }

  private static double[] measure(EditorDriver driver, TextPoint start, String line) {
    Typist typist = HeadlessFx.call(() -> new Typist(driver, start, line));
    Platform.runLater(typist::next);
    double[] works = typist.done.orTimeout(120, TimeUnit.SECONDS).join();
    Arrays.sort(works);
    return works;
  }

  /** Types one character per pulse, and puts the line back every sixty characters. */
  private static final class Typist {
    final CompletableFuture<double[]> done = new CompletableFuture<>();
    private final EditorDriver driver;
    private final Scene scene;
    private final TextPoint start;
    private final String line;
    private final double[] works = new double[SAMPLES];
    private int count = -WARM_UP;
    private long pulseStart;

    Typist(EditorDriver driver, TextPoint start, String line) {
      this.driver = driver;
      this.scene = driver.scene;
      this.start = start;
      this.line = line;
      scene.addPreLayoutPulseListener(() -> pulseStart = System.nanoTime());
    }

    void next() {
      try {
        if (count == works.length) {
          done.complete(works);
        } else if (Math.floorMod(count, 60) == 0) {
          int column = driver.editor.document().line(start.line()).length();
          driver.editor.replace(
              new TextPoint(start.line(), 0), new TextPoint(start.line(), column), line);
          driver.editor.moveTo(start);
          afterNextLayout(this::type);
        } else {
          type();
        }
      } catch (RuntimeException | Error e) {
        done.completeExceptionally(e);
      }
    }

    private void type() {
      String character = String.valueOf(TYPED.charAt(Math.floorMod(count, TYPED.length())));
      long before = System.nanoTime();
      driver.typeNow(character, KeyCode.UNDEFINED);
      long dispatched = System.nanoTime();
      scene.addPostLayoutPulseListener(
          new Runnable() {
            @Override
            public void run() {
              scene.removePostLayoutPulseListener(this);
              if (count >= 0) {
                works[count] = (dispatched - before + System.nanoTime() - pulseStart) / 1e6;
              }
              count++;
              Platform.runLater(Typist.this::next);
            }
          });
      Platform.requestNextPulse();
    }

    private void afterNextLayout(Runnable action) {
      scene.addPostLayoutPulseListener(
          new Runnable() {
            @Override
            public void run() {
              scene.removePostLayoutPulseListener(this);
              Platform.runLater(action);
            }
          });
      Platform.requestNextPulse();
    }
  }
}
