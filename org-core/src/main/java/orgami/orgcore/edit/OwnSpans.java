package orgami.orgcore.edit;

import java.util.List;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * The parts of a document that tile it: the text before the first headline, then the own text of
 * each entry, in text order.
 */
public final class OwnSpans {
  private final Span zerothSection;
  private final List<Span> entries;

  private OwnSpans(Span zerothSection, List<Span> entries) {
    this.zerothSection = zerothSection;
    this.entries = entries;
  }

  public static OwnSpans of(Document document) {
    List<Span> entries = document.allEntries().stream().map(Entry::ownSpan).toList();
    int zerothEnd = entries.isEmpty() ? document.source().length() : entries.getFirst().start();
    return new OwnSpans(new Span(0, zerothEnd), entries);
  }

  /** Returns the span before the first headline, byte order mark included; possibly empty. */
  public Span zerothSection() {
    return zerothSection;
  }

  public Span entry(int index) {
    return entries.get(index);
  }

  public int entryCount() {
    return entries.size();
  }
}
