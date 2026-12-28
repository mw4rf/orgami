package orgami.orgcore.parser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BiFunction;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;

/**
 * Splits the body of an entry, or the text before the first headline, into elements. It never sees
 * a headline: the outline is made first, from the lines alone.
 *
 * <p>An element that contains others is read with an explicit stack: nesting has no limit but the
 * memory. A line that opens something without closing it is paragraph text.
 */
final class SectionParser {
  private final Lines lines;
  private final DrawerParser drawers;
  private final ClockParser clocks;

  /** The closing lines of the section, once something was opened. */
  private ClosingLines closingLines;

  private int sectionStart;
  private int sectionEnd;

  private final Deque<Frame> open = new ArrayDeque<>();

  SectionParser(Lines lines, DrawerParser drawers) {
    this.lines = lines;
    this.drawers = drawers;
    this.clocks = new ClockParser(lines);
  }

  /** What a line starts, when nothing before it has a claim on it. */
  private enum Kind {
    BLANK,
    DRAWER,
    CLOCK,
    TEXT
  }

  /** An element that contains others, while its lines are read. */
  private static final class Frame {
    private final int start;
    private final List<Node> children;
    private final BiFunction<Span, List<Node>, Node> maker;

    /** The next line to read, and the line after the last one. */
    private int line;

    private final int endLine;

    /** The closing line, and the offset where the element ends. */
    private final List<Node> closing;

    private final int end;

    private Frame(
        int start,
        List<Node> opening,
        int line,
        int endLine,
        List<Node> closing,
        int end,
        BiFunction<Span, List<Node>, Node> maker) {
      this.start = start;
      this.children = opening;
      this.line = line;
      this.endLine = endLine;
      this.closing = closing;
      this.end = end;
      this.maker = maker;
    }
  }

  /** Returns elements that tile the lines of a body, of which there is at least one. */
  List<Element> parse(int firstLine, int endLine) {
    return parse(firstLine, endLine, false);
  }

  /**
   * Returns the elements of the text before the first headline. The property drawer of the file may
   * be there, on the first line that is not blank.
   */
  List<Element> parseZerothSection(int endLine) {
    return parse(0, endLine, true);
  }

  private List<Element> parse(int firstLine, int endLine, boolean zeroth) {
    closingLines = null;
    sectionStart = firstLine;
    sectionEnd = endLine;
    List<Node> elements = new ArrayList<>();
    Frame section =
        new Frame(lines.start(firstLine), elements, firstLine, endLine, List.of(), 0, null);
    if (zeroth) {
      readFileProperties(section);
    }
    open.push(section);
    while (open.size() > 1 || section.line < endLine) {
      Frame frame = open.peek();
      if (frame.line < frame.endLine) {
        readElement(frame);
      } else {
        close(open.pop());
      }
    }
    open.clear();
    return elements.stream().map(Element.class::cast).toList();
  }

  private void close(Frame frame) {
    frame.children.addAll(frame.closing);
    Node node = frame.maker.apply(new Span(frame.start, frame.end), frame.children);
    open.peek().children.add(node);
  }

  private void readFileProperties(Frame section) {
    if (lines.isBlank(section.line)) {
      readBlankLines(section);
    }
    int end = drawers.propertyDrawerEnd(section.line, section.endLine);
    if (end >= 0) {
      section.children.add(drawers.propertyDrawer(section.line, end));
      section.line = end + 1;
    }
  }

  private void readElement(Frame frame) {
    switch (kind(frame.line, frame.endLine)) {
      case BLANK -> readBlankLines(frame);
      case DRAWER -> openDrawer(frame);
      case CLOCK -> frame.children.add(clocks.parse(frame.line++).orElseThrow());
      case TEXT -> readParagraph(frame);
    }
  }

  /** Returns what a line starts in an element that ends before {@code limit}. */
  private Kind kind(int line, int limit) {
    int start = lines.indentEnd(line);
    if (start == lines.contentEnd(line)) {
      return Kind.BLANK;
    }
    return switch (lines.source().charAt(start)) {
      case ':' ->
          drawers.isDrawerLine(line) && closingLines().drawerEnd(line, limit) >= 0
              ? Kind.DRAWER
              : Kind.TEXT;
      case 'C', 'c' -> clocks.parse(line).isPresent() ? Kind.CLOCK : Kind.TEXT;
      default -> Kind.TEXT;
    };
  }

  private ClosingLines closingLines() {
    if (closingLines == null) {
      closingLines = new ClosingLines(drawers, sectionStart, sectionEnd);
    }
    return closingLines;
  }

  private void readBlankLines(Frame frame) {
    int first = frame.line;
    while (frame.line < frame.endLine && lines.isBlank(frame.line)) {
      frame.line++;
    }
    frame.children.add(new BlankLines(linesSpan(first, frame.line)));
  }

  private void readParagraph(Frame frame) {
    int first = frame.line++;
    while (frame.line < frame.endLine && kind(frame.line, frame.endLine) == Kind.TEXT) {
      frame.line++;
    }
    frame.children.add(new Paragraph(linesSpan(first, frame.line)));
  }

  /**
   * Verify V-06, settled by the oracle ({@code syntax/drawers.org}): the drawer runs to the next
   * {@code :END:}, whichever drawer that line was meant for, and {@code :END:} opens a drawer when
   * another one follows.
   */
  private void openDrawer(Frame frame) {
    int first = frame.line;
    int last = closingLines().drawerEnd(first, frame.endLine);
    open(
        frame,
        new Frame(
            lines.start(first),
            drawers.drawerLine(first),
            first + 1,
            last,
            drawers.endLine(last),
            lines.end(last),
            Drawer::new),
        last + 1);
  }

  private void open(Frame parent, Frame child, int nextLine) {
    parent.line = nextLine;
    open.push(child);
  }

  private Span linesSpan(int first, int endLine) {
    return new Span(lines.start(first), lines.offset(endLine));
  }
}
