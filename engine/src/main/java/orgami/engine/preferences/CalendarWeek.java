package orgami.engine.preferences;

/**
 * Section {@code calendar.week}: the week and the days of the calendar.
 *
 * @param style whether the days stand side by side or below each other
 * @param startsOn which day is the first of the week
 * @param showWeekends whether the days of {@code calendar.weekend_days} are there
 */
public record CalendarWeek(Style style, StartsOn startsOn, boolean showWeekends) {
  public static final CalendarWeek DEFAULTS =
      new CalendarWeek(Style.LAYOUT, StartsOn.WEEK_START, true);

  /** How the days are placed. */
  public enum Style implements PreferenceWord {
    /** As the layout of the window has them. */
    LAYOUT("layout"),
    /** A column for each day, the hours downwards. */
    COLUMNS("columns"),
    /** A line for each day, the hours from left to right. */
    LINES("lines");

    private final String word;

    Style(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Which day a week starts on. */
  public enum StartsOn implements PreferenceWord {
    /** The day of {@code agenda.week_start}. */
    WEEK_START("week-start"),
    /** The day of the week that today is. */
    TODAY("today");

    private final String word;

    StartsOn(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
