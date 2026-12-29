package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.text.Span;

/**
 * Where the places of a text are after a list of edits. A place whose text was replaced, or where
 * something was inserted, has two images: {@link #low} is before the new text, {@link #high} after
 * it.
 */
public final class PositionMap {
  private final List<TextEdit> edits;

  PositionMap(List<TextEdit> edits) {
    this.edits = List.copyOf(edits);
  }

  /** Returns the new offset of a place, before what was put there. */
  public int low(int offset) {
    int shift = 0;
    for (TextEdit edit : edits) {
      if (edit.start() >= offset) {
        break;
      }
      if (edit.end() > offset) {
        return edit.start() + shift;
      }
      shift += edit.growth();
    }
    return offset + shift;
  }

  /** Returns the new offset of a place, after what was put there. */
  public int high(int offset) {
    int shift = 0;
    for (TextEdit edit : edits) {
      if (edit.end() > offset) {
        return edit.start() < offset
            ? edit.start() + shift + edit.replacement().length()
            : offset + shift;
      }
      shift += edit.growth();
    }
    return offset + shift;
  }

  /** Returns the smallest range that holds what became of a range, insertions at its ends too. */
  public Span hull(Span span) {
    return new Span(low(span.start()), high(span.end()));
  }

  /** Returns the range that the replacement of each edit takes in the new text. */
  List<Span> replacements() {
    List<Span> spans = new ArrayList<>(edits.size());
    int shift = 0;
    for (TextEdit edit : edits) {
      int start = edit.start() + shift;
      spans.add(new Span(start, start + edit.replacement().length()));
      shift += edit.growth();
    }
    return spans;
  }
}
