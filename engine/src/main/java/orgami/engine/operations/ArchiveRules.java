package orgami.engine.operations;

import java.util.List;
import java.util.Objects;

/**
 * How entries are archived where Org has a variable and orgami no preference. The application uses
 * {@link #DEFAULTS}, the values of Org; the others are those of oracle cases.
 *
 * @param reversed whether an archived entry goes before the others, {@code
 *     org-archive-reversed-order}
 * @param markDone whether it gets the first done keyword, {@code org-archive-mark-done}
 * @param inheritedTags when the inherited tags are written on the headline, {@code
 *     org-archive-subtree-add-inherited-tags}
 * @param header whether a new archive file says where its entries come from, {@code
 *     org-archive-file-header-format}
 * @param context the properties that are added, in this order, {@code
 *     org-archive-save-context-info}
 */
public record ArchiveRules(
    boolean reversed,
    boolean markDone,
    InheritedTags inheritedTags,
    boolean header,
    List<Context> context) {
  public static final ArchiveRules DEFAULTS =
      new ArchiveRules(
          false,
          false,
          InheritedTags.IN_SAME_FILE,
          true,
          List.of(
              Context.TIME,
              Context.FILE,
              Context.OLPATH,
              Context.CATEGORY,
              Context.TODO,
              Context.ITAGS));

  public ArchiveRules {
    Objects.requireNonNull(inheritedTags);
    context = List.copyOf(context);
  }

  /** When inherited tags are written. */
  public enum InheritedTags {
    NEVER,
    /** If the entry stays in its file. */
    IN_SAME_FILE,
    ALWAYS
  }

  /** What an archived entry keeps of the place it had: the property {@code ARCHIVE_} and this. */
  public enum Context {
    /** When it was archived. */
    TIME,
    /** The path of its file, with {@code ~} for the home directory. */
    FILE,
    /** The titles of the entries above it. */
    OLPATH,
    /** The identifier of the entry above it. */
    OLID,
    CATEGORY,
    /** Its task keyword. */
    TODO,
    /** The tags that it inherited. */
    ITAGS,
    /** Its own tags. */
    LTAGS
  }
}
