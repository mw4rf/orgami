import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Mutation testing of the write gate and of the coordinator (plan/TESTING.md §6), by hand and by
 * program. From the root of the repository:
 *
 * <pre>java store/src/test/mutation/MutateGate.java [--coordinator] [--update] [name...]</pre>
 *
 * <p>{@code gate-mutants.txt} lists the mutants, or {@code coordinator-mutants.txt} with {@code
 * --coordinator}. Each replaces a string that must occur exactly once in one file. The program
 * applies one at a time, runs the tests of the subject, and restores the file. A mutant is killed
 * when a test fails. When it does not compile the entry is wrong, and it counts as not killed. The
 * exit code is 0 only if every mutant is killed. With {@code --update}, the list then names the
 * test that killed each.
 *
 * <p>It changes the sources while it runs: nothing else may build in this working tree. It does not
 * start if they differ from the last commit. When it is interrupted it restores the file; if it is
 * killed, {@code git checkout} the sources before anything else: a mutant may be left in them.
 */
final class MutateGate {
  /** What is mutated: the list of the mutants, and the tests that must kill them. */
  private enum Subject {
    GATE(
        "gate-mutants.txt",
        ":org-core:test",
        "--tests",
        "orgami.orgcore.edit.*",
        ":store:test",
        "--tests",
        "orgami.store.Gate*",
        "--tests",
        "orgami.store.PlanBytes*"),
    COORDINATOR(
        "coordinator-mutants.txt",
        ":store:test",
        "--tests",
        "orgami.store.WriteCoordinatorTest",
        "--tests",
        "orgami.store.SessionTest",
        "--tests",
        "orgami.store.External*",
        "--tests",
        "orgami.store.EmacsPolicyTest",
        "--tests",
        "orgami.store.EntryRefTest",
        "--tests",
        "orgami.store.InstanceLockTest",
        "--tests",
        "orgami.store.LockFilesTest",
        "--tests",
        "orgami.store.LogTest",
        "--tests",
        "orgami.store.RestorationTest",
        "--tests",
        "orgami.store.FileCommandsTest",
        "--tests",
        "orgami.store.CreationTimeTest",
        "--tests",
        "orgami.store.RealFileOpsTest");

    final Path list;
    final List<String> tests;

    Subject(String list, String... tests) {
      this.list = Path.of("store/src/test/mutation").resolve(list);
      this.tests = List.of(tests);
    }
  }

  private static final List<String> SOURCES =
      List.of("store/src/main/java", "org-core/src/main/java");
  private static final List<Path> RESULTS =
      List.of(
          Path.of("org-core/build/test-results/test"), Path.of("store/build/test-results/test"));
  private static final Pattern FAILED =
      Pattern.compile(
          "<testcase name=\"([^\"(]*)[^>]*classname=\"[^\"]*\\.([^\".]*)\"[^>]*>\\s*<failure");

  private record Mutant(String name, Path file, String old, String now, int killedByLine) {}

  /** The names of the tests that failed; nothing passed and nothing failed when it is broken. */
  private record Run(boolean passed, List<String> failed) {}

