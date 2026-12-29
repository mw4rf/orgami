package orgami.orgcore.parser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.IntPredicate;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;

/**
 * Splits the body of an entry, or the text before the first headline, into elements. It never sees
 * a headline: the outline is made first, from the lines alone.
 *
 * <p>An element that contains others is read with an explicit stack: nesting has no limit but the
 * memory. A line that opens something without closing it is paragraph text.
 *
 * <p>The sources of {@code oracle/cases/syntax} show what Emacs reads. Not read as Org does ({@code
 * preserved-elements.org}): a LaTeX environment, a dynamic block, a diary expression and a table of
 * table.el are not elements, so their lines are read one by one; and an affiliated keyword such as
 * {@code #+NAME:} is a keyword line next to its element.
 */
final class SectionParser {
  /** The blocks whose contents are not Org text. */
  private static final Set<String> LITERAL_BLOCKS = Set.of("comment", "example", "export", "src");

  /** The block that holds text with objects, and no elements. */
  private static final String VERSE = "verse";

  private static final String FOOTNOTE = "[fn:";
  private static final int RULE_LENGTH = 5;

  private final Lines lines;
  private final SourceText source;
  private final DrawerParser drawers;
  private final ClockParser clocks;
  private final BlockParser blocks;
  private final TableParser tables;
  private final ItemParser items;

  /** The closing lines of the section, once something was opened. */
  private ClosingLines closingLines;

  private int sectionStart;
  private int sectionEnd;

  private final Deque<Frame> open = new ArrayDeque<>();

  SectionParser(Lines lines, DrawerParser drawers) {
    this.lines = lines;
    this.source = lines.source();
    this.drawers = drawers;
    this.clocks = new ClockParser(lines);
    this.blocks = new BlockParser(lines);
    this.tables = new TableParser(lines);
    this.items = new ItemParser(lines);
  }

  /** What a line starts, when nothing before it has a claim on it. */
  private enum Kind {
    BLANK,
    DRAWER,
    FIXED_WIDTH,
    CLOCK,
    COMMENT,
    BLOCK,
    KEYWORD,
    TABLE,
    RULE,
    ITEM,
    FOOTNOTE,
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

    /** Whether the children are the items of {@code list}. */
    private boolean readsItems;

    /** The last list met here; a list nested in an item is a part of it. */
    private ListStructure list;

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
   * be there, on the first line that is not blank or on the next one after a comment.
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
      if (frame.line == frame.endLine) {
        close(open.pop());
      } else if (frame.readsItems) {
        openItem(frame);
      } else {
        readElement(frame);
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

  /**
   * One comment may come before the drawer, and blank lines before and after it (oracle {@code
   * syntax/file-properties*.org}).
   */
  private void readFileProperties(Frame section) {
    readIfBlank(section);
    if (section.line < section.endLine && isComment(section.line)) {
      section.children.add(new Comment(takeLines(section, this::isComment)));
      readIfBlank(section);
    }
    int end = drawers.propertyDrawerEnd(section.line, section.endLine);
    if (end >= 0) {
      section.children.add(drawers.propertyDrawer(section.line, end));
      section.line = end + 1;
    }
  }

  private void readIfBlank(Frame frame) {
    if (frame.line < frame.endLine && lines.isBlank(frame.line)) {
      frame.children.add(new BlankLines(takeLines(frame, lines::isBlank)));
    }
  }

  private void readElement(Frame frame) {
    switch (kind(frame.line, frame.endLine)) {
      case BLANK -> readIfBlank(frame);
      case DRAWER -> openDrawer(frame);
      case FIXED_WIDTH -> frame.children.add(new FixedWidth(takeLines(frame, this::isFixedWidth)));
      case CLOCK -> frame.children.add(clocks.parse(frame.line++).orElseThrow());
      case COMMENT -> frame.children.add(new Comment(takeLines(frame, this::isComment)));
      case BLOCK -> openBlock(frame);
      case KEYWORD -> frame.children.add(blocks.keywordLine(frame.line++));
      case TABLE -> readTable(frame);
      case RULE -> {
        frame.children.add(new HorizontalRule(linesSpan(frame.line, frame.line + 1)));
        frame.line++;
      }
      case ITEM -> openList(frame);
      case FOOTNOTE -> openFootnote(frame);
      case TEXT -> readParagraph(frame, lines.start(frame.line));
    }
  }

  /** Returns what a line starts in an element that ends before {@code limit}. */
  private Kind kind(int line, int limit) {
    int start = lines.indentEnd(line);
    if (start == lines.contentEnd(line)) {
      return Kind.BLANK;
    }
    return switch (source.charAt(start)) {
      case ':' -> {
        if (drawers.isDrawerLine(line) && closingLines().drawerEnd(line, limit) >= 0) {
          yield Kind.DRAWER;
        }
        yield isFixedWidth(line) ? Kind.FIXED_WIDTH : Kind.TEXT;
      }
      case 'C', 'c' -> clocks.parse(line).isPresent() ? Kind.CLOCK : Kind.TEXT;
      case '#' -> {
        var block = blocks.beginName(line);
        if (block.isPresent()) {
          boolean closed = closingLines().blockEnd(block.get(), line, limit) >= 0;
          yield closed ? Kind.BLOCK : Kind.TEXT;
        }
        if (isComment(line)) {
          yield Kind.COMMENT;
        }
        yield blocks.isKeywordLine(line) ? Kind.KEYWORD : Kind.TEXT;
      }
      case '|' -> Kind.TABLE;
      case '[' -> footnoteNameEnd(line) >= 0 ? Kind.FOOTNOTE : Kind.TEXT;
      case '-', '+', '*', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9' -> {
        if (items.isItem(line)) {
          yield Kind.ITEM;
        }
        yield isRule(line) ? Kind.RULE : Kind.TEXT;
      }
      default -> Kind.TEXT;
    };
  }

