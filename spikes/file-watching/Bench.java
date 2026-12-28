import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Measurements of the file-watching spike.
 *
 * <pre>
 * Bench latency &lt;directory&gt; &lt;repetitions&gt; &lt;scenarios|all&gt; &lt;mechanisms|all&gt;
 * Bench idle &lt;directory&gt; &lt;seconds&gt; &lt;mechanism|none&gt;
 * Bench probe &lt;directory&gt; &lt;case numbers|all&gt;
 * Bench watch &lt;directory&gt; &lt;seconds&gt; &lt;mechanisms|all&gt;
 * Bench names
 * </pre>
 *
 * It works in a subdirectory that it creates in the given directory and removes at the end, except
 * {@code watch}, which writes nothing and reports what others do in the directory. It prints file
 * names, counts and durations.
 */
public final class Bench {
  static final List<Supplier<Detector>> LIBRARY = new ArrayList<>();

  private static final int FILES = 200;
  private static final int WARM_UP = 3;
  private static final long LONGEST_INTERVAL = 5000;
  private static final long TIMEOUT = 8000;
  private static final long SETTLE = 700;
  private static final Random RANDOM = new Random(8);
  private static final List<String> SCENARIOS =
      List.of("write", "rename", "emacs-first", "emacs-next", "git", "create", "delete", "burst");

  /** A change and the instant it happened, on one of the two clocks. */
  record Change(String name, long time, boolean wallClock) {}

  record Event(String name, String kind, long nano, long wall) {
    long time(Change change) {
      return change.wallClock() ? wall : nano;
    }
  }

  /** The events of one mechanism during one scenario. */
  static final class Record implements Detector.Sink {
    final Detector detector;
    private final List<Event> events = new ArrayList<>();

    Record(Detector detector) {
      this.detector = detector;
    }

    @Override
    public void event(String name, String kind) {
      long nano = System.nanoTime();
      Event event = new Event(name, kind, nano, wallNanos(Instant.now()));
      synchronized (events) {
        events.add(event);
      }
    }

    int size() {
      synchronized (events) {
        return events.size();
      }
    }

    List<Event> from(int index) {
      synchronized (events) {
        return List.copyOf(events.subList(index, events.size()));
      }
    }
  }

  /** Per mechanism results of one scenario. */
  static final class Tally {
    final List<Double> latencies = new ArrayList<>();
    final List<Double> biases = new ArrayList<>();
    int changes;
    int missed;
    int early;
    int matching;
    int other;
    boolean identifies = true;
  }

  public static void main(String[] args) throws Exception {
    Locale.setDefault(Locale.ROOT);
    switch (args[0]) {
      case "names" -> all().forEach(d -> System.out.println(d.get().name()));
      case "latency" ->
          inOwnDirectory(
              Path.of(args[1]),
              directory -> latency(directory, Integer.parseInt(args[2]), args[3], args[4]));
      case "idle" ->
          inOwnDirectory(
              Path.of(args[1]), directory -> idle(directory, Long.parseLong(args[2]), args[3]));
      case "probe" -> inOwnDirectory(Path.of(args[1]), directory -> Probe.run(directory, args[2]));
      case "watch" -> watch(Path.of(args[1]), Long.parseLong(args[2]), args[3]);
      default -> throw new IllegalArgumentException(args[0]);
    }
    System.exit(0); // Whatever threads a mechanism left behind.
  }

  static List<Supplier<Detector>> all() {
    List<Supplier<Detector>> all =
        new ArrayList<>(
            List.of(
                () -> new PollingDetector(250),
                () -> new PollingDetector(1000),
                () -> new PollingDetector(2000),
                () -> new PollingDetector(LONGEST_INTERVAL),
                () -> new WatchServiceDetector(false),
                () -> new WatchServiceDetector(true),
                () -> new FsEventsDetector(0),
                () -> new FsEventsDetector(50),
                () -> new FsEventsDetector(500),
                () -> new FsEventsHintDetector(0),
                () -> new FsEventsHintDetector(50),
                () -> new KqueueDetector(false),
                () -> new KqueueDetector(true)));
    all.addAll(LIBRARY);
    return all;
  }

  static List<Record> start(Path directory, String selection) throws Exception {
    Set<String> wanted = Set.of(selection.split(","));
    List<Record> records = new ArrayList<>();
    for (Supplier<Detector> supplier : all()) {
      Detector detector = supplier.get();
      if (selection.equals("all") || wanted.contains(detector.name())) {
        Record record = new Record(detector);
        detector.start(directory, record);
        records.add(record);
      }
    }
    Thread.sleep(1500); // Whatever a mechanism still reports about the set-up.
    return records;
  }

