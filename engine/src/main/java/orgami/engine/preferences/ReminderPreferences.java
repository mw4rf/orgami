package orgami.engine.preferences;

import java.time.LocalTime;
import java.util.List;

/**
 * An entry of {@code reminder}: which entries are announced, and when.
 *
 * @param query in the query language; not checked here
 * @param before how long before an entry with a time
 * @param allDayAt the time of day for entries with a date only
 * @param wholeDays whether entries with a date only are announced at all
 * @param dates which dates of an entry are announced
 */
public record ReminderPreferences(
    String query,
    List<LeadTime> before,
    LocalTime allDayAt,
    boolean wholeDays,
    List<DateKind> dates) {
  public ReminderPreferences {
    before = List.copyOf(before);
    dates = List.copyOf(dates);
  }

  /** A kind of date of an entry. */
  public enum DateKind implements PreferenceWord {
    SCHEDULED("scheduled"),
    DEADLINE("deadline"),
    TIMESTAMP("timestamp");

    private final String word;

    DateKind(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A duration such as {@code 2h}, in the units of Org durations. */
  public record LeadTime(int amount, Unit unit) {}

  /** The unit of a lead time. */
  public enum Unit implements PreferenceWord {
    MINUTE("min"),
    HOUR("h"),
    DAY("d"),
    WEEK("w");

    private final String word;

    Unit(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
