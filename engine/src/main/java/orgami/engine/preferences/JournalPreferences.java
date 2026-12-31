package orgami.engine.preferences;

/**
 * Section {@code ui.journal}: the days of the journal.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record JournalPreferences() {
  public static final JournalPreferences DEFAULTS = new JournalPreferences();
}