  // ---------------------------------------------------------------- latency

  private static void latency(Path base, int repetitions, String scenarios, String mechanisms)
      throws Exception {
    System.out.printf(
        "%n%-12s %-17s %5s %6s %8s %8s %8s %6s %7s %6s %s%n",
        "scenario",
        "mechanism",
        "n",
        "missed",
        "median",
        "p95",
        "max",
        "early",
        "ev/chg",
        "other",
        "names file");
    for (String scenario : scenarios.equals("all") ? SCENARIOS : List.of(scenarios.split(","))) {
      if (!available(scenario)) {
        System.out.printf("%-12s skipped: program not found%n", scenario);
        continue;
      }
      Path directory = Files.createDirectory(base.resolve(scenario));
      populate(directory, FILES);
      if (scenario.equals("git")) {
        prepareGit(directory);
      }
      List<Record> records = start(directory, mechanisms);
      Map<Record, Tally> tallies = new java.util.LinkedHashMap<>();
      records.forEach(record -> tallies.put(record, new Tally()));
      double longestOperation = 0;
      for (int i = -WARM_UP; i < repetitions; i++) {
        Thread.sleep(300 + RANDOM.nextLong(LONGEST_INTERVAL)); // Random phase for the timers.
        int[] marks = records.stream().mapToInt(Record::size).toArray();
        long before = System.nanoTime();
        List<Change> changes = operate(scenario, directory, i + WARM_UP);
        double took = (System.nanoTime() - before) / 1e6;
        await(records, marks, changes);
        Thread.sleep(SETTLE); // Duplicates.
        if (i >= 0) {
          longestOperation = Math.max(longestOperation, took);
          int index = 0;
          for (Record record : records) {
            account(tallies.get(record), record.from(marks[index++]), changes, directory);
          }
        }
      }
      tallies.forEach((record, tally) -> print(scenario, record.detector.name(), tally));
      System.out.printf("%-12s longest operation %.0f ms%n%n", scenario, longestOperation);
      for (Record record : records) {
        record.detector.close();
      }
    }
  }

