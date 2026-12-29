package orgami.app.model;

import java.util.Set;

/**
 * A piece of a title that is shown in one style.
 *
 * @param text what is shown, without the markers of the syntax
 */
public record TitleRun(String text, Set<Style> styles) {
  public TitleRun {
    styles = Set.copyOf(styles);
  }

  /** What a piece of text is. Several may hold: the text of a link in bold. */
  public enum Style {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKE_THROUGH,
    CODE,
    LINK,
    /** What Org adds to a text: a timestamp, a statistics cookie, a footnote. */
    ANNOTATION
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TitleRun[length=" + text.length() + ", styles=" + styles + "]";
  }
}
