package orgami.orgcore.tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The tree of a whole text. Immutable.
 *
 * @param byteOrderMark U+FEFF when the text starts with it; the line after it is read as if the
 *     mark were not there, as Emacs does
 * @param entries the entries that are in no other entry
 */
public record Document(
    SourceText source,
    Optional<Token> byteOrderMark,
    Optional<ZerothSection> zerothSection,
    List<Entry> entries)
    implements Container {
  public Document {
    entries = List.copyOf(entries);
  }

  /** Returns the text the document was parsed from, unchanged (SAFETY S1). */
  public String text() {
    return source.text();
  }

  /** Returns the text of a node of this document. */
  public String text(Node node) {
    return source.text(node.span());
  }

  @Override
  public Span span() {
    return new Span(0, source.length());
  }

  @Override
  public List<Node> children() {
    List<Node> children = new ArrayList<>(entries.size() + 2);
    byteOrderMark.ifPresent(children::add);
    zerothSection.ifPresent(children::add);
    children.addAll(entries);
    return Collections.unmodifiableList(children);
  }

  /** Returns every entry at any depth, in text order. */
  public List<Entry> allEntries() {
    List<Entry> found = new ArrayList<>();
    Trees.walk(
        this,
        node -> {
          if (node instanceof Entry entry) {
            found.add(entry);
          }
          return node instanceof Document || node instanceof Entry;
        });
    return Collections.unmodifiableList(found);
  }

  /**
   * Returns the lines anywhere in the text that set something for the whole file, in text order.
   * Org reads them wherever they are, not only before the first headline.
   */
  public List<KeywordLine> fileKeywords(FileKeyword keyword) {
    return Trees.all(this, KeywordLine.class).stream()
        .filter(line -> line.fileKeyword(source).filter(keyword::equals).isPresent())
        .toList();
  }

  /** Returns the innermost entry that contains the character at an offset. */
  public Optional<Entry> entryAt(int offset) {
    Entry found = null;
    for (Node node : Trees.path(this, offset)) {
      if (node instanceof Entry entry) {
        found = entry;
      }
    }
    return Optional.ofNullable(found);
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "Document[source=" + source + ", entries=" + entries.size() + "]";
  }
}
