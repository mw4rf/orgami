package orgami.engine.bench;

import com.sun.management.OperatingSystemMXBean;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import orgami.engine.diagnostics.WorkspaceDiagnostics;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.Views;
import orgami.engine.view.WorkspaceAgenda;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;
import orgami.orgcore.tree.Document;

/**
 * How long the engine takes from the bytes of a workspace to the view Today, step by step
 * (plan/ARCHITECTURE.md §8). The bytes are in memory: reading the disk is not measured.
 *
 * <p>The first pass of the process is the cold one, which is what opening the application costs.
 * The warm figures are medians of the passes that follow a warm-up. With the argument {@code
 * parallel} what concerns one file only is shared between the processors.
 */
public final class WorkspaceBenchmark {
  private static final int FILES = 200;
  private static final int LINES = 1_000;
  private static final int WARM_UPS = 15;
  private static final int PASSES = 15;
  private static final LocalDate TODAY = LocalDate.of(2026, 7, 1);
  private static final Preferences PREFERENCES = Preferences.DEFAULTS;

  private final List<byte[]> workspace =
      IntStream.range(0, FILES)
          .mapToObj(seed -> text(seed).getBytes(StandardCharsets.UTF_8))
          .toList();

  /** Milliseconds of each step: elapsed, then of the processors for the whole process. */
  private Map<String, double[]> steps;

  /** Diagnostics and rows of Today: they depend on all the work, which no compiler leaves out. */
  private int rows;

  public static void main(String[] arguments) throws Exception {
    boolean parallel = List.of(arguments).contains("parallel");
    WorkspaceBenchmark benchmark = new WorkspaceBenchmark();
    int processors = Runtime.getRuntime().availableProcessors();
    System.out.printf(
        Locale.ROOT,
        "%d files of %,d lines, %.1f MB; Java %s, %d processors, load average %.1f; %s%n",
        FILES,
        LINES,
        benchmark.workspace.stream().mapToLong(bytes -> bytes.length).sum() / 1e6,
        Runtime.version(),
        processors,
        ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage(),
        parallel ? "files in parallel" : "one thread");
    try (ExecutorService executor = Executors.newFixedThreadPool(parallel ? processors : 1)) {
      Map<String, double[]> cold = benchmark.pass(executor, parallel);
      List<Map<String, double[]>> warm = new ArrayList<>();
      for (int i = 0; i < WARM_UPS + PASSES; i++) {
        Map<String, double[]> pass = benchmark.pass(executor, parallel);
        if (i >= WARM_UPS) {
          warm.add(pass);
        }
      }
      System.out.printf(
          Locale.ROOT, "%-34s %8s %8s %8s %8s  (ms)%n", "step", "cold", "CPU", "warm", "CPU");
      for (String step : cold.keySet()) {
        System.out.printf(
            Locale.ROOT,
            "%-34s %8.0f %8.0f %8.1f %8.1f%n",
            step,
            cold.get(step)[0],
            cold.get(step)[1],
            median(warm, step, 0),
            median(warm, step, 1));
      }
    }
    System.out.println("diagnostics and rows of Today: " + benchmark.rows);
  }

  private Map<String, double[]> pass(ExecutorService executor, boolean parallel) throws Exception {
    steps = new LinkedHashMap<>();
    SettingsReader reader = new SettingsReader(PREFERENCES);
    long start = System.nanoTime();
    long processor = processorTime();
    List<FileIndex> files =
        parallel
            ? step("decode to index, files in parallel", () -> readInParallel(reader, executor))
            : read(reader);
    WorkspaceIndex index = step("index of the workspace", () -> WorkspaceIndex.of(files));
    int found = step("diagnostics", () -> WorkspaceDiagnostics.of(index, PREFERENCES).all().size());
    List<FileOutline> outlines = files.stream().map(FileIndex::outline).toList();
    WorkspaceAgenda agenda =
        step("agenda dates", () -> WorkspaceAgenda.of(outlines, PREFERENCES.agenda()));
    ViewEvaluator evaluator = new ViewEvaluator(PREFERENCES, agenda);
    rows =
        found
            + step(
                "view Today",
                () ->
                    evaluator
                        .evaluate(Views.of(PREFERENCES).getFirst(), outlines, TODAY)
                        .blocks()
                        .getFirst()
                        .groups()
                        .stream()
                        .mapToInt(group -> group.rows().size())
                        .sum());
    record("total", start, processor);
    return steps;
  }

  private List<FileIndex> read(SettingsReader reader) throws Exception {
    List<SourceText> sources = each("decode", i -> decode(workspace.get(i)));
    List<Document> documents =
        each("parse", i -> OrgParser.parse(sources.get(i), reader.syntax(path(i), sources.get(i))));
    List<OrgFile> files =
        each(
            "settings",
            i -> new OrgFile(path(i), documents.get(i), reader.settings(documents.get(i))));
    return each("outline and index of each file", i -> FileIndex.of(files.get(i)));
  }

