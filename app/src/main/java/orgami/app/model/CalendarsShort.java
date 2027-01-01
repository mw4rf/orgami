package orgami.app.model;

/**
 * The calendars of an item where there is no room to name them all. For the screen only.
 *
 * @param first the name of the first
 * @param more "+N" for the N others, to be muted; empty without others
 */
public record CalendarsShort(String first, String more) {
  /** Says nothing of its content: a log or a report may hold this. */
  @Override
  public String toString() {
    return "CalendarsShort[]";
  }
}
