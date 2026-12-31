package orgami.app.journal;

/** How much of the journal a page shows: the levels that the row of the Journal offers. */
enum JournalLevel {
  /** The note of one day, with the days of its week in the row. */
  DAY("header.view.show-day");

  private final String messageKey;

  JournalLevel(String messageKey) {
    this.messageKey = messageKey;
  }

  /** The key of its name in the choice. */
  String messageKey() {
    return messageKey;
  }
}
