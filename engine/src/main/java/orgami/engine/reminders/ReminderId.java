package orgami.engine.reminders;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.preferences.ReminderPreferences.LeadTime;

/**
 * What makes a reminder the same one in the schedules of two states of the files. An entry that is
 * rescheduled has other identities: the ones that are gone are to be withdrawn, the new ones to be
 * planned. The time when it is due is not part of it, as only {@code all_day_at} can change it
 * alone.
 *
 * @param entry names the entry, by {@link orgami.engine.ical.EntryIdentities}. It is the property
 *     {@code ID} or a digest of the place, so changes of the body, the keyword or the tags keep it,
 *     while without {@code ID} another title gives another name.
 * @param occurrence the date announced; at midnight if {@code wholeDay}
 * @param wholeDay whether the date has no time
 * @param rule the place of the rule in {@code Preferences.reminders}, from 0
 * @param lead the lead time of the rule; nothing if the date itself is announced
 */
public record ReminderId(
    String entry,
    Kind kind,
    LocalDateTime occurrence,
    boolean wholeDay,
    int rule,
    Optional<LeadTime> lead) {
  /** Which date of an entry is announced. */
  public enum Kind {
    SCHEDULED,
    DEADLINE,
    /** An active timestamp outside the planning line, or the first day of a range. */
    TIMESTAMP
  }

  public ReminderId {
    Objects.requireNonNull(entry);
    Objects.requireNonNull(kind);
    Objects.requireNonNull(occurrence);
    Objects.requireNonNull(lead);
  }

  /** Leaves out the entry, whose {@code ID} may be any text (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ReminderId[kind="
        + kind
        + ", occurrence="
        + occurrence
        + ", wholeDay="
        + wholeDay
        + ", rule="
        + rule
        + ", lead="
        + lead.map(time -> time.amount() + time.unit().word()).orElse("none")
        + "]";
  }
}
