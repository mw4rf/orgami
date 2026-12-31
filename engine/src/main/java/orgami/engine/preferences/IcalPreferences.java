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
    int horizonDays) {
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
          366);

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
