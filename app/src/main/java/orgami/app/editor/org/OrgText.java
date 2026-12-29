package orgami.app.editor.org;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Function;
import orgami.app.editor.LineStyler;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextLine;
import orgami.app.editor.text.TextPoint;
import orgami.engine.settings.Settings;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Trees;

/**
 * The text of the editor as Org reads it, kept up to date edit by edit.
 *
 * <p>The text is cut before each headline, because headlines win over everything
 * (plan/ORG-FORMAT.md §1): what a part means depends on its own lines, on the task keywords of the
 * file, and on whether the line ends of the file are mixed. An edit makes void the parts it
 * touches, and all of them if it changes one of the two others. A part is parsed when something of
 * it is asked for.
 */
final class OrgText implements LineStyler {
  private static final List<String> DECLARATIONS = List.of("todo:", "seq_todo:", "typ_todo:");

  private final TextDocument document;
  private Function<Document, Settings> settings;
  private TodoKeywords keywords;
  private SyntaxSettings syntax;

  /** In order; they tile the lines of the document. */
  private List<Part> parts = new ArrayList<>();

  /** The numbers of lines that end with {@code \n} and with {@code \r\n}. */
  private int lineFeeds;

  private int carriageReturns;

  /** How many times a part was parsed, for the tests. */
  int parses;

  /** A line that can hide those after it, down to {@code last}. */
  record Fold(int first, int last, boolean drawer) {}

  /**
   * What an edit did.
   *
   * @param first the first line whose meaning may have changed
   * @param end the line after the last one, except for a change of the keywords
   * @param reshaped whether the outline has other levels or other lengths
   */
  record Update(int first, int end, boolean reshaped) {}

  /** A headline and the lines up to the next one, or the lines before the first headline. */
  private static final class Part {
    private int start;
    private final int lines;

    /** 0 for the lines before the first headline. */
    private final int level;

    private int lineFeeds;
    private int carriageReturns;

    /** Whether a line looks like a declaration of keywords. */
    private boolean declares;

    private Document tree;
    private LinePainter painter;
    private LineStyle[] styles;

    /** By lines of the part. */
    private List<Fold> folds;

    Part(int start, int lines, int level) {
      this.start = start;
      this.lines = lines;
      this.level = level;
    }

    int end() {
      return start + lines;
    }

    void forget() {
      tree = null;
      painter = null;
      styles = null;
      folds = null;
    }
  }

  /**
   * @param settings see {@link OrgMode#install}
   */
  OrgText(TextDocument document, Function<Document, Settings> settings) {
    this.document = document;
    this.settings = settings;
    parts = read(0, document.lineCount());
    count(parts, 1);
    readKeywords();
  }

  void setSettings(Function<Document, Settings> newSettings) {
    settings = newSettings;
    readKeywords();
  }

  // Following the text

  Update follow(TextChange change) {
    int added = change.addedLines();
    int first = partAt(change.start().line());
    int last = partAt(change.oldEnd().line());
    boolean wasMixed = isMixed();
    int end = parts.get(last).end() + added;
    List<Part> made = read(parts.get(first).start, end);
    if (first > 0 && made.getFirst().level == 0) {
      // Its headline is gone: the lines go to the entry above.
      first--;
      made = read(parts.get(first).start, end);
    }

    List<Part> old = parts.subList(first, last + 1);
    count(old, -1);
    count(made, 1);
    boolean declares =
        old.stream().anyMatch(part -> part.declares)
            || made.stream().anyMatch(part -> part.declares);
    boolean reshaped = !sameShape(old, made);
    old.clear();
    parts.addAll(first, made);
    if (added != 0) {
      parts.subList(first + made.size(), parts.size()).forEach(part -> part.start += added);
    }
    boolean otherLineEnds = wasMixed != isMixed();
    if (otherLineEnds) {
      parts.forEach(Part::forget);
    }
    if (declares) {
      readKeywords();
    }
    return otherLineEnds
        ? new Update(0, document.lineCount(), true)
        : new Update(made.getFirst().start, end, reshaped);
  }

  private static boolean sameShape(List<Part> old, List<Part> made) {
    if (old.size() != made.size()) {
      return false;
    }
    for (int i = 0; i < old.size(); i++) {
      if (old.get(i).level != made.get(i).level || old.get(i).lines != made.get(i).lines) {
        return false;
      }
    }
    return true;
  }

  private void count(List<Part> changed, int sign) {
    for (Part part : changed) {
      lineFeeds += sign * part.lineFeeds;
      carriageReturns += sign * part.carriageReturns;
    }
  }

  private boolean isMixed() {
    return lineFeeds > 0 && carriageReturns > 0;
  }

