package orgami.engine.reminders;

import java.time.LocalDateTime;
import java.util.Objects;
import orgami.engine.index.EntryInfo;

/**
 * An entry to announce at a time.
 *
 * @param entry of the files that the schedule was computed from; its file has the path
 * @param id what is announced, and by which rule
 * @param due when to announce it. As every time of Org it has no time zone: on a day of clock
 *     change it may not exist or exist twice, and the caller decides ({@link LocalDateTime#atZone}
 *     takes the later time, or the first one).
 */
public record Reminder(EntryInfo entry, ReminderId id, LocalDateTime due) {
  public Reminder {
    Objects.requireNonNull(entry);
    Objects.requireNonNull(id);
    Objects.requireNonNull(due);
  }

  /** Describes the times only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Reminder[due=" + due + ", id=" + id + "]";
  }
}
