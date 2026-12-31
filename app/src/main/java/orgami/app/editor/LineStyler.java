package orgami.app.editor;

import java.util.List;
import java.util.Optional;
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

  /** Gives the style of a line that may be another one where the caret is. */
  default LineStyle style(TextDocument document, int line, Touch touch) {
    return style(document, line);
  }

  /**
   * Whether a line goes on, on a page, in the text of the line before it: both are then drawn as
   * one text that wraps, with a space for the line break between them. It is asked for every line
   * of the document at every layout.
   */
  default boolean joins(TextDocument document, int line) {
    return false;
  }

  /**
   * What the caret and the selection have of a line.
   *
   * @param any whether they have something of it
   * @param anchor the column of the start of the selection, or -1 if it is on another line
   * @param caret the column of the caret, or -1
   */
  record Touch(boolean any, int anchor, int caret) {
    public static final Touch NONE = new Touch(false, -1, -1);

    /** Whether an end of the selection is before a column. */
    public boolean isBefore(int column) {
      return anchor >= 0 && anchor < column || caret >= 0 && caret < column;
    }
  }

  /**
   * How a line looks.
   *
   * @param classes style classes of the whole line
   * @param ranges in order, without overlap; what is outside has the plain style
   * @param frame how it stands in a page; nothing in a text editor
   */
  record LineStyle(List<String> classes, List<StyledRange> ranges, Optional<LineFrame> frame) {
    public static final LineStyle PLAIN = new LineStyle(List.of(), List.of());

    public LineStyle {
      classes = List.copyOf(classes);
      ranges = List.copyOf(ranges);
    }

    public LineStyle(List<String> classes, List<StyledRange> ranges) {
      this(classes, ranges, Optional.empty());
    }
  }

  /**
   * The style classes of the characters of a line from a column to another. It ends one after the
   * last one when it goes on in the next line, in the same text.
   */
  record StyledRange(int start, int end, List<String> classes) {
    public StyledRange {
      classes = List.copyOf(classes);
    }

    public static StyledRange of(int start, int end, String styleClass) {
      return new StyledRange(start, end, List.of(styleClass));
    }
  }
}
