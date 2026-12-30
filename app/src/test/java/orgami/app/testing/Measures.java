package orgami.app.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The figures of a test, in {@code app/build/measures/<name>.txt}, to be compared with those of
 * another run or of the application on a screen (plan/ARCHITECTURE.md §8). They depend on what else
 * the machine does, so a test asserts how much work is done and only prints how long it takes.
 */
public final class Measures {
  private static final Path FOLDER = Path.of("build", "measures");

  private final String name;
  private final List<String> lines = new ArrayList<>();

  public Measures(String name) {
    this.name = name;
    lines.add(
        String.format(
            Locale.ROOT,
            "machine: %s %s, %d processors, load average %.1f, Java %s, heap of %d MB",
            System.getProperty("os.name"),
            System.getProperty("os.arch"),
            Runtime.getRuntime().availableProcessors(),
            ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage(),
            Runtime.version(),
            Runtime.getRuntime().maxMemory() / (1024 * 1024)));
  }

  public void add(String what, Object figure) {
    lines.add(what + ": " + figure);
  }

  /** Adds durations in the order in which they were measured. */
  public void addMillis(String what, List<Double> millis) {
    add(
        what + " (ms)",
        String.join(
            ", ", millis.stream().map(one -> String.format(Locale.ROOT, "%.0f", one)).toList()));
  }

  public void write() {
    lines.forEach(line -> System.out.println("MEASURE " + name + ", " + line));
    try {
      Files.createDirectories(FOLDER);
      Files.write(FOLDER.resolve(name + ".txt"), lines);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
