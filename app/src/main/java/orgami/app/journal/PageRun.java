package orgami.app.journal;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import orgami.app.model.TitleRun.Style;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;

/**
 * A piece of the text of a page that is shown in one style, and where it is in the file.
 *
 * @param text what is shown, without the markers of the syntax; as many characters of the file, one
 *     after the other, but for the end of a line, which is always one here
 * @param start the offset of its first character in the text of the file
 * @param link the link that it is a part of; the pieces of one link have the same object
 * @param date the timestamp that it is a part of, if it has a day and is in no link
 */
public record PageRun(
    String text,
    Set<Style> styles,
    int start,
    Optional<Link> link,
    Optional<InlineTimestamp> date) {
  public PageRun {
    styles = Set.copyOf(styles);
  }

  /** Makes a piece that is no date. */
  public PageRun(String text, Set<Style> styles, int start, Optional<Link> link) {
    this(text, styles, start, link, Optional.empty());
  }

  /** What a click on the piece goes to: its link or its date. */
  Optional<InlineObject> target() {
    return link.<InlineObject>map(one -> one).or(() -> date);
  }

  /** The day of its date. */
  Optional<LocalDate> day() {
    return date.flatMap(one -> one.value().firstDay());
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PageRun[start=" + start + ", length=" + text.length() + ", styles=" + styles + "]";
  }
}
