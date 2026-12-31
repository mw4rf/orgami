package orgami.app.journal;

import java.util.Arrays;
import java.util.Optional;

/** How much of the journal a page shows: the levels that the row of the Journal offers. */
public enum JournalLevel {
  /** The note of one day, with the days of its week in the row. */
  DAY("day", "header.view.show-day"),
  /** The days one under another, with the months in the row. */
  ALL("all", "journal.level.all");

  private final String word;
  private final String messageKey;

  JournalLevel(String word, String messageKey) {
    this.word = word;
    this.messageKey = messageKey;
  }

  /** What the state of the window calls it. */
  public String word() {
    return word;
  }

  /** Returns the level that the state of the window calls so. */
  public static Optional<JournalLevel> of(String word) {
    return Arrays.stream(values()).filter(level -> level.word.equals(word)).findFirst();
  }

  /** The key of its name in the choice. */
  String messageKey() {
    return messageKey;
  }
}
