package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code calendar.entries}: how an entry looks in the calendar.
 *
 * @param doneLook how a finished entry looks
 * @param show what an entry has beside its title
 */
public record CalendarEntries(DoneLook doneLook, List<Detail> show) {
  public static final CalendarEntries DEFAULTS =
      new CalendarEntries(DoneLook.DIM, List.of(Detail.TIME, Detail.KEYWORD));

  public CalendarEntries {
    show = List.copyOf(show);
  }

  public boolean shows(Detail detail) {
    return show.contains(detail);
  }

  /** How a finished entry looks. */
  public enum DoneLook implements PreferenceWord {
    /** It is pale. */
    DIM("dim"),
    /** Its title is struck through. */
    STRIKE("strike"),
    /** It looks like the others. */
    NORMAL("normal");

    private final String word;

    DoneLook(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What an entry can have beside its title. */
  public enum Detail implements PreferenceWord {
    TIME("time"),
    KEYWORD("keyword");

    private final String word;

    Detail(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
