package orgami.app.journal;

import java.util.Optional;
import java.util.Set;
import orgami.app.model.TitleRun.Style;
import orgami.orgcore.inline.Link;

/**
 * A piece of the text of a page that is shown in one style, and where it is in the file.
 *
 * @param text what is shown, without the markers of the syntax; as many characters of the file, one
 *     after the other, but for the end of a line, which is always one here
 * @param start the offset of its first character in the text of the file
 * @param link the link that it is a part of; the pieces of one link have the same object
 */
public record PageRun(String text, Set<Style> styles, int start, Optional<Link> link) {
  public PageRun {
    styles = Set.copyOf(styles);
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PageRun[start=" + start + ", length=" + text.length() + ", styles=" + styles + "]";
  }
}
