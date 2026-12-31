package orgami.engine.preferences;

/**
 * Section {@code dates}: how dates and times are shown and typed. Nothing here changes what is
 * written in a file.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record DatePreferences() {
  public static final DatePreferences DEFAULTS = new DatePreferences();
}
