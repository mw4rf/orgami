package orgami.engine.operations;

import java.util.Optional;
import java.util.OptionalInt;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * A text between two headlines, on which the commands for lists work: an entry without its child
 * entries, or what is before the first headline. Immutable.
 */
final class Part {
  private final Document document;
  private final OptionalInt entry;
  private final Span span;
  private final Optional<Container> section;

  private Part(Document document, OptionalInt entry, Span span, Optional<Container> section) {
    this.document = document;
    this.entry = entry;
    this.span = span;
    this.section = section;
  }

  static Part of(Document document, int entry) {
    return of(document, OptionalInt.of(entry), document.allEntries().get(entry));
  }

  /** Returns the text of an entry whose place among the others does not matter. */
  static Part of(Document document, Entry entry) {
    return of(document, OptionalInt.empty(), entry);
  }

  private static Part of(Document document, OptionalInt index, Entry entry) {
    return new Part(document, index, entry.ownSpan(), entry.section().map(Container.class::cast));
  }

  static Part beforeFirstHeadline(Document document) {
    int start = document.byteOrderMark().isPresent() ? 1 : 0;
    int end =
        document.entries().isEmpty()
            ? document.source().length()
            : document.entries().getFirst().span().start();
    return new Part(
        document,
        OptionalInt.empty(),
        new Span(start, Math.max(start, end)),
        document.zerothSection().map(Container.class::cast));
  }

  Document document() {
    return document;
  }

  /** Returns its place in {@code allEntries}; empty for the text before the first headline. */
  OptionalInt entry() {
    return entry;
  }

  SourceText source() {
    return document.source();
  }

  /** Returns the text with its headline; a byte order mark is left out. */
  Span span() {
    return span;
  }

  /** Returns the elements: what follows the metadata of an entry. */
  Optional<Container> section() {
    return section;
  }

  int firstLine() {
    return source().positionAt(span.start()).line();
  }

  /** Returns the line after the last one. */
  int endLine() {
    return span.isEmpty() ? firstLine() : source().positionAt(span.end() - 1).line() + 1;
  }

  /** Returns the offset of a line, after a byte order mark. */
  int lineStart(int line) {
    return Math.max(source().lineStart(line), span.start());
  }

  /** Returns a line without its ending. */
  String line(int line) {
    int start = lineStart(line);
    return source().text(new Span(start, Math.max(start, source().lineContentEnd(line))));
  }

  /** Describes the place only. */
  @Override
  public String toString() {
    return "Part[entry=" + entry + "]";
  }
}
