package orgami.orgcore.parser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Section;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.ZerothSection;

/**
 * Reads a text as an Org document.
 *
 * <p>The parser is total and lossless (SAFETY S1, S2): every text gives a document, without
 * exception, whose nodes tile the text. It is deterministic, and its time is linear in the text.
 *
 * <p>The keywords are those of the settings. The parser does not look for {@code #+TODO:} lines:
 * the caller merges them into the settings.
 */
public final class OrgParser {
  private static final char BYTE_ORDER_MARK = '\uFEFF';

  private final SourceText source;
  private final Optional<Token> byteOrderMark;
  private final Lines lines;
  private final HeadlineParser headlines;
  private final PlanningParser planning;
  private final DrawerParser drawers;
  private final SectionParser sections;

  /** Entries whose end is not known yet, innermost first. Their levels decrease. */
  private final Deque<OpenEntry> open = new ArrayDeque<>();

  private final List<Entry> topEntries = new ArrayList<>();

  private OrgParser(SourceText source, SyntaxSettings settings) {
    this.source = source;
    // Emacs removes the mark when it reads the file, so a headline may follow it.
    int start = source.length() > 0 && source.charAt(0) == BYTE_ORDER_MARK ? 1 : 0;
    this.byteOrderMark =
        start == 0
            ? Optional.empty()
            : Optional.of(new Token(new Span(0, 1), TokenKind.BYTE_ORDER_MARK));
    this.lines = new Lines(source, start);
    this.headlines = new HeadlineParser(source, settings);
    this.planning = new PlanningParser(source);
    this.drawers = new DrawerParser(lines);
    this.sections = new SectionParser(lines, drawers);
  }

  public static Document parse(SourceText source, SyntaxSettings settings) {
    return new OrgParser(source, settings).parse();
  }

  private Document parse() {
    int line = nextHeadline(0);
    Optional<ZerothSection> zerothSection = Optional.empty();
    if (lines.count() > 0 && lines.start(0) < lines.offset(line)) {
      zerothSection =
          Optional.of(
              new ZerothSection(
                  new Span(lines.start(0), lines.offset(line)), sections.parseZerothSection(line)));
    }
    while (line < lines.count()) {
      int next = nextHeadline(line + 1);
      addEntry(line, next);
      line = next;
    }
    closeEntries(1, source.length());
    return new Document(source, byteOrderMark, zerothSection, topEntries);
  }

  /** Returns the first line, from a given one, that is a headline, or the number of lines. */
  private int nextHeadline(int from) {
    int line = from;
    while (line < lines.count()
        && HeadlineParser.level(source, lines.start(line), lines.contentEnd(line)) == 0) {
      line++;
    }
    return line;
  }

  /** Opens the entry of the headline on {@code line}; {@code next} is the line of the next one. */
  private void addEntry(int line, int next) {
    int start = lines.start(line);
    HeadlineLine headline = headlines.parse(start, lines.contentEnd(line), lines.end(line));
    closeEntries(headline.level(), start);
    OpenEntry entry = new OpenEntry(headline);
    int body = line + 1;
    if (body < next && planning.isPlanningLine(lines.start(body), lines.contentEnd(body))) {
      entry.planning =
          Optional.of(planning.parse(lines.start(body), lines.contentEnd(body), lines.end(body)));
      body++;
    }
    int drawerEnd = drawers.propertyDrawerEnd(body, next);
    if (drawerEnd >= 0) {
      entry.propertyDrawer = Optional.of(drawers.propertyDrawer(body, drawerEnd));
      body = drawerEnd + 1;
    }
    if (body < next) {
      entry.section =
          Optional.of(
              new Section(
                  new Span(lines.start(body), lines.offset(next)), sections.parse(body, next)));
    }
    open.push(entry);
  }

  /** Ends, at an offset, the open entries of this level and of the deeper ones. */
  private void closeEntries(int level, int end) {
    while (!open.isEmpty() && open.peek().headline.level() >= level) {
      Entry entry = open.pop().close(end);
      (open.isEmpty() ? topEntries : open.peek().entries).add(entry);
    }
  }

  private static final class OpenEntry {
    private final HeadlineLine headline;
    private Optional<PlanningLine> planning = Optional.empty();
    private Optional<PropertyDrawer> propertyDrawer = Optional.empty();
    private Optional<Section> section = Optional.empty();
    private final List<Entry> entries = new ArrayList<>();

    private OpenEntry(HeadlineLine headline) {
      this.headline = headline;
    }

    private Entry close(int end) {
      return new Entry(
          new Span(headline.span().start(), end),
          headline,
          planning,
          propertyDrawer,
          section,
          entries);
    }
  }
}
