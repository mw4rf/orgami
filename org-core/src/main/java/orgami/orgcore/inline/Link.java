package orgami.orgcore.inline;

import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * A link (plan/ORG-FORMAT.md §8). The spans are those of the text as written; {@link #pathText}
 * gives the path that the text means.
 *
 * @param target everything that says where the link leads, without brackets
 * @param type what is before the colon, {@code https} or {@code file+emacs}; nothing for the kinds
 *     that need none
 * @param path the target without its type and without the mark of its kind ({@code #}, {@code *},
 *     parentheses)
 * @param search what follows the first {@code ::} of a {@link Kind#FILE} link
 * @param description the text shown instead of the target
 */
public record Link(
    Span span,
    Form form,
    Kind kind,
    Span target,
    Optional<Span> type,
    Span path,
    Optional<Span> search,
    Optional<Span> description)
    implements InlineObject {

  /** How the link is written. */
  public enum Form {
    /** {@code [[target]]} or {@code [[target][description]]}. */
    BRACKET,
    /** {@code <https://host/path>}. */
    ANGLE,
    /** {@code https://host/path}. */
    PLAIN
  }

  /** What the link leads to. */
  public enum Kind {
    /** A file, relative to the one that holds the link. */
    FILE,
    /** An entry, by its identifier: {@code id:…}. */
    ID,
    /** An entry, by its property {@code CUSTOM_ID}: {@code #…}. */
    CUSTOM_ID,
    /** An entry, by its title: {@code *…}. */
    HEADING,
    /** A line of a source block: {@code (…)}. */
    CODE_REFERENCE,
    /** A target, a name or a title in this file. */
    FUZZY,
    /** Anything with another type, which something else opens. */
    EXTERNAL
  }

  @Override
  public Optional<Span> contents() {
    return description;
  }

  /**
   * Returns the path without the backslashes that protect brackets, on one line, and with one slash
   * instead of the {@code ///} that may start the path of a file.
   */
  public String pathText(SourceText source) {
    String written = source.text(path);
    String text =
        form == Form.BRACKET ? LinkParser.unescape(written) : LinkParser.joinLines(written);
    return kind == Kind.FILE ? LinkParser.singleSlash(text) : text;
  }
}
