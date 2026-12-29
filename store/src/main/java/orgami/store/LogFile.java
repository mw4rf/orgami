package orgami.store;

import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * The log of the application in {@code logs/} of its directory (plan/ARCHITECTURE.md §9): {@code
 * orgami.log}, and before it {@code orgami.1.log} to {@code orgami.4.log}, the oldest last. When a
 * line would make the first one larger than a megabyte, each file takes the next name, and the
 * oldest is gone.
 *
 * <p>The files are written through {@link FileOps} like all others (rule A4), on a thread of their
 * own. They are not flushed to the drive: a power loss may take the last lines. A failure stops
 * nothing. It is said on the console, the first time only, and each later line is tried again.
 *
 * <p>Another instance of the application may use the same directory. Whole lines are appended, so
 * that both can be read; a line may be lost if both change the names at the same moment.
 */
public final class LogFile implements Log.Sink, AutoCloseable {
  /** How many files there are at most, the current one included. */
  static final int FILES = 5;

  /** In bytes, for each file. */
  static final int MAX_SIZE = 1_000_000;

  /** In characters; no line of the application comes near. */
  private static final int MAX_LINE = 8_000;

  private static final Pattern LINE_BREAK = Pattern.compile("\\R");

  private static final Duration LONGEST_END = Duration.ofSeconds(5);

  /** Whatever else is found in the files is not of this class, and is not shown. */
  private static final Pattern LINE =
      Pattern.compile(
          "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z (INFO|WARNING|ERROR) orgami\\.[\\w.$]+: .*");

  private static final System.Logger CONSOLE = System.getLogger(LogFile.class.getName());

  private final FileOps ops;
  private final Path directory;
  private final InstantSource clock;
  private final int maxSize;
  private final ExecutorService thread =
      Executors.newSingleThreadExecutor(
          work -> Thread.ofPlatform().daemon().name("orgami-log").unstarted(work));

  // Guarded by this.
  private boolean failed;

  /**
   * Describes the log. Nothing is read or made before the first line.
   *
   * @param directory where the files are, made with those above it when a line is written
   * @throws IllegalArgumentException if the path is not absolute
   */
  public LogFile(Path directory) {
    this(new RealFileOps(), directory, InstantSource.system(), MAX_SIZE);
  }

  LogFile(FileOps ops, Path directory, InstantSource clock, int maxSize) {
    if (!directory.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path: " + directory);
    }
    this.ops = ops;
    this.directory = directory;
    this.clock = clock;
    this.maxSize = maxSize;
  }

  @Override
  public void accept(Level level, String source, String message) {
    Instant time = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    String line = time + " " + level + " " + source + ": " + message;
    byte[] bytes = (oneLine(line) + "\n").getBytes(StandardCharsets.UTF_8);
    try {
      thread.execute(() -> write(bytes));
    } catch (RejectedExecutionException e) {
      // The application is ending: there is no window left to keep waiting.
      write(bytes);
    }
  }

  /** Cuts what is too long, between two characters, and puts a space for each line break. */
  private static String oneLine(String text) {
    String line = LINE_BREAK.matcher(text).replaceAll(" ");
    if (line.length() <= MAX_LINE) {
      return line;
    }
    int end = Character.isHighSurrogate(line.charAt(MAX_LINE - 1)) ? MAX_LINE - 1 : MAX_LINE;
    return line.substring(0, end);
  }

  /**
   * Returns the last lines, the latest last, once those logged before are written. A file that
   * cannot be read counts as empty.
   */
  @Override
  public CompletableFuture<List<String>> tail(int count) {
    try {
      return CompletableFuture.supplyAsync(() -> read(count), thread);
    } catch (RejectedExecutionException e) {
      return CompletableFuture.completedFuture(read(count));
    }
  }

  /**
   * Waits a moment for the lines that were logged. What is logged later is written on the caller's
   * thread.
   */
  @Override
  public void close() {
    thread.shutdown();
    try {
      thread.awaitTermination(LONGEST_END.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private Path file(int age) {
    return directory.resolve(age == 0 ? "orgami.log" : "orgami." + age + ".log");
  }

  private synchronized void write(byte[] line) {
    try {
      append(line);
    } catch (FileOpsException e) {
      if (!failed) {
        failed = true;
        CONSOLE.log(Level.WARNING, "The log cannot be written to its file: " + e.kind());
      }
    }
  }

  private void append(byte[] line) throws FileOpsException {
    Path current = file(0);
    boolean exists = true;
    try {
      if (ops.stat(current).size() + line.length > maxSize) {
        makeRoom();
        exists = false;
      }
    } catch (FileOpsException e) {
      if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
        throw e;
      }
      exists = false;
    }
    if (!exists) {
      ApplicationFile.createDirectories(ops, directory);
      try {
        ops.create(current);
      } catch (FileOpsException e) {
        // Another instance was faster.
        if (e.kind() != FileOpsException.Kind.ALREADY_EXISTS) {
          throw e;
        }
      }
    }
    ops.append(current, line);
  }

  /** Gives each file the name of the one before it; the oldest is replaced. */
  private void makeRoom() throws FileOpsException {
    for (int age = FILES - 1; age > 0; age--) {
      try {
        ops.move(file(age - 1), file(age));
      } catch (FileOpsException e) {
        if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
          throw e;
        }
      }
    }
  }

  private synchronized List<String> read(int count) {
    List<String> lines = new ArrayList<>();
    for (int age = 0; age < FILES && lines.size() < count; age++) {
      try {
        String text = new String(ops.read(file(age)), StandardCharsets.UTF_8);
        lines.addAll(0, text.lines().filter(line -> LINE.matcher(line).matches()).toList());
      } catch (FileOpsException e) {
        // Not there, or not to be read.
      }
    }
    return List.copyOf(lines.subList(Math.max(0, lines.size() - count), lines.size()));
  }
}
