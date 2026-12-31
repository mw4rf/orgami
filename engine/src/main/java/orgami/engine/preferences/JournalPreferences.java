package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code ui.journal}: the days of the journal.
 *
 * @param parts what a day lists, in this order, each at most once and at least one
 * @param lineDetail what is under the title of a line that has a time
 */
public record JournalPreferences(List<Part> parts, LineDetail lineDetail) {
  public static final JournalPreferences DEFAULTS =
      new JournalPreferences(List.of(Part.values()), LineDetail.PLACE);

  public JournalPreferences {
    parts = List.copyOf(parts);
  }

  /** A part of the list of a day. */
  public enum Part implements PreferenceWord {
    /** What has a time, and the events. */
    SCHEDULE("schedule"),
    /** The other entries. */
    TO_DO("to-do");

    private final String word;

    Part(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What is under the title of a line. */
  public enum LineDetail implements PreferenceWord {
    /** The heading above, or else the category. */
    PLACE("place"),
    CATEGORY("category"),
    NONE("none");

    private final String word;

    LineDetail(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
