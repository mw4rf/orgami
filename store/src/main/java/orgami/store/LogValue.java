package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a line of the log, or a report for a bug, may say besides its fixed words: codes, numbers,
 * durations, names of classes, places in the program and hashes. There is no way to make one from a
 * text of a file, from a path as it is written, or from the message of an exception (AGENTS.md §2
 * rule 2). {@link #key} alone takes a text; a check of the repository lists its uses.
 */
public final class LogValue {
  private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._$-]{1,200}");
  private static final int HASH_DIGITS = 12;
  private static final int MAX_CAUSES = 5;
  private static final int MAX_FRAMES = 12;

  private final String text;

  private LogValue(String text) {
    this.text = text;
  }

  /** The name of a constant. */
  public static LogValue code(Enum<?> constant) {
    return new LogValue(constant.name());
  }

  /**
   * A key that the program itself has chosen, such as the name of an operation: letters, digits,
   * dots, hyphens, underscores and dollars. Anything else is replaced by a question mark. A single
   * word of a file has this form too, so the caller must know where the key comes from.
   */
  public static LogValue key(String key) {
    return new LogValue(KEY.matcher(key).matches() ? key : "?");
  }

  /** A count, an offset, a size, an exit code. */
  public static LogValue number(long number) {
    return new LogValue(Long.toString(number));
  }

  public static LogValue flag(boolean flag) {
    return new LogValue(Boolean.toString(flag));
  }

  public static LogValue duration(Duration duration) {
    return new LogValue(duration.toMillis() + " ms");
  }

  public static LogValue type(Class<?> type) {
    return new LogValue(type.getName());
  }

  /** The class of an exception and those of its causes, without their messages. */
  public static LogValue type(Throwable failure) {
    return new LogValue(
        causes(failure).stream().map(LogValue::describe).collect(Collectors.joining(" < ")));
  }

  /** The same, with the places in the program where each was thrown. */
  public static LogValue trace(Throwable failure) {
    return new LogValue(
        causes(failure).stream()
            .map(cause ->
                Stream.concat(
                        Stream.of(describe(cause)),
                        Stream.of(cause.getStackTrace())
                            .limit(MAX_FRAMES)
                            .map(frame ->
                                "at "
                                    + frame.getClassName()
                                    + "."
                                    + frame.getMethodName()
                                    + ":"
                                    + frame.getLineNumber()))
                    .collect(Collectors.joining(" ")))
            .collect(Collectors.joining(" < ")));
  }

  /**
   * Stands for a path: the first digits of the name that the backups of this file have. Who knows
   * the path can find it again; the hash does not tell it.
   */
  public static LogValue hash(Path path) {
    byte[] name = path.toString().getBytes(StandardCharsets.UTF_8);
    return new LogValue("#" + Fingerprint.of(name).sha256().substring(0, HASH_DIGITS));
  }

  /** Values that say one thing together. */
  public static LogValue words(LogValue... values) {
    return joined(List.of(values), " ");
  }

  /** Values of the same kind. */
  public static LogValue list(List<LogValue> values) {
    return joined(values, ", ");
  }

  private static LogValue joined(List<LogValue> values, String separator) {
    return new LogValue(
        values.stream().map(LogValue::toString).collect(Collectors.joining(separator)));
  }

  private static List<Throwable> causes(Throwable failure) {
    List<Throwable> causes = new ArrayList<>();
    for (Throwable at = failure; at != null && causes.size() < MAX_CAUSES; at = at.getCause()) {
      causes.add(at);
    }
    return causes;
  }

  private static String describe(Throwable failure) {
    String type = failure.getClass().getName();
    return failure instanceof FileOpsException refused ? type + " " + refused.kind() : type;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof LogValue value && value.text.equals(text);
  }

  @Override
  public int hashCode() {
    return text.hashCode();
  }

  /** The text that the log shows, on one line. */
  @Override
  public String toString() {
    return text;
  }
}
