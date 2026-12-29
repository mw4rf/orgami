package orgami.engine.agenda;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * Tells which of the places of an entry that look like dates are timestamps for Org, and which are
 * inside source blocks (oracle {@code agenda/timestamp-places.org}, {@code
 * agenda/timestamp-elements.org}). Only the elements that contain such places are looked at.
 */
final class DateContexts {
  private final SourceText source;
  private final int[] places;
  private final Set<Integer> timestamps = new HashSet<>();
  private final Set<Integer> inSource = new HashSet<>();

  /**
   * @param places offsets in the entry itself, not in its children, in ascending order
   */
  DateContexts(SourceText source, Entry entry, int[] places) {
    this.source = source;
    this.places = places;
    entry.headline().title().ifPresent(this::addInline);
    // Any date counts in the value of a property, whatever is around it.
    entry.propertyDrawer().ifPresent(drawer -> forEachPlace(drawer.span(), timestamps::add));
    entry.section().ifPresent(this::addSection);
  }

  boolean isTimestamp(int place) {
    return timestamps.contains(place);
  }

  /** Returns whether a place is between the first and the last line of a source block. */
  boolean isInSourceBlock(int place) {
    return inSource.contains(place);
  }

  private void addSection(Section section) {
    Trees.walk(section, this::enter);
  }

  private boolean enter(Node node) {
    if (!hasPlace(node.span())) {
      return false;
    }
    switch (node) {
      case Paragraph(Span span) -> addInline(span);
      case TableRow row -> row.cells().forEach(this::addInline);
      case ListItem item -> item.term().ifPresent(this::addInline);
      case Block block
          when block.name().filter(name -> source.text(name).equalsIgnoreCase("src")).isPresent() ->
          forEachPlace(block.contents(), inSource::add);
      default -> {}
    }
    return true;
  }

  private void addInline(Span span) {
    if (!hasPlace(span)) {
      return;
    }
    List<InlineObject> objects = InlineParser.all(source, span);
    for (InlineObject object : objects) {
      if (object instanceof InlineTimestamp timestamp) {
        // Both dates of a range.
        forEachPlace(timestamp.span(), timestamps::add);
      }
    }
  }

  private boolean hasPlace(Span span) {
    int first = firstFrom(span.start());
    return first < places.length && places[first] < span.end();
  }

  private void forEachPlace(Span span, IntConsumer action) {
    for (int i = firstFrom(span.start()); i < places.length && places[i] < span.end(); i++) {
      action.accept(places[i]);
    }
  }

  private int firstFrom(int offset) {
    int found = Arrays.binarySearch(places, offset);
    return found >= 0 ? found : -found - 1;
  }
}
