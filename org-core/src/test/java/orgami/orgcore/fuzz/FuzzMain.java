package orgami.orgcore.fuzz;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * The command {@code ./og fuzz}. Its exit status is 0 without a finding, 1 with one, 2 when the
 * arguments are wrong.
 */
public final class FuzzMain {
  private static final String DIRECTORY_PROPERTY = "orgami.fuzz.directory";

  /** No input needs more than a few seconds; whatever is still running then does not end. */
  private static final long HANG_NANOS = TimeUnit.MINUTES.toNanos(3);

  private static final long PROGRESS_NANOS = TimeUnit.MINUTES.toNanos(10);

  /** The arguments of the command; a number alone is the number of minutes. */
  record Options(double minutes, long seed, List<FuzzTarget> targets) {
    static Options parse(List<String> arguments, long defaultSeed) {
      double minutes = 10;
      long seed = defaultSeed;
      List<FuzzTarget> targets = FuzzTarget.all();
      for (int i = 0; i < arguments.size(); i++) {
        String argument = arguments.get(i);
        if (!argument.startsWith("--")) {
          minutes = minutes(argument);
          continue;
        }
        if (++i == arguments.size()) {
          throw new IllegalArgumentException(argument + " needs a value");
        }
        String value = arguments.get(i);
        switch (argument) {
          case "--minutes" -> minutes = minutes(value);
          case "--seed" -> seed = Long.parseLong(value);
          case "--target" -> {
            if (!value.equals("all")) {
              targets =
                  List.of(
                      FuzzTarget.named(value)
                          .orElseThrow(
                              () -> new IllegalArgumentException("no such target: " + value)));
            }
          }
          default -> throw new IllegalArgumentException("unknown option: " + argument);
        }
      }
      return new Options(minutes, seed, targets);
    }

    private static double minutes(String value) {
      double minutes = Double.parseDouble(value);
      if (!(minutes >= 0 && minutes <= 100_000)) {
        throw new IllegalArgumentException("not a number of minutes: " + value);
      }
      return minutes;
    }
  }

  private FuzzMain() {}

  public static void main(String[] arguments) throws InterruptedException {
    Path directory = Path.of(System.getProperty(DIRECTORY_PROPERTY, "build/fuzz"));
    long seed = System.currentTimeMillis();
    System.exit(run(List.of(arguments), seed, directory, System.out, System.err));
  }

  static int run(
      List<String> arguments, long defaultSeed, Path directory, PrintStream out, PrintStream err)
      throws InterruptedException {
    Options options;
    try {
      options = Options.parse(arguments, defaultSeed);
    } catch (IllegalArgumentException e) {
      err.println("fuzz: " + e.getMessage());
      err.println(
          "usage: ./og fuzz [--minutes N] [--seed S] [--target parser|inline|timestamp|diary|codec|all]");
      return 2;
    }
    out.println("seed " + options.seed());
    Fuzzer fuzzer = new Fuzzer(options.targets(), options.seed(), directory, out);
    long nanos = (long) (options.minutes() * TimeUnit.MINUTES.toNanos(1));
    Throwable[] failure = new Throwable[1];
    Thread worker = new Thread(() -> fuzzer.runFor(nanos), "fuzz");
    worker.setDaemon(true);
    worker.setUncaughtExceptionHandler((_, e) -> failure[0] = e);
    worker.start();
    long lastProgress = System.nanoTime();
    while (!worker.join(Duration.ofSeconds(1))) {
      Optional<Fuzzer.Current> running = fuzzer.current();
      if (running.isPresent() && System.nanoTime() - running.get().startNanos() > HANG_NANOS) {
        Fuzzer.Current input = running.get();
        fuzzer.report(
            input.target(), "does not end, not minimised", input.inputSeed(), input.input());
        return 1;
      }
      if (System.nanoTime() - lastProgress > PROGRESS_NANOS) {
        lastProgress = System.nanoTime();
        fuzzer.printProgress();
      }
    }
    if (failure[0] != null) {
      err.println("fuzz: stopped by " + failure[0].getClass().getName());
      return 1;
    }
    fuzzer.printProgress();
    int findings = fuzzer.findings().size();
    out.println(findings == 0 ? "no finding" : findings + " finding(s)");
    return findings == 0 ? 0 : 1;
  }
}