  private boolean isFixedWidth(int line) {
    return isMark(line, ':');
  }

  private boolean isComment(int line) {
    return isMark(line, '#');
  }

  /** Returns whether a line starts with a character that a space or the end of the line follows. */
  private boolean isMark(int line, char mark) {
    int start = lines.indentEnd(line);
    int contentEnd = lines.contentEnd(line);
    return start < contentEnd
        && source.charAt(start) == mark
        && (start + 1 == contentEnd || source.charAt(start + 1) == ' ');
  }

  private boolean isRule(int line) {
    int start = lines.indentEnd(line);
    int end = Blanks.skipBack(source, start, lines.contentEnd(line));
    for (int at = start; at < end; at++) {
      if (source.charAt(at) != '-') {
        return false;
      }
    }
    return end - start >= RULE_LENGTH;
  }

  /** Returns the end of the label of a definition {@code [fn:label]}, which is not indented. */
  private int footnoteNameEnd(int line) {
    int start = lines.start(line);
    int contentEnd = lines.contentEnd(line);
    int nameStart = start + FOOTNOTE.length();
    if (nameStart >= contentEnd
        || !OrgCharacters.startsWithIgnoringCase(source.text(), start, FOOTNOTE)) {
      return -1;
    }
    int nameEnd = OrgCharacters.nameEnd(source.text(), nameStart, contentEnd);
    return nameEnd > nameStart && nameEnd < contentEnd && source.charAt(nameEnd) == ']'
        ? nameEnd
        : -1;
  }

  private ClosingLines closingLines() {
    if (closingLines == null) {
      closingLines = new ClosingLines(drawers, blocks, sectionStart, sectionEnd);
    }
    return closingLines;
  }

  /** Takes the next line and those after it that are alike. */
  private Span takeLines(Frame frame, IntPredicate alike) {
    int first = frame.line++;
    while (frame.line < frame.endLine && alike.test(frame.line)) {
      frame.line++;
    }
    return linesSpan(first, frame.line);
  }

  /** Reads a paragraph that starts on the next line, at an offset that may be inside the line. */
  private void readParagraph(Frame frame, int start) {
    Span taken = takeLines(frame, line -> goesOn(line, frame.endLine));
    frame.children.add(new Paragraph(new Span(start, taken.end())));
  }

  /** Returns whether a line belongs to the paragraph of the line before it. */
  private boolean goesOn(int line, int limit) {
    return switch (kind(line, limit)) {
      case TEXT -> true;
      case KEYWORD -> !blocks.interruptsParagraph(line);
      default -> false;
    };
  }

  /** The formulas belong to the table when they follow it directly. */
  private void readTable(Frame frame) {
    int first = frame.line;
    List<Node> children = new ArrayList<>();
    while (frame.line < frame.endLine && tables.isRow(frame.line)) {
      children.add(tables.row(frame.line++));
    }
    while (frame.line < frame.endLine && blocks.isTableFormula(frame.line)) {
      children.add(blocks.keywordLine(frame.line++));
    }
    frame.children.add(new Table(linesSpan(first, frame.line), children));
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
        last + 1,
        new Frame(
            lines.start(first),
            drawers.drawerLine(first),
            first + 1,
            last,
            drawers.endLine(last),
            lines.end(last),
            Drawer::new));
  }

