package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import orgami.orgcore.edit.Scope.EntryText;
import orgami.orgcore.edit.Scope.Place;
import orgami.orgcore.text.Span;

/**
 * A range of the text before the change where the change is allowed to be (SAFETY S4). A region is
 * closed: an insertion at either end is inside it. Regions may touch or overlap; an edit may cover
 * several of them if they leave no gap, as the removal of a subtree does.
 *
 * @param span offsets into the text before the change
 * @param scope what the span is a part of; it never goes beyond
 * @param extent whether lines may be added or removed there
 */
public record Region(Span span, Scope scope, Extent extent) {
  /** What a region may receive. */
  public enum Extent {
    /** Any text. */
    LINES,
    /** A part of one line, such as a title or a value: no newline is in it or comes into it. */
    WITHIN_LINE
  }

  public Region {
    Objects.requireNonNull(span);
    Objects.requireNonNull(scope);
    Objects.requireNonNull(extent);
  }

  /** Returns a region that takes whole lines of an entry, or its whole own text. */
  public static Region lines(int entry, Span span) {
    return new Region(span, new EntryText(entry), Extent.LINES);
  }

  /** Returns a region inside one line of an entry. */
  public static Region withinLine(int entry, Span span) {
    return new Region(span, new EntryText(entry), Extent.WITHIN_LINE);
  }

  /** Returns the region of the missing final newline of a text of some length. */
  public static Region endOfFile(int length) {
    return new Region(new Span(length, length), Place.END_OF_FILE, Extent.LINES);
  }

  /** Returns one region for each part of a document that a range touches, without gap. */
  public static List<Region> covering(OwnSpans owners, Span span) {
    List<Region> regions = new ArrayList<>();
    for (int part = 0; part <= owners.entryCount(); part++) {
      Scope scope = part == 0 ? Place.ZEROTH_SECTION : new EntryText(part - 1);
      Span own = part == 0 ? owners.zerothSection() : owners.entry(part - 1);
      int start = Math.max(own.start(), span.start());
      int end = Math.min(own.end(), span.end());
      if (start < end) {
        regions.add(new Region(new Span(start, end), scope, Extent.LINES));
      } else if (span.isEmpty() && start == end) {
        return List.of(new Region(span, scope, Extent.LINES));
      }
    }
    return regions;
  }
}