  /** Cuts lines before each headline. */
  private List<Part> read(int from, int to) {
    List<Part> found = new ArrayList<>();
    int start = from;
    int level = level(from);
    for (int line = from + 1; line <= to; line++) {
      int next = line < to ? level(line) : 0;
      if (next > 0 || line == to) {
        Part part = new Part(start, line - start, level);
        look(part);
        found.add(part);
        start = line;
        level = next;
      }
    }
    return found;
  }

  private void look(Part part) {
    for (int line = part.start; line < part.end(); line++) {
      TextLine text = document.lineAt(line);
      switch (text.ending()) {
        case "\n" -> part.lineFeeds++;
        case "\r\n" -> part.carriageReturns++;
        default -> {}
      }
      part.declares |= mayDeclareKeywords(text.content());
    }
  }

  /** The level of a headline, 0 for another line. {@code org-core} says it, line by line. */
  private int level(int line) {
    String text = document.line(line);
    int start = line == 0 && text.startsWith("\uFEFF") ? 1 : 0;
    if (!text.startsWith("*", start)) {
      return 0;
    }
    var entries = OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS).entries();
    return entries.isEmpty() ? 0 : entries.getFirst().level();
  }

  private int partAt(int line) {
    int low = 0;
    int high = parts.size() - 1;
    while (low < high) {
      int middle = (low + high + 1) >>> 1;
      if (parts.get(middle).start <= line) {
        low = middle;
      } else {
        high = middle - 1;
      }
    }
    return low;
  }

  // The keywords

  private static boolean mayDeclareKeywords(String line) {
    int start = 0;
    while (start < line.length() && Character.isWhitespace(line.charAt(start))) {
      start++;
    }
    if (!line.startsWith("#+", start)) {
      return false;
    }
    for (String key : DECLARATIONS) {
      if (line.regionMatches(true, start + 2, key, 0, key.length())) {
        return true;
      }
    }
    return false;
  }

  /** Asks for the keywords again, from the lines that declare them and no other. */
  private void readKeywords() {
    StringBuilder lines = new StringBuilder();
    for (Part part : parts) {
      if (part.declares) {
        // The keywords in force do not change where the declarations are.
        Document tree = part.tree != null ? part.tree : parse(part, SyntaxSettings.DEFAULTS);
        for (KeywordLine line : Trees.all(tree, KeywordLine.class)) {
          Optional<FileKeyword> key = line.fileKeyword(tree.source());
          if (key.filter(OrgText::declaresKeywords).isPresent()) {
            lines.append(tree.text(line).stripTrailing()).append('\n');
          }
        }
      }
    }
    Settings read =
        settings.apply(OrgParser.parse(SourceText.of(lines.toString()), SyntaxSettings.DEFAULTS));
    TodoKeywords old = keywords;
    keywords = read.keywords();
    syntax = read.syntax();
    if (old != null
        && !(old.words().equals(keywords.words()) && old.done().equals(keywords.done()))) {
      parts.forEach(Part::forget);
    }
  }

  private static boolean declaresKeywords(FileKeyword key) {
    return switch (key) {
      case TODO, SEQ_TODO, TYP_TODO -> true;
      default -> false;
    };
  }

  // Parsing

  private Document parse(Part part, SyntaxSettings with) {
    parses++;
    StringBuilder text = new StringBuilder();
    for (int line = part.start; line < part.end(); line++) {
      TextLine source = document.lineAt(line);
      text.append(source.content()).append(source.ending());
    }
    if (isMixed()) {
      // Where line ends are mixed, a carriage return is a character of its line, also in a part
      // where they are all alike: two blank lines, which end everything, tell the parser so.
      text.append("\n\n");
    }
    return OrgParser.parse(SourceText.of(text.toString()), with);
  }

  private Document tree(Part part) {
    if (part.tree == null) {
      part.tree = parse(part, syntax);
    }
    return part.tree;
  }

  @Override
  public LineStyle style(TextDocument of, int line) {
    if (of != document) {
      throw new IllegalArgumentException("another document");
    }
    Part part = parts.get(partAt(line));
    if (part.painter == null) {
      part.painter = new LinePainter(tree(part), keywords::isDone);
      part.styles = new LineStyle[part.lines];
    }
    int index = line - part.start;
    if (part.styles[index] == null) {
      part.styles[index] = part.painter.style(index, document.line(line).length());
    }
    return part.styles[index];
  }

  // What can be folded

  boolean isHeadline(int line) {
    Part part = parts.get(partAt(line));
    return part.start == line && part.level > 0;
  }

  /** The last line that a line can hide: that of its subtree, its drawer or its block. */
  OptionalInt lastOfFold(int line) {
    int index = partAt(line);
    Part part = parts.get(index);
    if (part.start == line && part.level > 0) {
      int last = endOfSubtree(index) - 1;
      return last > line ? OptionalInt.of(last) : OptionalInt.empty();
    }
    return foldsOf(part).stream()
        .filter(fold -> fold.first() == line - part.start)
        .mapToInt(fold -> fold.last() + part.start)
        .findFirst();
  }

  /** The empty line after the last line break of the document stays out of every subtree. */
  private int endOfSubtree(int index) {
    int next = index + 1;
    while (next < parts.size() && parts.get(next).level > parts.get(index).level) {
      next++;
    }
    int end = parts.get(next - 1).end();
    return end == document.lineCount() && document.line(end - 1).isEmpty() ? end - 1 : end;
  }

  /** The headlines directly below another one, whatever the levels that are left out. */
  List<Integer> children(int headline) {
    List<Integer> found = new ArrayList<>();
    int index = partAt(headline);
    int level = Integer.MAX_VALUE;
    for (int at = index + 1;
        at < parts.size() && parts.get(at).level > parts.get(index).level;
        at++) {
      if (parts.get(at).level <= level) {
        level = parts.get(at).level;
        found.add(parts.get(at).start);
      }
    }
    return found;
  }

  /** The drawers of the whole text, in order. */
  List<Fold> drawers() {
    List<Fold> found = new ArrayList<>();
    for (Part part : parts) {
      for (Fold fold : foldsOf(part)) {
        if (fold.drawer()) {
          found.add(new Fold(fold.first() + part.start, fold.last() + part.start, true));
        }
      }
    }
    return found;
  }

  /**
   * What hides everything but the headlines down to a level and the text above the first one: each
   * of them hides the lines up to the next. The highest headlines are always among them.
   */
  List<Fold> overview(int deepest) {
    int shown =
        Math.max(
            deepest,
            parts.stream().mapToInt(part -> part.level).filter(level -> level > 0).min().orElse(0));
    List<Fold> found = new ArrayList<>();
    for (int index = 0; index < parts.size(); index++) {
      if (parts.get(index).level > 0 && parts.get(index).level <= shown) {
        int next = index + 1;
        while (next < parts.size() && parts.get(next).level > shown) {
          next++;
        }
        int end = parts.get(next - 1).end();
        int last =
            end == document.lineCount() && document.line(end - 1).isEmpty() ? end - 2 : end - 1;
        if (last > parts.get(index).start) {
          found.add(new Fold(parts.get(index).start, last, false));
        }
      }
    }
    return found;
  }

  private List<Fold> foldsOf(Part part) {
    if (part.folds == null) {
      List<Fold> found = new ArrayList<>();
      SourceText source = tree(part).source();
      Trees.walk(
          tree(part),
          node -> {
            boolean drawer = node instanceof Drawer || node instanceof PropertyDrawer;
            if (drawer || node instanceof Block) {
              Span span = node.span();
              int first = source.positionAt(span.start()).line();
              found.add(new Fold(first, source.positionAt(span.end() - 1).line(), drawer));
            }
            return !(node instanceof HeadlineLine || node instanceof PropertyDrawer);
          });
      part.folds = Collections.unmodifiableList(found);
    }
    return part.folds;
  }

  // Links

  /** Returns the link that a place is in or at the end of. */
  Optional<LinkText> linkAt(TextPoint point) {
    Part part = parts.get(partAt(point.line()));
    Document tree = tree(part);
    return LinkFinder.at(tree, offset(part, point))
        .map(link ->
            new LinkText(
                tree.source(),
                link,
                point(part, link.span().start()),
                point(part, link.span().end())));
  }

  private TextPoint point(Part part, int offset) {
    var position = tree(part).source().positionAt(offset);
    int line = position.line() + part.start;
    return line < part.end()
        ? new TextPoint(line, position.column())
        : document.endOf(part.end() - 1);
  }

  boolean isInTable(TextPoint point) {
    Part part = parts.get(partAt(point.line()));
    // At the end of a line the character is its line break, which is of the row too.
    return LinkFinder.isInTable(tree(part), offset(part, new TextPoint(point.line(), 0)));
  }

  /** The line of the tree may have less characters where line ends are mixed, never more. */
  private int offset(Part part, TextPoint point) {
    SourceText source = tree(part).source();
    int line = point.line() - part.start;
    return line < source.lineCount()
        ? Math.min(source.length(), source.lineStart(line) + point.column())
        : source.length();
  }

  /** Whether a link would be one for Org if it were in the place of a part of the text. */
  boolean wouldRead(TextPoint start, TextPoint end, String link) {
    Part first = parts.get(partAt(start.line()));
    Part last = parts.get(partAt(end.line()));
    String before = document.text(new TextPoint(first.start, 0), start);
    TextPoint after =
        last.end() < document.lineCount() ? new TextPoint(last.end(), 0) : document.end();
    String all = before + link + document.text(end, after);
    return LinkFinder.at(OrgParser.parse(SourceText.of(all), syntax), before.length())
        .filter(found ->
            found.span().equals(new Span(before.length(), before.length() + link.length())))
        .isPresent();
  }
}
