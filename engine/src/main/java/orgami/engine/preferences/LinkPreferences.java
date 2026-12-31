package orgami.engine.preferences;

/**
 * Section {@code links}: the links that are written, and those that lead to a note.
 *
 * @param filePaths how the path of a file is written in a new link
 * @param mentions whether what names a note without a link is searched and listed
 * @param mentionsShown how many mentions are listed at most
 * @param shown how many links to a note are listed at most
 */
public record LinkPreferences(FilePaths filePaths, boolean mentions, int mentionsShown, int shown) {
  public static final LinkPreferences DEFAULTS =
      new LinkPreferences(FilePaths.RELATIVE, true, 20, 50);

  /** How the path of a file is written in a new link. */
  public enum FilePaths implements PreferenceWord {
    /** From the folder of the file that has the link. */
    RELATIVE("relative"),
    /** Whole, with {@code ~} for the home of the user. */
    ABSOLUTE("absolute");

    private final String word;

    FilePaths(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
