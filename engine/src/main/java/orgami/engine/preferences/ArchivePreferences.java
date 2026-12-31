package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code archive}.
 *
 * @param location as {@code org-archive-location}: a file, {@code ::} and a heading, either of
 *     which may be empty; {@code %s} stands for the name of the file archived from
 * @param context as {@code org-archive-save-context-info}: the properties that an archived entry
 *     gets, in this order
 * @param markDone as {@code org-archive-mark-done}: whether an entry that is not done gets the
 *     first done keyword of its file
 * @param inheritedTags as {@code org-archive-subtree-add-inherited-tags}: when the inherited tags
 *     are written on the headline
 * @param newestFirst as {@code org-archive-reversed-order}: whether an archived entry goes before
 *     the others
 * @param fileHeader as {@code org-archive-file-header-format}: whether a new archive file says
 *     where its entries come from
 */
public record ArchivePreferences(
    String location,
    List<Context> context,
    boolean markDone,
    InheritedTags inheritedTags,
    boolean newestFirst,
    boolean fileHeader) {
  public static final ArchivePreferences DEFAULTS =
      new ArchivePreferences(
          "%s_archive::",
          List.of(
              Context.TIME,
              Context.FILE,
              Context.OLPATH,
              Context.CATEGORY,
              Context.TODO,
              Context.ITAGS),
          false,
          InheritedTags.IN_SAME_FILE,
          false,
          true);

  public ArchivePreferences {
    context = List.copyOf(context);
  }

  /** When inherited tags are written. */
  public enum InheritedTags implements PreferenceWord {
    NEVER("never"),
    /** If the entry stays in its file. */
    IN_SAME_FILE("same-file"),
    ALWAYS("always");

    private final String word;

    InheritedTags(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What an archived entry keeps of the place it had: the property {@code ARCHIVE_} and this. */
  public enum Context implements PreferenceWord {
    /** When it was archived. */
    TIME("time"),
    /** The path of its file, with {@code ~} for the home directory. */
    FILE("file"),
    /** The titles of the entries above it. */
    OLPATH("olpath"),
    /** The identifier of the entry above it. */
    OLID("olid"),
    CATEGORY("category"),
    /** Its task keyword. */
    TODO("todo"),
    /** The tags that it inherited. */
    ITAGS("itags"),
    /** Its own tags. */
    LTAGS("ltags");

    private final String word;

    Context(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
