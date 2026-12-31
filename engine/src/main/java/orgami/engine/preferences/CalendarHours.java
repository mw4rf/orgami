package orgami.engine.preferences;

/**
 * Section {@code calendar.hours}: the views of the calendar that have hours.
 *
 * @param openAt which hour is in sight when a period opens
 * @param shadeOutside whether the hours outside the day of {@code agenda.day_start_hour} and {@code
 *     agenda.day_end_hour} are shaded
 * @param showNow whether a line shows the time that it is
 * @param laneLines the most lines above the hours for the entries without a time
 * @param deadlines where the deadlines without a time are
 * @param maxColumns the most entries side by side at one time
 * @param onlyWorkingDay whether the hours outside that day are left out
 */
public record CalendarHours(
    OpenAt openAt,
    boolean shadeOutside,
    boolean showNow,
    int laneLines,
    Deadlines deadlines,
    int maxColumns,
    boolean onlyWorkingDay) {
  /** The most entries side by side that can be asked for. */
  public static final int MOST_COLUMNS = 8;

  /** The most lines above the hours that can be asked for. */
  public static final int MOST_LANE_LINES = 20;

  public static final CalendarHours DEFAULTS =
      new CalendarHours(OpenAt.DAY_START, true, true, 4, Deadlines.LANE, MOST_COLUMNS, false);

  /** Which hour is in sight when a period opens. */
  public enum OpenAt implements PreferenceWord {
    /** The start of the day of {@code agenda.day_start_hour}. */
    DAY_START("day-start"),
    /** The time that it is, if today is shown. */
    NOW("now");

    private final String word;

    OpenAt(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where the deadlines without a time are. */
  public enum Deadlines implements PreferenceWord {
    /** In a lane of their own. */
    LANE("lane"),
    /** Among the other entries without a time. */
    WITH_ALL_DAY("with-all-day");

    private final String word;

    Deadlines(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