  /** A block runs to the first end with its name, so a block never contains one of its own name. */
  private void openBlock(Frame frame) {
    int first = frame.line;
    String name = blocks.beginName(first).orElseThrow();
    int last = closingLines().blockEnd(name, first, frame.endLine);
    List<Node> children = blocks.blockLine(first, true);
    int contentsLine = first + 1;
    if (contentsLine < last && (LITERAL_BLOCKS.contains(name) || name.equals(VERSE))) {
      Span contents = linesSpan(contentsLine, last);
      children.add(
          name.equals(VERSE) ? new Paragraph(contents) : new Token(contents, TokenKind.TEXT));
      contentsLine = last;
    }
    open(
        frame,
        last + 1,
        new Frame(
            lines.start(first),
            children,
            contentsLine,
            last,
            blocks.blockLine(last, false),
            lines.end(last),
            Block::new));
  }

  private void openList(Frame frame) {
    int first = frame.line;
    if (frame.list == null || !frame.list.isItem(first)) {
      frame.list =
          ListStructure.read(lines, items, drawers, blocks, closingLines(), first, frame.endLine);
    }
    // Blank lines after the last item are not in the list, nor in the item.
    int last = lastText(first, frame.list.listEnd(first, frame.endLine));
    Frame list =
        new Frame(
            lines.start(first),
            new ArrayList<>(),
            first,
            last + 1,
            List.of(),
            lines.end(last),
            (span, children) ->
                new PlainList(span, children.stream().map(ListItem.class::cast).toList()));
    list.list = frame.list;
    list.readsItems = true;
    open(frame, last + 1, list);
  }

  private void openItem(Frame list) {
    int first = list.line;
    int endLine = Math.min(list.list.itemEnd(first), list.endLine);
    Frame item = openText(list, items.firstLine(first), first, endLine, ListItem::new);
    item.list = list.list;
  }

  /**
   * A definition ends at the next one, at two blank lines or with the element that contains it
   * (oracle {@code syntax/footnotes.org}).
   */
  private void openFootnote(Frame frame) {
    int first = frame.line;
    int contentEnd = lines.contentEnd(first);
    int endLine = first + 1;
    while (endLine < frame.endLine
        && footnoteNameEnd(endLine) < 0
        && !(lines.isBlank(endLine) && endLine + 1 < frame.endLine && lines.isBlank(endLine + 1))) {
      endLine++;
    }
    int nameEnd = footnoteNameEnd(first);
    LineTokens tokens = new LineTokens(source, lines.start(first));
    tokens
        .take(TokenKind.DELIMITER, tokens.at() + FOOTNOTE.length())
        .take(TokenKind.NAME, nameEnd)
        .take(TokenKind.DELIMITER, nameEnd + 1);
    if (Blanks.skip(source, tokens.at(), contentEnd) < contentEnd) {
      tokens.takeBlanks(contentEnd);
    }
    openText(frame, tokens, first, lastText(first, endLine) + 1, FootnoteDefinition::new);
  }

  /** Opens an element whose text may start on its first line, after some parts of its own. */
  private Frame openText(
      Frame parent,
      LineTokens parts,
      int first,
      int endLine,
      BiFunction<Span, List<Node>, Node> maker) {
    boolean text =
        Blanks.skip(source, parts.at(), lines.contentEnd(first)) < lines.contentEnd(first);
    if (!text) {
      parts.finish(lines.contentEnd(first), lines.end(first));
    }
    Frame frame =
        new Frame(
            lines.start(first),
            parts.nodes(),
            text ? first : first + 1,
            endLine,
            List.of(),
            lines.end(endLine - 1),
            maker);
    if (text) {
      // Whatever it looks like: an element starts at the start of a line.
      readParagraph(frame, parts.at());
    }
    open(parent, endLine, frame);
    return frame;
  }

  /** Returns the last line before {@code endLine} that is not blank, or {@code first}. */
  private int lastText(int first, int endLine) {
    int last = endLine - 1;
    while (last > first && lines.isBlank(last)) {
      last--;
    }
    return last;
  }

  private void open(Frame parent, int nextLine, Frame child) {
    parent.line = nextLine;
    open.push(child);
  }

  private Span linesSpan(int first, int endLine) {
    return new Span(lines.start(first), lines.offset(endLine));
  }
}
