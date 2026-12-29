package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.event.EventType;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.editor.EditorControl;
import orgami.app.editor.text.TextPoint;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

/**
 * The work of a key in very large texts: processor time of the JavaFX Application Thread, from the
 * event to the end of the layout. The test takes small ones; {@link #main} takes those of
 * plan/M8.md, M8-T12, for a minute or two.
 */
@ExtendWith(HeadlessFx.class)
class NoteSpeedTest {
  private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

  private final Path directory;

  NoteSpeedTest(@TempDir Path directory) {
    this.directory = directory;
  }

  public static void main(String[] arguments) throws Exception {
    new HeadlessFx().beforeAll(null);
    Path directory = Files.createTempDirectory("orgami-speed");
    int scale = arguments.length > 0 ? Integer.parseInt(arguments[0]) : 1;
    new NoteSpeedTest(directory).measure(50_000 / scale, 1_000_000 / scale, 100_000 / scale);
    System.exit(0);
  }

  @Test
  void aKeyIsQuickInALongText() {
    double slowest = measure(2_000, 20_000, 5_000);
    // Far above what is expected, for a busy machine.
    assertTrue(slowest < 3_000, "slowest median " + slowest + " ms");
  }

  /** Measures all of it and returns the longest median, in milliseconds. */
  private double measure(int lines, int line, int cell) {
    double slowest = 0;
    String entries =
        numbered(lines / 5, "* entry %d\n:PROPERTIES:\n:K: v\n:END:\nSome *text* of it.\n");
    String plain = numbered(lines, "Line %d of some words, and *more* of them.\n");
    String words = "some words of text ".repeat(line / 19 + 1).substring(0, line);
    String links = "a [[file:b.org][link]] and *bold* ".repeat(line / 34 + 1).substring(0, line);
    String solid = "x".repeat(line);
    String table = "| a | b |\n|---+---|\n| " + "word ".repeat(cell / 5) + "| c |\n| d | e |\n";
    slowest = Math.max(slowest, measure(lines + " lines of entries", entries, lines / 2 + 4, 5));
    slowest = Math.max(slowest, measure(lines + " lines in one text", plain, lines / 2, 5));
    slowest = Math.max(slowest, measure("line of " + line, "a\n" + words + "\nb\n", 1, line / 2));
    slowest = Math.max(slowest, measure("links in " + line, "a\n" + links + "\nb\n", 1, line / 2));
    slowest = Math.max(slowest, measure("no blank in " + line, "a\n" + solid + "\n", 1, line / 2));
    return Math.max(slowest, measure("cell of " + cell, table, 2, cell / 2));
  }

  private static String numbered(int count, String line) {
    return IntStream.rangeClosed(1, count)
        .mapToObj(i -> String.format(Locale.ROOT, line, i))
        .collect(Collectors.joining());
  }

  private double measure(String name, String text, int line, int column) {
    double slowest = 0;
    try (TestWorkspace files = new TestWorkspace(directory.resolve(name.replace(' ', '-')))) {
      NoteWindow note = new NoteWindow(files, text + "* Last\n", "");
      try {
        long opening = System.nanoTime();
        HeadlessFx.run(() ->
            note.workbench.edit(
                Passage.wholeFile(
                    note.session.stateProperty().get().content().outline(note.file).get())));
        HeadlessFx.awaitLayout(note.scene);
        print(name, "open", new double[] {(System.nanoTime() - opening) / 1e6});
        TextPoint middle = new TextPoint(line, column);
        IntConsumer toMiddle = _ -> note.control().moveTo(middle);
        slowest = Math.max(slowest, run(note, name, "type", toMiddle, _ -> type(note, "x")));
        slowest =
            Math.max(
                slowest, run(note, name, "Backspace", _ -> {}, _ -> press(note, "BACK_SPACE")));
        slowest = Math.max(slowest, run(note, name, "Enter", toMiddle, _ -> press(note, "ENTER")));
        slowest = Math.max(slowest, run(note, name, "undo", _ -> {}, _ -> note.control().undo()));
        slowest = Math.max(slowest, run(note, name, "Right", toMiddle, _ -> press(note, "RIGHT")));
        slowest = Math.max(slowest, run(note, name, "Down", _ -> {}, _ -> press(note, "DOWN")));
        slowest = Math.max(slowest, run(note, name, "End", _ -> {}, _ -> press(note, "END")));
        slowest =
            Math.max(
                slowest,
                run(
                    note,
                    name,
                    "Tab on a headline",
                    _ -> note.control().moveTo(new TextPoint(line - 4 < 0 ? 0 : line - 4, 0)),
                    _ -> press(note, "TAB")));
        slowest =
            Math.max(
                slowest,
                run(
                    note,
                    name,
                    "to the end and back",
                    _ -> note.control().moveTo(TextPoint.START),
                    _ -> note.control().moveTo(note.control().document().end())));
        slowest =
            Math.max(
                slowest,
                run(note, name, "scroll", _ -> {}, _ -> note.control().scrollByLines(-20)));
      } finally {
        note.close();
      }
    }
    return slowest;
  }

  private static double run(
      NoteWindow note, String name, String key, IntConsumer before, IntConsumer action) {
    double[] times = new double[9];
    double drawn = drawing();
    for (int i = 0; i < times.length; i++) {
      int at = i;
      HeadlessFx.run(() -> {
        before.accept(at);
        layOut(note);
      });
      times[i] =
          NoteWindow.fx(() -> {
            long start = THREADS.getCurrentThreadCpuTime();
            action.accept(at);
            layOut(note);
            return (THREADS.getCurrentThreadCpuTime() - start) / 1e6;
          });
    }
    HeadlessFx.awaitLayout(note.scene);
    double perKey = (drawing() - drawn) / times.length;
    double[] sorted = Arrays.copyOfRange(times, 3, times.length);
    Arrays.sort(sorted);
    print(name, key, sorted);
    System.out.printf(Locale.ROOT, "  drawn in %.1f ms by the software renderer%n", perKey);
    return sorted[sorted.length / 2];
  }

  /** The processor time of the thread that draws, in milliseconds. */
  private static double drawing() {
    return Arrays.stream(THREADS.getThreadInfo(THREADS.getAllThreadIds()))
        .filter(thread -> thread != null && thread.getThreadName().startsWith("QuantumRenderer"))
        .mapToDouble(thread -> THREADS.getThreadCpuTime(thread.getThreadId()) / 1e6)
        .sum();
  }

  private static void layOut(NoteWindow note) {
    note.scene.getRoot().applyCss();
    note.scene.getRoot().layout();
    note.control().caretPlace();
  }

  private static void print(String name, String key, double[] sorted) {
    System.out.printf(
        Locale.ROOT,
        "MEASURE %s, %s: median %.2f ms, longest %.2f ms%n",
        name,
        key,
        sorted[sorted.length / 2],
        sorted[sorted.length - 1]);
  }

  private static void type(NoteWindow note, String character) {
    fire(note, KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.UNDEFINED);
    fire(note, KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED);
  }

  private static void press(NoteWindow note, String key) {
    fire(note, KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.valueOf(key));
  }

  private static void fire(
      NoteWindow note, EventType<KeyEvent> type, String character, KeyCode code) {
    EditorControl control = note.control();
    control.fireEvent(new KeyEvent(type, character, "", code, false, false, false, false));
  }
}
