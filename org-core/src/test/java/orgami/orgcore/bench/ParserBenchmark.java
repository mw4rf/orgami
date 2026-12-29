package orgami.orgcore.bench;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToLongFunction;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.StructureDigest;
import orgami.orgcore.tree.Trees;

/**
 * The command {@code ./og bench}: how long parsing takes, how much memory it allocates and whether
 * its time is linear in the text (plan/ARCHITECTURE.md §8).
 *
 * <p>A run repeats an action for at least {@link #RUN_NANOS} and gives its mean time. The runs come
 * after a warm-up, so the figures are those of compiled code; the first parse of the process, which
 * the interpreter runs, is given apart. Decoding is measured apart from parsing.
 *
 * <p>Each time is given twice: as elapsed, with the pauses of the garbage collector and whatever
 * else the machine does, and as time of the processor on this thread, which has neither.
 */
public final class ParserBenchmark {
  /** The first one has the size of the budget. */
  private static final List<Integer> SIZES =
      List.of(2_000, 5_000, 10_000, 20_000, 50_000, 100_000, 200_000);

  private static final int RUNS = 15;
  private static final long RUN_NANOS = 100_000_000;
  private static final long WARM_UP_NANOS = 3_000_000_000L;

  private static final int WORKSPACE_FILES = 200;
  private static final int WORKSPACE_LINES = 1_000;

  private final PrintStream out;
  private final int workspaceFiles;
  private final int runs;
  private final long runNanos;
  private final long warmUpNanos;

  /** Every action adds to it, so that the compiler cannot leave the work out. */
  private long sink;

  /**
   * @param milliseconds elapsed time of one action, one value per run
   * @param processor time of the processor for one action, in milliseconds, one value per run
   * @param allocated bytes allocated by one action
   */
  record Result(Series milliseconds, Series processor, long allocated) {}

  private record Input(int lines, byte[] bytes, SourceText source) {
    static Input of(int lines) {
      byte[] bytes = SyntheticAgenda.ofLines(lines).getBytes(StandardCharsets.UTF_8);
      return new Input(lines, bytes, decode(bytes));
    }

    private static SourceText decode(byte[] bytes) {
      return ((Utf8.Decoded.Valid) Utf8.decode(bytes)).source();
    }
  }

  ParserBenchmark(PrintStream out, int workspaceFiles, int runs, long runNanos, long warmUpNanos) {
    this.out = out;
    this.workspaceFiles = workspaceFiles;
    this.runs = runs;
    this.runNanos = runNanos;
    this.warmUpNanos = warmUpNanos;
  }

  public static void main(String[] arguments) {
    new ParserBenchmark(System.out, WORKSPACE_FILES, RUNS, RUN_NANOS, WARM_UP_NANOS).run(SIZES);
  }

  void run(List<Integer> sizes) {
    Input smallest = Input.of(sizes.getFirst());
    long start = System.nanoTime();
    sink += parse(smallest.source()).entries().size();
    double first = (System.nanoTime() - start) / 1e6;

    out.println(machine());
    out.printf(
        Locale.ROOT,
        "%d runs of %d ms or more, after a warm-up; median, and least to most%n",
        runs,
        runNanos / 1_000_000);
    out.printf(
        Locale.ROOT, "%nfirst parse of the process, %,d lines: %.1f ms%n", smallest.lines(), first);

    out.printf(
        Locale.ROOT,
        "%nparse%n%9s %7s %9s %19s %7s %9s %9s %10s%n",
        "lines",
        "KB",
        "ms",
        "least to most",
        "MB/s",
        "ns/byte",
        "CPU",
        "allocated");
    List<double[]> elapsed = new ArrayList<>();
    List<double[]> processor = new ArrayList<>();
    for (int lines : sizes) {
      Input input = Input.of(lines);
      Result result = measure(() -> parse(input.source()).entries().size());
      row(input, result);
      elapsed.add(new double[] {input.bytes().length, result.milliseconds().median()});
      processor.add(new double[] {input.bytes().length, result.processor().median()});
    }
    printLinearity("elapsed time", elapsed);
    printLinearity("CPU time", processor);

    out.printf(Locale.ROOT, "%nother steps on %,d lines (ms)%n", smallest.lines());
    step("decode", () -> Input.decode(smallest.bytes()).lineCount());
    Document document = parse(smallest.source());
    step("digest", () -> StructureDigest.of(document).entries().size());
    step("all inline objects of the paragraphs", () -> inlineObjects(document));
    step(
        "decode, parse and digest",
        () -> StructureDigest.of(parse(Input.decode(smallest.bytes()))).entries().size());

    List<byte[]> workspace = new ArrayList<>();
    for (int i = 0; i < workspaceFiles; i++) {
      // The number of lines is the seed, so the files differ.
      workspace.add(Input.of(WORKSPACE_LINES + i).bytes());
    }
    step(
        "decode and parse " + workspace.size() + " files of 1,000 lines or a little more",
        () -> workspace.stream().mapToLong(b -> parse(Input.decode(b)).entries().size()).sum());

    out.printf(Locale.ROOT, "%nload average at the end: %.1f%n", loadAverage());
    if (sink == 0) {
      throw new IllegalStateException("nothing was parsed");
    }
  }

