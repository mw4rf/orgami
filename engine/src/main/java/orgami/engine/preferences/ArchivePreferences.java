package orgami.engine.preferences;

/**
 * Section {@code archive}.
 *
 * @param location as {@code org-archive-location}: a file, {@code ::} and a heading, either of
 *     which may be empty; {@code %s} stands for the name of the file archived from
 */
public record ArchivePreferences(String location) {
  public static final ArchivePreferences DEFAULTS = new ArchivePreferences("%s_archive::");
}
