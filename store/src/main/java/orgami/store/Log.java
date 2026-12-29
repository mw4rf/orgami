package orgami.store;

import java.lang.System.Logger.Level;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * How orgami logs. A line is a fixed message, written as a literal where it is logged, and {@link
 * LogValue}s that take the place of <code>{0}</code>, <code>{1}</code> and so on. Hence no line can
 * hold a text of the user's files, which a test of the repository checks as far as the compiler
 * does not.
 *
 * <p>Each line goes to the {@link System.Logger} of its class, that is to the console; from the
 * level {@code INFO} on, it also goes to the {@link Sink} of the application, if there is one.
 */
public final class Log {
  /** Receives the lines of the whole application, on any thread. */
  public interface Sink {
    /**
     * Takes a line. Must return at once: the JavaFX Application Thread logs too.
     *
     * @param source name of the class that logs
     */
    void accept(Level level, String source, String message);

    /** Returns the last lines that it still has, the latest last, away from the caller's thread. */
    default CompletableFuture<List<String>> tail(int count) {
      return CompletableFuture.completedFuture(List.of());
    }
  }

  private static final AtomicReference<Optional<Sink>> SINK =
      new AtomicReference<>(Optional.empty());

  private final String source;
  private final System.Logger console;

  private Log(String source) {
    this.source = source;
    this.console = System.getLogger(source);
  }

  /** The log of a class. */
  public static Log of(Class<?> source) {
    return new Log(source.getName());
  }

  /** Sets where the lines go besides the console, in place of what was set before. */
  public static void sendTo(Optional<Sink> sink) {
    SINK.set(sink);
  }

  /** Returns the last lines that the sink still has, the latest last; none if there is no sink. */
  public static CompletableFuture<List<String>> tail(int count) {
    return SINK.get()
        .map(sink -> sink.tail(count))
        .orElseGet(() -> CompletableFuture.completedFuture(List.of()));
  }

  /** A defect. */
  public void error(String message, LogValue... values) {
    log(Level.ERROR, message, values);
  }

  /** Something that did not take place, or not for certain. */
  public void warning(String message, LogValue... values) {
    log(Level.WARNING, message, values);
  }

  public void info(String message, LogValue... values) {
    log(Level.INFO, message, values);
  }

  /** What goes well. For the console alone, and only if it is asked for. */
  public void debug(String message, LogValue... values) {
    log(Level.DEBUG, message, values);
  }

  private void log(Level level, String message, LogValue... values) {
    Optional<Sink> sink = level.compareTo(Level.INFO) >= 0 ? SINK.get() : Optional.empty();
    if (sink.isEmpty() && !console.isLoggable(level)) {
      return;
    }
    String text = message;
    for (int i = 0; i < values.length; i++) {
      // No value has a brace, so none is taken for a place.
      text = text.replace("{" + i + "}", values[i].toString());
    }
    console.log(level, source + ": " + text);
    if (sink.isPresent()) {
      sink.get().accept(level, source, text);
    }
  }
}