  private static Document parse(SourceText source) {
    return OrgParser.parse(source, SyntaxSettings.DEFAULTS);
  }

  private static long inlineObjects(Document document) {
    ToLongFunction<Paragraph> count =
        paragraph -> InlineParser.all(document.source(), paragraph.span()).size();
    return Trees.all(document, Paragraph.class).stream().mapToLong(count).sum();
  }

  /** An action whose result depends on all its work. */
  @FunctionalInterface
  interface Action {
    long run();
  }

  Result measure(Action action) {
    long start = System.nanoTime();
    long warmUps = 0;
    while (System.nanoTime() - start < warmUpNanos || warmUps == 0) {
      sink += action.run();
      warmUps++;
    }
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    double[] milliseconds = new double[runs];
    double[] processor = new double[runs];
    for (int run = 0; run < runs; run++) {
      long processorStart = threads.getCurrentThreadCpuTime();
      long runStart = System.nanoTime();
      long elapsed;
      int times = 0;
      do {
        sink += action.run();
        times++;
        elapsed = System.nanoTime() - runStart;
      } while (elapsed < runNanos);
      milliseconds[run] = elapsed / 1e6 / times;
      processor[run] = (threads.getCurrentThreadCpuTime() - processorStart) / 1e6 / times;
    }
    long before = threads.getCurrentThreadAllocatedBytes();
    sink += action.run();
    long allocated = threads.getCurrentThreadAllocatedBytes() - before;
    return new Result(Series.of(milliseconds), Series.of(processor), allocated);
  }

  private void row(Input input, Result result) {
    Series series = result.milliseconds();
    double bytes = input.bytes().length;
    out.printf(
        Locale.ROOT,
        "%,9d %,7.0f %9.3f %8.3f - %8.3f %7.0f %9.2f %9.2f %7.1f MB%n",
        input.lines(),
        bytes / 1e3,
        series.median(),
        series.min(),
        series.max(),
        bytes / 1e3 / series.median(),
        series.median() * 1e6 / bytes,
        result.processor().median() * 1e6 / bytes,
        result.allocated() / 1e6);
  }

  private void step(String name, Action action) {
    Result result = measure(action);
    Series series = result.milliseconds();
    out.printf(
        Locale.ROOT,
        "%8.3f  (%.3f - %.3f, %.1f MB)  %s%n",
        series.median(),
        series.min(),
        series.max(),
        result.allocated() / 1e6,
        name);
  }

  /** The exponent is 1 when the time is proportional to the size, 2 when it is quadratic. */
  private void printLinearity(String name, List<double[]> points) {
    double least = Double.MAX_VALUE;
    double most = 0;
    for (double[] point : points) {
      least = Math.min(least, point[1] / point[0]);
      most = Math.max(most, point[1] / point[0]);
    }
    out.printf(
        Locale.ROOT,
        "%s grows as size^%.2f; the slowest byte costs %.2f times the fastest%n",
        name,
        exponent(points),
        most / least);
  }

  /** Returns the slope of the line of least squares through the logarithms. */
  static double exponent(List<double[]> points) {
    double x = points.stream().mapToDouble(p -> Math.log(p[0])).average().orElseThrow();
    double y = points.stream().mapToDouble(p -> Math.log(p[1])).average().orElseThrow();
    double covariance = 0;
    double variance = 0;
    for (double[] point : points) {
      double dx = Math.log(point[0]) - x;
      covariance += dx * (Math.log(point[1]) - y);
      variance += dx * dx;
    }
    return covariance / variance;
  }

  private static String machine() {
    Runtime runtime = Runtime.getRuntime();
    return String.format(
        Locale.ROOT,
        "%s, %d processors, %s %s; Java %s, heap up to %,d MB; load average %.1f",
        processor(),
        runtime.availableProcessors(),
        System.getProperty("os.name"),
        System.getProperty("os.version"),
        Runtime.version(),
        runtime.maxMemory() / 1_000_000,
        loadAverage());
  }

  private static double loadAverage() {
    return ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
  }

  /** Returns the name of the processor on macOS, and its architecture elsewhere. */
  private static String processor() {
    if (System.getProperty("os.name").startsWith("Mac")) {
      try {
        Process process =
            new ProcessBuilder("/usr/sbin/sysctl", "-n", "machdep.cpu.brand_string").start();
        String name =
            new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        if (!name.isEmpty()) {
          return name;
        }
      } catch (IOException e) {
        // The architecture will do.
      }
    }
    return System.getProperty("os.arch");
  }
}
