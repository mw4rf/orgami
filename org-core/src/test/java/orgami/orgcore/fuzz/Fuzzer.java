package orgami.orgcore.fuzz;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Gives inputs to the targets and records those that break a property. Nothing it prints comes from
 * an input: an input is written to a file, and named by its hash and its length.
 *
 * <p>The input number {@code n} of a target is made from the seed {@code first seed + n}, so any of
 * them can be made again without those before it.
 */
final class Fuzzer {
  private static final long MINIMISE_NANOS = 60_000_000_000L;

  /** Enough to see that something is wrong, whatever the time left. */
  private static final int MAX_FINDINGS = 20;

  /**
   * @param property what does not hold; for an exception, its class and where it was thrown
   * @param file the minimised input
   */
  record Finding(
      String target, String property, long inputSeed, int length, String sha256, Path file) {}

  /** What is being checked now, for whoever watches that it ends. */
  record Current(FuzzTarget target, long inputSeed, String input, long startNanos) {}

  private static final class Progress {
    private final FuzzTarget target;
    private long inputs;
    private long characters;
    private long nanos;

    private Progress(FuzzTarget target) {
      this.target = target;
    }
  }

  private final List<Progress> targets;
  private final long firstSeed;
  private final Path directory;
  private final PrintStream out;
  private final Set<String> known = new HashSet<>();
  private final List<Finding> findings = new ArrayList<>();
  private volatile Current current;

  Fuzzer(List<FuzzTarget> targets, long firstSeed, Path directory, PrintStream out) {
    this.targets = targets.stream().map(Progress::new).toList();
    this.firstSeed = firstSeed;
    this.directory = directory;
    this.out = out;
  }

  /** Runs one input of each target, then more until the time is over, shared between them. */
  List<Finding> runFor(long nanos) {
    long start = System.nanoTime();
    targets.forEach(this::next);
    while (System.nanoTime() - start < nanos && findings.size() < MAX_FINDINGS) {
      Progress least = targets.getFirst();
      for (Progress progress : targets) {
        least = progress.nanos < least.nanos ? progress : least;
      }
      next(least);
    }
    return findings;
  }

  /** Runs a number of inputs of each target. */
  List<Finding> runInputs(int count) {
    for (int i = 0; i < count && findings.size() < MAX_FINDINGS; i++) {
      targets.forEach(this::next);
    }
    return findings;
  }

  List<Finding> findings() {
    return findings;
  }

  Optional<Current> current() {
    return Optional.ofNullable(current);
  }

  private void next(Progress progress) {
    FuzzTarget target = progress.target;
    long seed = firstSeed + progress.inputs;
    long start = System.nanoTime();
    String input = target.input(seed);
    current = new Current(target, seed, input, start);
    Optional<String> broken = brokenProperty(target, input);
    current = null;
    progress.inputs++;
    progress.characters += input.length();
    if (broken.isPresent() && known.add(target.name() + ": " + broken.get())) {
      String property = broken.get();
      String smallest =
          Minimiser.minimise(
              input, text -> brokenProperty(target, text).equals(broken), MINIMISE_NANOS);
      report(target, property, seed, smallest);
    }
    progress.nanos += System.nanoTime() - start;
  }

  /** Returns the property that an input breaks, without anything of the input. */
  static Optional<String> brokenProperty(FuzzTarget target, String input) {
    try {
      target.check().accept(input);
      return Optional.empty();
    } catch (PropertyViolation e) {
      return Optional.of(e.property());
    } catch (RuntimeException | StackOverflowError | AssertionError e) {
      // The message may quote the input.
      return Optional.of(e.getClass().getName() + where(e));
    }
  }

  /** Names the first method of ours; the depth of a stack overflow makes its place meaningless. */
  private static String where(Throwable e) {
    if (e instanceof StackOverflowError) {
      return "";
    }
    for (StackTraceElement element : e.getStackTrace()) {
      if (element.getClassName().startsWith("orgami.")) {
        return " at " + element.getClassName() + "." + element.getMethodName();
      }
    }
    return "";
  }

  /** Writes an input to a file and says where it is. */
  Finding report(FuzzTarget target, String property, long inputSeed, String input) {
    byte[] bytes = target.encode(input);
    String hash = sha256(bytes);
    String suffix = target.bytes() ? ".bytes" : ".utf-16be";
    Path file = directory.resolve(target.name() + "-" + hash.substring(0, 16) + suffix);
    try {
      Files.createDirectories(directory);
      Files.write(file, bytes);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Finding finding = new Finding(target.name(), property, inputSeed, input.length(), hash, file);
    findings.add(finding);
    out.println("FINDING " + target.name() + ": " + property);
    out.println("  length " + input.length() + ", sha256 " + hash);
    out.println("  file " + file);
    out.println(
        "  again: ./og fuzz --minutes 0 --target " + target.name() + " --seed " + inputSeed);
    return finding;
  }

  void printProgress() {
    for (Progress progress : targets) {
      out.printf(
          Locale.ROOT,
          "%-9s %,12d inputs %,15d characters %8.1f s%n",
          progress.target.name(),
          progress.inputs,
          progress.characters,
          progress.nanos / 1e9);
    }
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java platform has SHA-256", e);
    }
  }
}
