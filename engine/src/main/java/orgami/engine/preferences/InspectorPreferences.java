package orgami.engine.preferences;

/**
 * Section {@code ui.inspector}: the details of the selected entry.
 *
 * <p>It has no key yet: the tasks of milestone M13 add them.
 */
public record InspectorPreferences() {
  public static final InspectorPreferences DEFAULTS = new InspectorPreferences();
}