  public static void main(String[] arguments) throws Exception {
    boolean update = Arrays.asList(arguments).contains("--update");
    Subject subject =
        Arrays.asList(arguments).contains("--coordinator") ? Subject.COORDINATOR : Subject.GATE;
    List<String> names = Stream.of(arguments).filter(one -> !one.startsWith("--")).toList();
    List<String> lines = new ArrayList<>(Files.readAllLines(subject.list));
    List<Mutant> mutants =
        parse(lines).stream().filter(one -> names.isEmpty() || names.contains(one.name)).toList();
    requireCommitted();
    for (Mutant one : mutants) {
      String source = Files.readString(one.file);
      int at = source.indexOf(one.old);
      if (at < 0 || source.indexOf(one.old, at + 1) >= 0 || one.old.equals(one.now)) {
        throw new IllegalStateException(one.name + ": the string is not there exactly once");
      }
    }
    long started = System.nanoTime();
    if (!runTests(subject).passed) {
      throw new IllegalStateException("the tests fail without any mutant");
    }

    List<String> alive = new ArrayList<>();
    for (Mutant one : mutants) {
      String original = Files.readString(one.file);
      Run run;
      Thread restoring = new Thread(() -> restore(one.file, original));
      Runtime.getRuntime().addShutdownHook(restoring);
      try {
        Files.writeString(one.file, original.replace(one.old, one.now));
        run = runTests(subject);
      } finally {
        restore(one.file, original);
      }
      Runtime.getRuntime().removeShutdownHook(restoring);
      String verdict = run.passed ? "SURVIVED" : run.failed.isEmpty() ? "NOT RUN" : "killed";
      System.out.println(verdict + " " + one.name + ": " + run.failed.size() + " tests");
      if (run.failed.isEmpty()) {
        alive.add(one.name);
      }
      lines.set(one.killedByLine, "killed by " + describe(run.failed));
      if (update) {
        // Each time: a pass is long, and what it has found is not lost if it stops.
        Files.writeString(subject.list, String.join("\n", lines) + "\n");
      }
    }
    requireCommitted();
    System.out.println(mutants.size() + " mutants, not killed: " + alive);
    System.out.println(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) + " s");
    System.exit(alive.isEmpty() ? 0 : 1);
  }

  private static void restore(Path file, String original) {
    try {
      Files.writeString(file, original);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<Mutant> parse(List<String> lines) {
    List<Mutant> mutants = new ArrayList<>();
    for (int i = 0; i < lines.size(); i++) {
      if (lines.get(i).startsWith("mutant ")) {
        String[] head = lines.get(i).substring("mutant ".length()).split(" in ");
        mutants.add(
            new Mutant(
                head[0],
                Path.of(head[1]),
                unescape(lines.get(i + 1)),
                unescape(lines.get(i + 2)),
                i + 3));
      }
    }
    return mutants;
  }

  /** The string after the sign and a space; {@code \n} is a newline and two backslashes are one. */
  private static String unescape(String line) {
    return line.length() < 2
        ? ""
        : line.substring(2).replace("\\\\", "\0").replace("\\n", "\n").replace("\0", "\\");
  }

  /** The fixed cases say more than the generated ones, so they are named first. */
  private static String describe(List<String> failed) {
    if (failed.isEmpty()) {
      return "NOTHING";
    }
    String first =
        failed.stream().filter(one -> !one.contains("Property")).findFirst().orElse(failed.get(0));
    return failed.size() == 1 ? first : first + " and " + (failed.size() - 1) + " more";
  }

  private static void requireCommitted() throws Exception {
    List<String> command = new ArrayList<>(List.of("git", "diff", "--quiet", "HEAD", "--"));
    command.addAll(SOURCES);
    if (new ProcessBuilder(command).inheritIO().start().waitFor() != 0) {
      throw new IllegalStateException("the sources differ from the last commit");
    }
  }

  private static Run runTests(Subject subject) throws Exception {
    for (Path directory : RESULTS) {
      for (Path report : reports(directory)) {
        Files.delete(report);
      }
    }
    List<String> command = new ArrayList<>(List.of("./gradlew", "--console=plain", "--continue"));
    command.addAll(subject.tests);
    ProcessBuilder builder = new ProcessBuilder(command);
    // Nothing may appear on the screen (AGENTS.md §2 rule 8).
    builder.environment().put("JAVA_TOOL_OPTIONS", "-Dglass.platform=headless -Dprism.order=sw");
    Process process =
        builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    process.getOutputStream().close();
    if (!process.waitFor(20, TimeUnit.MINUTES)) {
      // The daemon may still be building: going on would mix two mutants.
      process.destroy();
      throw new IllegalStateException("no end after twenty minutes; look at the last mutant");
    }
    List<String> failed = new ArrayList<>();
    for (Path directory : RESULTS) {
      for (Path report : reports(directory)) {
        Matcher matcher = FAILED.matcher(Files.readString(report));
        while (matcher.find()) {
          failed.add(matcher.group(2) + "." + matcher.group(1));
        }
      }
    }
    return new Run(process.exitValue() == 0, failed);
  }

  private static List<Path> reports(Path directory) throws IOException {
    if (!Files.isDirectory(directory)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(directory)) {
      List<Path> found =
          new ArrayList<>(files.filter(file -> file.toString().endsWith(".xml")).toList());
      Collections.sort(found);
      return found;
    }
  }
}
