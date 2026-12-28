package orgami.engine.preferences;

/** What Org records when something happens to an entry. */
public enum LogMode implements PreferenceWord {
  NONE("none"),
  /** A timestamp. */
  TIME("time"),
  /** A timestamp and a note. */
  NOTE("note");

  private final String word;

  LogMode(String word) {
    this.word = word;
  }

  @Override
  public String word() {
    return word;
  }
}
