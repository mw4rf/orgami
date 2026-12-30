package orgami.engine.preferences;

/**
 * Section {@code attach}: where the files are that {@code attachment:} links name.
 *
 * @param directory as {@code org-attach-id-dir}: the folder that has those of the entries with an
 *     identifier; a relative one starts from the folder of each file
 */
public record AttachPreferences(String directory) {
  public static final AttachPreferences DEFAULTS = new AttachPreferences("data");
}
