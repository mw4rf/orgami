package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code menu_bar}: the menu of the item in the menu bar.
 *
 * @param show which lines of today's agenda it has
 * @param items how many entries it names at most
 * @param titleLength how many characters of a title it shows at most
 * @param view the name of the view whose entries it has in place of today's agenda; may be empty,
 *     or the name of no view
 */
public record MenuBarPreferences(List<Line> show, int items, int titleLength, String view) {
  public static final MenuBarPreferences DEFAULTS =
      new MenuBarPreferences(List.of(Line.values()), 15, 60, "");

  public MenuBarPreferences {
    show = List.copyOf(show);
  }

  /** Why an entry is in the agenda of today. */
  public enum Line implements PreferenceWord {
    SCHEDULED("scheduled"),
    /** Scheduled earlier, or with a deadline that is past, and not done. */
    LATE("late"),
    DEADLINE("deadline"),
    /** Its deadline is near. */
    WARNING("warning"),
    TIMESTAMP("timestamp"),
    /** A line that an expression of the diary gives for the day. */
    DIARY("diary");

    private final String word;

    Line(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
