package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code ical}: the calendar file orgami exports.
 *
 * @param output the file, never an Org file
 * @param include the query selecting the entries; not checked here
 * @param includeHolidays whether the holidays of the preferences are exported too
 * @param dates which dates of an entry become events
 * @param scheduledPrefix what is written before the title of the event of a scheduled date
 * @param deadlinePrefix the same for a deadline
 * @param categories what the categories of an event are, in this order
 * @param horizonDays how many days ahead the dates without an exact rule, and the holidays, are
 *     written one by one
 * @param alarmMinutes as {@code org-icalendar-alarm-time}: how long before its start an event with
 *     a time has an alarm; 0 for none
 * @param description as {@code org-icalendar-include-body}: whether an event has the text of its
 *     entry
 */
public record IcalPreferences(
    boolean enabled,
    String output,
    String include,
    boolean includeHolidays,
    List<DateKind> dates,
    String scheduledPrefix,
    String deadlinePrefix,
    List<Category> categories,
    int horizonDays,
    int alarmMinutes,
    boolean description) {
  /** The largest {@code alarmMinutes}: a week. */
  public static final int LONGEST_ALARM = 7 * 24 * 60;

  public static final IcalPreferences DEFAULTS =
      new IcalPreferences(
          false,
          "~/org/orgami.ics",
          "sched:any or dead:any",
          false,
          List.of(DateKind.values()),
          "",
          "",
          List.of(Category.TAGS),
          366,
          0,
          false);

  public IcalPreferences {
    dates = List.copyOf(dates);
    categories = List.copyOf(categories);
  }

  /** A kind of date of an entry. */
  public enum DateKind implements PreferenceWord {
    SCHEDULED("scheduled"),
    DEADLINE("deadline"),
    TIMESTAMP("timestamp"),
    /** The days of a line {@code %%(…)}. */
    DIARY("diary");

    private final String word;

    DateKind(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A source of the categories of an event. */
  public enum Category implements PreferenceWord {
    /** The tags of the entry, inherited ones included. */
    TAGS("tags"),
    /** The tags of its own headline. */
    OWN_TAGS("own-tags"),
    CATEGORY("category"),
    KEYWORD("keyword");

    private final String word;

    Category(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
