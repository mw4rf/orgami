package orgami.orgcore.parser;

import java.util.ArrayList;
import java.util.List;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Paragraph;

/**
 * Splits the body of an entry, or the text before the first headline, into elements. It never sees
 * a headline: the outline is made first, from the lines alone.
 *
 * <p>For now it knows blank lines and paragraphs, which hold every other construct.
 */
final class SectionParser {
  private final SourceText source;

  SectionParser(SourceText source) {
    this.source = source;
  }

  /**
   * Returns elements that tile the text from an offset to the start of a line.
   *
   * @param start an offset in {@code firstLine}, after its start only when a byte order mark is
   *     there
   * @param endLine the line after the last one, greater than {@code firstLine}
   */
  List<Element> parse(int start, int firstLine, int endLine) {
    List<Element> elements = new ArrayList<>();
    int elementStart = start;
    boolean blank = isBlank(start, firstLine);
    for (int line = firstLine + 1; line < endLine; line++) {
      int lineStart = source.lineStart(line);
      if (isBlank(lineStart, line) != blank) {
        elements.add(element(blank, elementStart, lineStart));
        elementStart = lineStart;
        blank = !blank;
      }
    }
    elements.add(element(blank, elementStart, source.lineEnd(endLine - 1)));
    return elements;
  }

  private boolean isBlank(int start, int line) {
    int end = source.lineContentEnd(line);
    return Blanks.skip(source, start, end) == end;
  }

  private static Element element(boolean blank, int start, int end) {
    Span span = new Span(start, end);
    return blank ? new BlankLines(span) : new Paragraph(span);
  }
}
