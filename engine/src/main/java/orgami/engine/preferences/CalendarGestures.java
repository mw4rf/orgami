package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code calendar.gestures}: what the mouse does in the calendar.
 *
 * @param dragStepMinutes how far apart the times are that a drag or a key gives, one of {@link
 *     #DRAG_STEPS}
 * @param fineStepMinutes the same with Shift, one of {@link #FINE_STEPS}
 * @param dragEntries whether the mouse moves entries and their edges
 * @param openWith what opens an entry
 * @param doubleClickCreates whether a double-click on an empty place starts an entry
 * @param newEntryWithEnd whether such an entry has an end
 * @param dropAddsEnd whether an entry without a time gets an end where it is dropped
 */
public record CalendarGestures(
    int dragStepMinutes,
    int fineStepMinutes,
    boolean dragEntries,
    OpenWith openWith,
    boolean doubleClickCreates,
    boolean newEntryWithEnd,
    boolean dropAddsEnd) {
  /** Divisors of an hour: every step starts at a full hour. */
  public static final List<Integer> DRAG_STEPS = List.of(5, 10, 15, 20, 30, 60);

  /** Divisors of an hour too. */
  public static final List<Integer> FINE_STEPS = List.of(1, 5, 10, 15);

  public static final CalendarGestures DEFAULTS =
      new CalendarGestures(15, 5, true, OpenWith.DOUBLE_CLICK, true, false, true);

  /** What opens an entry. */
  public enum OpenWith implements PreferenceWord {
    /** One click selects it. */
    DOUBLE_CLICK("double-click"),
    /** One click selects and opens it. */
    CLICK("click");

    private final String word;

    OpenWith(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
