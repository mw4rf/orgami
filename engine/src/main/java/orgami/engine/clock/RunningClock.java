package orgami.engine.clock;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Objects;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.text.Span;

/**
 * A clock that was started and not stopped: a line {@code CLOCK: [2024-02-29 Thu 14:05]}.
 *
 * @param entry the entry in whose own text the line is
 * @param index the place of the entry in {@code Document.allEntries}
 * @param stamp where the timestamp is in the text of the file
 * @param start the time that it gives, without time zone, as the file does
 */
public record RunningClock(EntryInfo entry, int index, Span stamp, LocalDateTime start) {
  public RunningClock {
    Objects.requireNonNull(entry);
    Objects.requireNonNull(stamp);
    Objects.requireNonNull(start);
  }

  public Path file() {
    return entry.file().path();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "RunningClock[entry=" + index + "]";
  }
}