  private static void await(List<Record> records, int[] marks, List<Change> changes)
      throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT);
    while (System.nanoTime() < deadline) {
      boolean complete = true;
      for (int i = 0; i < marks.length; i++) {
        // kqueue on the directory alone cannot see writes in place: do not wait for it.
        if (!records.get(i).detector.name().equals("kqueue-dir")) {
          List<Event> events = records.get(i).from(marks[i]);
          complete &= changes.stream().allMatch(change -> first(events, change) != null);
        }
      }
      if (complete) {
        return;
      }
      Thread.sleep(20);
    }
  }

  /** The first notification of the change that came after the change was complete. */
  private static Event first(List<Event> events, Change change) {
    for (Event event : events) {
      if ((event.name() == null || event.name().equals(change.name()))
          && event.time(change) >= change.time()) {
        return event;
      }
    }
    return null;
  }

  private static void account(Tally tally, List<Event> events, List<Change> changes, Path directory)
      throws IOException {
    Set<String> names = new HashSet<>();
    for (Change change : changes) {
      names.add(change.name());
      tally.changes++;
      Event event = first(events, change);
      if (event == null) {
        tally.missed++;
      } else {
        tally.latencies.add((event.time(change) - change.time()) / 1e6);
        tally.identifies &= event.name() != null;
        if (!change.wallClock() && Files.exists(directory.resolve(change.name()))) {
          // The same latency against the modification time, to compare the two clocks.
          tally.biases.add(
              (event.wall() - modified(directory.resolve(change.name()))) / 1e6
                  - (event.nano() - change.time()) / 1e6);
        }
      }
      for (Event e : events) {
        if (change.name().equals(e.name()) && e.time(change) < change.time()) {
          tally.early++;
        }
      }
    }
    for (Event event : events) {
      if (event.name() == null || names.contains(event.name())) {
        tally.matching++;
      } else {
        tally.other++;
      }
    }
  }

  private static void print(String scenario, String mechanism, Tally tally) {
    List<Double> sorted = tally.latencies.stream().sorted().toList();
    String clocks =
        scenario.equals("write") && !tally.biases.isEmpty()
            ? String.format(
                "  mtime clock %+.2f ms", percentile(tally.biases.stream().sorted().toList(), 0.5))
            : "";
    System.out.printf(
        "%-12s %-17s %5d %6d %8.1f %8.1f %8.1f %6d %7.2f %6d %s%s%n",
        scenario,
        mechanism,
        tally.changes,
        tally.missed,
        percentile(sorted, 0.5),
        percentile(sorted, 0.95),
        percentile(sorted, 1),
        tally.early,
        (double) tally.matching / tally.changes,
        tally.other,
        sorted.isEmpty() ? "-" : tally.identifies ? "yes" : "no",
        clocks);
  }

  /** Nearest-rank percentile. */
  private static double percentile(List<Double> sorted, double rank) {
    return sorted.isEmpty()
        ? Double.NaN
        : sorted.get(Math.max(0, (int) Math.ceil(rank * sorted.size()) - 1));
  }

  // ---------------------------------------------------------------- operations

  private static List<Change> operate(String scenario, Path directory, int turn) throws Exception {
    String name = name(turn % FILES);
    Path file = directory.resolve(name);
    switch (scenario) {
      case "write" -> {
        byte[] text = text(turn);
        long time = System.nanoTime();
        Files.write(file, text);
        return List.of(new Change(name, time, false));
      }
      case "rename" -> {
        Path temporary = directory.resolve("." + name + ".tmp");
        Files.write(temporary, text(turn));
        long time = System.nanoTime();
        Files.move(
            temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        return List.of(new Change(name, time, false));
      }
      case "emacs-first", "emacs-next" -> {
        emacs(file, scenario.equals("emacs-next"), true);
        return List.of(new Change(name, modified(file), true));
      }
      case "git" -> {
        git(directory, "checkout", "-q", "--detach", turn % 2 == 0 ? "spike-b" : "spike-a");
        List<Change> changes = new ArrayList<>();
        for (int i = 0; i < FILES; i += 10) {
          changes.add(new Change(name(i), modified(directory.resolve(name(i))), true));
        }
        return changes;
      }
      case "create" -> {
        String created = "new-" + turn + ".txt";
        byte[] text = text(turn);
        long time = System.nanoTime();
        Files.write(directory.resolve(created), text);
        return List.of(new Change(created, time, false));
      }
      case "delete" -> {
        long time = System.nanoTime();
        Files.delete(file);
        return List.of(new Change(name, time, false));
      }
      case "burst" -> {
        List<Change> changes = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
          String each = name((turn + i) % FILES);
          byte[] text = text(turn + i);
          changes.add(new Change(each, System.nanoTime(), false));
          Files.write(directory.resolve(each), text);
        }
        return changes;
      }
      default -> throw new IllegalArgumentException(scenario);
    }
  }

  /**
   * Saves the file from a batch Emacs with its default settings. With {@code twice}, it is saved
   * again two seconds later in the same session: only the first save of a session makes a backup.
   */
  static void emacs(Path file, boolean twice, boolean lockFiles) throws Exception {
    String edit = "(progn (goto-char (point-max)) (insert \"added line\\n\") (save-buffer))";
    List<String> command = new ArrayList<>(List.of("emacs", "-Q", "--batch"));
    if (!lockFiles) {
      command.addAll(List.of("--eval", "(setq create-lockfiles nil)"));
    }
    command.addAll(List.of(file.toString(), "--eval", edit));
    if (twice) {
      command.addAll(List.of("--eval", "(sleep-for 2)", "--eval", edit));
    }
    execute(file.getParent(), command);
  }

  private static void prepareGit(Path directory) throws Exception {
    git(directory, "init", "-q");
    git(directory, "add", ".");
    git(directory, "commit", "-q", "-m", "a");
    git(directory, "branch", "spike-a");
    for (int i = 0; i < FILES; i += 10) {
      Files.write(directory.resolve(name(i)), text(1000 + i));
    }
    git(directory, "commit", "-q", "-a", "-m", "b");
    git(directory, "branch", "spike-b");
    git(directory, "checkout", "-q", "--detach", "spike-a");
  }

  private static void git(Path directory, String... arguments) throws Exception {
    List<String> command =
        new ArrayList<>(
            List.of("git", "-c", "user.name=Spike", "-c", "user.email=spike@example.invalid"));
    command.addAll(List.of("-c", "core.hooksPath=/dev/null", "-c", "gc.auto=0"));
    command.addAll(Arrays.asList(arguments));
    execute(directory, command);
  }

  private static void execute(Path directory, List<String> command) throws Exception {
    ProcessBuilder builder =
        new ProcessBuilder(command)
            .directory(directory.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD);
    // Neither program may read or write the user's own configuration.
    builder.environment().put("HOME", System.getProperty("spike.home"));
    builder.environment().put("GIT_CONFIG_GLOBAL", "/dev/null");
    builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
    int status = builder.start().waitFor();
    if (status != 0) {
      throw new IllegalStateException(command.getFirst() + " exited with status " + status);
    }
  }

  static boolean available(String scenario) {
    String program = scenario.replaceAll("-.*", "");
    if (!program.equals("emacs") && !program.equals("git")) {
      return true;
    }
    return Arrays.stream(System.getenv("PATH").split(":"))
        .anyMatch(directory -> Files.isExecutable(Path.of(directory, program)));
  }

  // ---------------------------------------------------------------- changes made by others

  private static void watch(Path directory, long seconds, String mechanisms) throws Exception {
    List<Detector> detectors = new ArrayList<>();
    Set<String> wanted = Set.of(mechanisms.split(","));
    for (Supplier<Detector> supplier : all()) {
      Detector detector = supplier.get();
      if (mechanisms.equals("all") || wanted.contains(detector.name())) {
        detector.start(
            directory,
            (name, kind) ->
                System.out.printf(
                    "%s %-17s %s %s%n",
                    java.time.LocalTime.now(),
                    detector.name(),
                    name == null ? "(no name)" : name,
                    kind));
        detectors.add(detector);
      }
    }
    System.out.println("watching for " + seconds + " s");
    Thread.sleep(seconds * 1000);
    for (Detector detector : detectors) {
      detector.close();
    }
  }

  // ---------------------------------------------------------------- idle cost

  private static void idle(Path base, long seconds, String mechanism) throws Exception {
    populate(base, FILES);
    List<Record> records = start(base, mechanism);
    if (records.isEmpty() && !mechanism.equals("none")) {
      throw new IllegalArgumentException("unknown mechanism " + mechanism);
    }
    Thread.sleep(10_000); // Start-up work and first compilations.
    var system =
        (com.sun.management.UnixOperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    long cpu = system.getProcessCpuTime();
    Thread.sleep(seconds * 1000);
    double used = (system.getProcessCpuTime() - cpu) / 1e6;
    long pid = ProcessHandle.current().pid();
    long threads = lines("ps", "-M", "-p", "" + pid) - 1;
    long opened = lines("lsof", "-n", "-P", "-a", "-p", "" + pid, "-d", "0-99999") - 1;
    System.gc();
    long heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / 1024;
    Process ps = new ProcessBuilder("ps", "-o", "rss=", "-p", "" + pid).start();
    long resident =
        Long.parseLong(
            new String(ps.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip());
    System.out.printf(
        "%-17s %8.1f ms CPU in %d s = %.4f %% of one core; %d threads, %d descriptors,"
            + " heap %d KiB, resident %d MiB, events %d%n",
        mechanism,
        used,
        seconds,
        used / 10 / seconds,
        threads,
        opened,
        heap,
        resident / 1024,
        records.stream().mapToInt(Record::size).sum());
    for (Record record : records) {
      record.detector.close();
    }
  }

  private static long lines(String... command) throws IOException {
    Process process =
        new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
        .lines()
        .count();
  }

  // ---------------------------------------------------------------- files

  interface Body {
    void run(Path directory) throws Exception;
  }

  private static void inOwnDirectory(Path parent, Body body) throws Exception {
    Path directory =
        Files.createDirectory(
            parent
                .toAbsolutePath()
                .resolve("file-watching-spike-" + ProcessHandle.current().pid()));
    try {
      body.run(directory);
    } finally {
      deleteTree(directory);
    }
  }

  static void deleteTree(Path directory) throws IOException {
    Files.walkFileTree(
        directory,
        new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
              throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult postVisitDirectory(Path visited, IOException e)
              throws IOException {
            Files.delete(visited);
            return FileVisitResult.CONTINUE;
          }
        });
  }

  static void populate(Path directory, int count) throws IOException {
    for (int i = 0; i < count; i++) {
      Files.write(directory.resolve(name(i)), text(i));
    }
  }

  static String name(int index) {
    return String.format("note-%03d.txt", index);
  }

  /** Two to six kilobytes of invented text; the size depends on the seed. */
  static byte[] text(int seed) {
    StringBuilder text = new StringBuilder("revision " + seed + " " + System.nanoTime() + "\n");
    for (int i = 0; i < 60 + seed % 120; i++) {
      text.append("line ").append(i).append(" of an invented note\n");
    }
    return text.toString().getBytes(StandardCharsets.UTF_8);
  }

  static long modified(Path file) throws IOException {
    return Files.getLastModifiedTime(file).to(TimeUnit.NANOSECONDS);
  }

  static long wallNanos(Instant instant) {
    return TimeUnit.SECONDS.toNanos(instant.getEpochSecond()) + instant.getNano();
  }
}
