package orgami.orgcore.edit;

import java.util.Objects;
import orgami.orgcore.text.Span;

/**
 * The replacement of a range of a text by a string. The offsets are those of the text before any
 * edit of the same plan.
 *
 * @param end offset after the range; equal to {@code start} for an insertion
 */
public record TextEdit(int start, int end, String replacement) {
  /**
   * @throws IllegalArgumentException if the range is not one, or if nothing is replaced by nothing
   */
  public TextEdit {
    Objects.requireNonNull(replacement);
    if (start < 0 || end < start) {
      throw new IllegalArgumentException("not a range: " + start + ".." + end);
    }
    if (start == end && replacement.isEmpty()) {
      throw new IllegalArgumentException("an edit without effect at " + start);
    }
  }

  public static TextEdit insert(int offset, String text) {
    return new TextEdit(offset, offset, text);
  }

  public static TextEdit delete(Span span) {
    return new TextEdit(span.start(), span.end(), "");
  }

  public static TextEdit replace(Span span, String text) {
    return new TextEdit(span.start(), span.end(), text);
  }

  public Span span() {
    return new Span(start, end);
  }

  /** Returns by how many UTF-16 units the text grows; negative when it shrinks. */
  public int growth() {
    return replacement.length() - (end - start);
  }

  /** Describes the place and the size only. */
  @Override
  public String toString() {
    return "TextEdit[" + start + ".." + end + " by " + replacement.length() + "]";
  }
}