  private List<FileIndex> readInParallel(SettingsReader reader, ExecutorService executor)
      throws Exception {
    List<Future<FileIndex>> parts = new ArrayList<>();
    for (int i = 0; i < FILES; i++) {
      int number = i;
      parts.add(
          executor.submit(
              () -> FileIndex.of(reader.read(path(number), decode(workspace.get(number))))));
    }
    List<FileIndex> files = new ArrayList<>();
    for (Future<FileIndex> part : parts) {
      files.add(part.get());
    }
    return files;
  }

  private static Path path(int number) {
    return Path.of("file-" + number + ".org");
  }

  private static SourceText decode(byte[] bytes) {
    return ((Utf8.Decoded.Valid) Utf8.decode(bytes)).source();
  }

  private <T> List<T> each(String name, IntFunction<T> action) throws Exception {
    return step(name, () -> IntStream.range(0, FILES).mapToObj(action).toList());
  }

  private <T> T step(String name, Callable<T> action) throws Exception {
    long start = System.nanoTime();
    long processor = processorTime();
    T result = action.call();
    record(name, start, processor);
    return result;
  }

  private void record(String name, long start, long processor) {
    steps.put(
        name,
        new double[] {(System.nanoTime() - start) / 1e6, (processorTime() - processor) / 1e6});
  }

  /** The time of all the threads, those of the compiler and of the garbage collector included. */
  private static long processorTime() {
    return ((OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean())
        .getProcessCpuTime();
  }

  private static double median(List<Map<String, double[]>> passes, String step, int value) {
    double[] sorted = passes.stream().mapToDouble(pass -> pass.get(step)[value]).sorted().toArray();
    return sorted[sorted.length / 2];
  }

  // --- The files -------------------------------------------------------------

  /** Writes a file in the shape of the one of {@code ./og bench}: 11 lines for an entry or so. */
  private static String text(int seed) {
    SplittableRandom random = new SplittableRandom(seed);
    List<String> lines = new ArrayList<>(List.of("#+title: Synthetic", "#+CATEGORY: bench" + seed));
    while (lines.size() < LINES) {
      boolean task = random.nextInt(4) > 0;
      boolean done = random.nextInt(3) > 0;
      lines.add(
          "*".repeat(random.nextInt(8) == 0 ? random.nextInt(1, 6) : random.nextInt(3, 5))
              + (task ? done ? " DONE " : " TODO " : " ")
              + (random.nextInt(8) == 0 ? "[#A] " : "")
              + words(random, 3, 9)
              + (random.nextInt(3) == 0 ? " :work:proc\u00E9dure:" : ""));
      if (task) {
        lines.add(
            (done ? "CLOSED: [" + date(random) + " 10:15] " : "")
                + (random.nextInt(4) == 0 ? "DEADLINE: <" + date(random) + "> " : "")
                + "SCHEDULED: <"
                + date(random)
                + (random.nextInt(3) == 0 ? " 14:15>" : ">"));
      }
      lines.add(":PROPERTIES:");
      lines.add(":ID:       " + Long.toHexString(random.nextLong()));
      for (int i = random.nextInt(4); i > 0; i--) {
        lines.add(":PROPERTY_" + i + ": " + words(random, 1, 4));
      }
      lines.add(":END:");
      if (random.nextInt(6) == 0) {
        lines.addAll(
            List.of(
                ":LOGBOOK:",
                "CLOCK: [" + date(random) + " 10:00]--[" + date(random) + " 11:47] =>  1:47",
                "- State \"DONE\"       from \"TODO\"       [" + date(random) + " 10:15] \\\\",
                "  " + words(random, 4, 10),
                ":END:"));
      }
      int body = random.nextInt(3) > 0 ? random.nextInt(1, 7) : 0;
      boolean list = random.nextInt(4) == 0;
      for (int i = 0; i < body; i++) {
        lines.add((list ? "- [ ] " : "") + words(random, 6, 14));
      }
      if (body > 0) {
        lines.add("");
      }
    }
    return String.join("\n", lines.subList(0, LINES)) + "\n";
  }

  private static final List<String> WORDS =
      Arrays.asList(
          ("meeting draft review the of report and call with pr\u00E9parer dossier \u00E9t\u00E9 to"
                  + " send letter answer before hearing *urgent* /note/ =code= [1/3]"
                  + " https://example.org/page [[id:0a1b2c3d]]")
              .split(" "));

  private static String words(SplittableRandom random, int least, int most) {
    List<String> words = new ArrayList<>();
    for (int i = random.nextInt(least, most + 1); i > 0; i--) {
      words.add(WORDS.get(random.nextInt(WORDS.size())));
    }
    return String.join(" ", words);
  }

  private static String date(SplittableRandom random) {
    LocalDate day = LocalDate.of(2026, random.nextInt(1, 13), random.nextInt(1, 29));
    String name = day.getDayOfWeek().name();
    return day + " " + name.charAt(0) + name.substring(1, 3).toLowerCase(Locale.ROOT);
  }
}
