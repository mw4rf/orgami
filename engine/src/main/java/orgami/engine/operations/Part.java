package orgami.engine.operations;

import java.util.Optional;
import java.util.OptionalInt;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;

/**
 * A text between two headlines, on which the commands for lists work: an entry without its child
 * entries, or what is before the first headline.
 *
 * @param entry its place in {@code allEntries}; empty for the text before the first headline
 */
record Part(Document document, OptionalInt entry) {
  static Part of(Document document, int entry) {
    return new Part(document, OptionalInt.of(entry));
  }

  static Part beforeFirstHeadline(Document document) {
    return new Part(document, OptionalInt.empty());
  }

  SourceText source() {
    return document.source();
  }

  /** Returns the text with its headline; a byte order mark is left out. */
  Span span() {
    if (entry.isPresent()) {
      return document.allEntries().get(entry.getAsInt()).ownSpan();
    }
    int start = document.byteOrderMark().isPresent() ? 1 : 0;
    int end =
        document.entries().isEmpty()
            ? source().length()
            : document.entries().getFirst().span().start();
    return new Span(start, Math.max(start, end));
  }

  /** Returns the elements: what follows the metadata of an entry. */
  Optional<Container> section() {
    return entry.isPresent()
        ? document.allEntries().get(entry.getAsInt()).section().map(Container.class::cast)
        : document.zerothSection().map(Container.class::cast);
  }

  int firstLine() {
    return source().positionAt(span().start()).line();
  }

  /** Returns the line after the last one. */
  int endLine() {
    Span span = span();
    return span.isEmpty() ? firstLine() : source().positionAt(span.end() - 1).line() + 1;
  }

  /** Returns the offset of a line, after a byte order mark. */
  int lineStart(int line) {
    return Math.max(source().lineStart(line), span().start());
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
