package orgami.app.session;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import orgami.store.ChangeDetector;

/**
 * What a {@link Session} takes from the machine. Everything that a test must be able to replace is
 * here, first of all the places that it reads and writes.
 *
 * @param dataDirectory where {@code preferences.toml} is; made when something is written there
 * @param home what a leading {@code ~} stands for in the preferences
 * @param workspace a directory to open in place of those of the preferences, which are then never
 *     written
 * @param today asked again every minute, as the day may change while the application runs
 * @param loader runs the reading and the parsing; it must not use the JavaFX thread
 * @param timing how often to look for changes of other programs
 */
public record Environment(
    Path dataDirectory,
    Path home,
    Optional<Path> workspace,
    Supplier<LocalDate> today,
    Executor loader,
    ChangeDetector.Timing timing) {
  public Environment {
    dataDirectory = dataDirectory.toAbsolutePath().normalize();
    home = home.toAbsolutePath().normalize();
    workspace = workspace.map(path -> path.toAbsolutePath().normalize());
    Objects.requireNonNull(today);
    Objects.requireNonNull(loader);
    Objects.requireNonNull(timing);
  }

  /** Returns the environment of the application. */
  public static Environment of(Path dataDirectory, Path home, Optional<Path> workspace) {
    return new Environment(
        dataDirectory,
        home,
        workspace,
        LocalDate::now,
        Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() / 2),
            work -> Thread.ofPlatform().daemon().name("orgami-load").unstarted(work)),
        ChangeDetector.Timing.DEFAULT);
  }
}
