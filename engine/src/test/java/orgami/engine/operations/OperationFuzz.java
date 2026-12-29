package orgami.engine.operations;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The command {@code ./og fuzz --target operations}. Its exit status is 0 without a finding, 1 with
 * one, 2 when the arguments are wrong.
 */
public final class OperationFuzz {
  /** No operation needs more than a moment; whatever is still running then does not end. */
  private static final long HANG_NANOS = TimeUnit.MINUTES.toNanos(1);

  /** The arguments of the command; a number alone is the number of minutes. */
  private record Options(double minutes, long seed) {
    static Options parse(List<String> arguments, long defaultSeed) {
      double minutes = 10;
      long seed = defaultSeed;
      for (int i = 0; i < arguments.size(); i++) {
        String option = arguments.get(i).startsWith("--") ? arguments.get(i++) : "--minutes";
        if (i == arguments.size()) {
          throw new IllegalArgumentException(option + " needs a value");
        }
        String value = arguments.get(i);
        switch (option) {
          case "--minutes" -> minutes = Double.parseDouble(value);
          case "--seed" -> seed = Long.parseLong(value);
          case "--target" -> {
            if (!value.equals("operations")) {
              throw new IllegalArgumentException("no such target: " + value);
            }
          }
          default -> throw new IllegalArgumentException("unknown option: " + option);
        }
      }
      if (!(minutes >= 0 && minutes <= 100_000)) {
        throw new IllegalArgumentException("not a number of minutes: " + minutes);
      }
      return new Options(minutes, seed);
    }
  }

  /** Kept, or its level would go with it. */
  private static final Logger STORE = Logger.getLogger("orgami");

  private OperationFuzz() {}

  public static void main(String[] arguments) throws InterruptedException {
    // It would say each refusal, of which there are many.
    STORE.setLevel(Level.OFF);
    Path directory = Path.of(System.getProperty("orgami.fuzz.directory", "build/fuzz"));
    System.exit(
        run(
            List.of(arguments),
            System.currentTimeMillis(),
            Optional.of(directory),
            System.out,
            System.err));
  }

  static int run(
      List<String> arguments,
      long defaultSeed,
      Optional<Path> directory,
      PrintStream out,
      PrintStream err)
      throws InterruptedException {
    Options options;
    try {
      options = Options.parse(arguments, defaultSeed);
    } catch (IllegalArgumentException e) {
      err.println("fuzz: " + e.getMessage());
      err.println("usage: ./og fuzz --target operations [--minutes N] [--seed S]");
      return 2;
    }
    out.println("seed " + options.seed());
    OperationFuzzer fuzzer =
        new OperationFuzzer(OperationRegistry.FEATURES, FileChecks.ALL, directory, out);
    long nanos = (long) (options.minutes() * TimeUnit.MINUTES.toNanos(1));
    Throwable[] failure = new Throwable[1];
    Thread worker = new Thread(() -> fuzzer.runFor(options.seed(), nanos), "fuzz");
    worker.setDaemon(true);
    worker.setUncaughtExceptionHandler((_, e) -> failure[0] = e);
    worker.start();
    while (!worker.join(Duration.ofSeconds(1))) {
      Optional<OperationFuzzer.Current> running = fuzzer.current();
      if (running.isPresent() && System.nanoTime() - running.get().startNanos() > HANG_NANOS) {
        OperationFuzzer.Current now = running.get();
        fuzzer.report(
            new OperationFuzzer.Finding(
                now.feature(), now.sample(), "does not end", now.seed(), now.entry()),
            FuzzedFiles.input(now.seed()).text());
        return 1;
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
