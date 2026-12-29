package orgami.engine.clock;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Clock;

/**
 * The minutes clocked on each entry of a file, as {@code org-clock-sum} counts them for a clock
 * table.
 *
 * <p>A line with two timestamps counts for the time between them, whatever duration is written
 * after them, and only for the part of it in the period. One with a duration alone counts in every
 * period, since it has no date. A clock that runs, a timestamp without time of day, and an end
 * before the start count for nothing.
 *
 * <p>The times of a file have no time zone: an hour that a change to or from summer time skips or
 * repeats is not seen, where Emacs takes the time zone of the computer.
 */
public final class ClockedTime {
  private final long[] own;
  private final long[] total;

  private ClockedTime(long[] own, long[] total) {
    this.own = own;
    this.total = total;
  }

  /**
   * A period of time.
   *
   * @param end the first moment after it
   */
  public record Period(LocalDateTime start, LocalDateTime end) {
    /**
     * @throws IllegalArgumentException if it ends before it starts
     */
    public Period {
      Objects.requireNonNull(start);
      if (end.isBefore(start)) {
        throw new IllegalArgumentException("a period that ends before it starts");
      }
    }

    /**
     * Returns the whole days from one to another, both included. {@link LocalDate#MIN} and {@link
     * LocalDate#MAX} are no limit.
     */
    public static Period ofDays(LocalDate first, LocalDate last) {
      return new Period(
          first.atStartOfDay(),
          last.equals(LocalDate.MAX) ? LocalDateTime.MAX : last.plusDays(1).atStartOfDay());
    }
  }

  /** Counts everything. */
  public static ClockedTime of(FileOutline file) {
    return of(file, Optional.empty());
  }

  /** Counts what is in a period. */
  public static ClockedTime of(FileOutline file, Period period) {
    return of(file, Optional.of(period));
  }

  private static ClockedTime of(FileOutline file, Optional<Period> period) {
    List<EntryInfo> entries = file.entries();
    long[] own = new long[entries.size()];
    long[] total = new long[own.length];
    // The children of an entry come after it, and before the next one of its level.
    for (int i = own.length - 1; i >= 0; i--) {
      own[i] = of(entries.get(i), period);
      total[i] = own[i];
      int level = entries.get(i).entry().level();
      int child = i + 1;
      while (child < own.length && entries.get(child).entry().level() > level) {
        total[i] += own[child];
        child++;
      }
    }
    return new ClockedTime(own, total);
  }

  /**
   * Returns the minutes of the own text of one entry, without those that it contains.
   *
   * @param period nothing to count everything
   */
  public static long of(EntryInfo entry, Optional<Period> period) {
    SourceText source = entry.file().document().source();
    long minutes = 0;
    for (Clock clock : RunningClocks.clocks(entry)) {
      minutes += minutes(clock, source, period);
    }
    return minutes;
  }

  /**
   * Returns the minutes of the own text of an entry.
   *
   * @param entry its place in {@code Document.allEntries}
   */
  public long own(int entry) {
    return own[entry];
  }

  /** Returns the minutes of an entry and of all those that it contains. */
  public long withChildren(int entry) {
    return total[entry];
  }

  /** Returns the minutes of the file. */
  public long ofFile() {
    long sum = 0;
    for (long minutes : own) {
      sum += minutes;
    }
    return sum;
  }

  private static long minutes(Clock clock, SourceText source, Optional<Period> period) {
    if (clock.timestamp().isEmpty()) {
      return clock.writtenDuration(source).map(Duration::toMinutes).orElse(0L);
    }
    Optional<LocalDateTime> start = clock.start().flatMap(ClockedTime::time);
    Optional<LocalDateTime> end = clock.end().flatMap(ClockedTime::time);
    if (start.isEmpty() || end.isEmpty()) {
      return 0;
    }
    LocalDateTime from =
        period.map(Period::start).filter(start.get()::isBefore).orElse(start.get());
    LocalDateTime to = period.map(Period::end).filter(end.get()::isAfter).orElse(end.get());
    return Math.max(0, Duration.between(from, to).toMinutes());
  }

  /** Emacs reads {@code 2024-02-30} as the first of March, and 25:00 as one in the morning. */
  private static Optional<LocalDateTime> time(DateStamp stamp) {
    return stamp
        .start()
        .map(time ->
            LocalDate.of(stamp.date().year(), 1, 1)
                .plusMonths(stamp.date().month() - 1L)
                .plusDays(stamp.date().day() - 1L)
                .atStartOfDay()
                .plusMinutes(time.toMinutes()));
  }
}
