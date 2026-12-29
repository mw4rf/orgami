package orgami.app.editor;

import java.util.List;
import orgami.app.editor.text.TextDocument;

/**
 * Gives the style of the lines that the editor displays. It is asked again for every visible line
 * at every layout, so for each key typed: it answers from what it computed before. A line is drawn
 * again only if the answer is not equal to the last one. After a change of the answers that no
 * change of the text explains, call {@link EditorControl#restyle}.
 */
@FunctionalInterface
public interface LineStyler {
  LineStyler PLAIN = (document, line) -> LineStyle.PLAIN;

  LineStyle style(TextDocument document, int line);

  /**
   * How a line looks.
   *
   * @param classes style classes of the whole line
   * @param ranges in order, without overlap; what is outside has the plain style
   */
  record LineStyle(List<String> classes, List<StyledRange> ranges) {
    public static final LineStyle PLAIN = new LineStyle(List.of(), List.of());

    public LineStyle {
      classes = List.copyOf(classes);
      ranges = List.copyOf(ranges);
    }
  }

  /** The style classes of the characters of a line from a column to another. */
  record StyledRange(int start, int end, List<String> classes) {
    public StyledRange {
      classes = List.copyOf(classes);
    }

    public static StyledRange of(int start, int end, String styleClass) {
      return new StyledRange(start, end, List.of(styleClass));
    }
  }
}
