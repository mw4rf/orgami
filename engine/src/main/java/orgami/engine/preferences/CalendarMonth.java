package orgami.engine.preferences;

/**
 * Section {@code calendar.month}: the month of the calendar.
 *
 * @param weekNumbers whether the numbers of the weeks stand beside them
 * @param weeks how many weeks are shown
 * @param showEndTime whether an entry shows the time of its end
 * @param otherMonths what becomes of the days before and after the month
 * @param clickOpensDay whether a click on the number of a day opens the day
 * @param showWeekends whether the days of {@code calendar.weekend_days} have a column
 */
public record CalendarMonth(
    boolean weekNumbers,
    Weeks weeks,
    boolean showEndTime,
    OtherMonths otherMonths,
    boolean clickOpensDay,
    boolean showWeekends) {
  public static final CalendarMonth DEFAULTS =
      new CalendarMonth(true, Weeks.SIX, false, OtherMonths.PALE, true, true);

  /** How many weeks a month shows. */
  public enum Weeks implements PreferenceWord {
    /** Always six, so that every month has the same size. */
    SIX("six"),
    /** Those that have a day of the month. */
    NEEDED("needed");

    private final String word;

    Weeks(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What becomes of the days of the other months. */
  public enum OtherMonths implements PreferenceWord {
    /** They are there, but pale. */
    PALE("pale"),
    /** Their cells are empty. */
    HIDDEN("hidden");

    private final String word;

    OtherMonths(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
