package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageRow.Body;
import orgami.app.journal.PageRow.Box;
import orgami.app.journal.PageRow.BoxPlace;
import orgami.app.journal.PageRow.Facts;
import orgami.app.journal.PageRow.Fixed;
import orgami.app.journal.PageRow.Heading;
import orgami.app.journal.PageRow.Rule;
import orgami.app.journal.PageRow.Title;
import orgami.app.model.DateMark;
import orgami.app.model.ParagraphLines;
import orgami.app.model.TitleRun.Style;
import orgami.app.model.ViewRows;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.ItemPlace;
import orgami.engine.preferences.PagePreferences;
import orgami.engine.preferences.PagePreferences.Fact;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.StartupPreferences.Folding;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Element;
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Table;

/**
 * What a {@link PageView} shows: an entry with those below it, or a whole file. Immutable, made
 * from parsed text and settings; it may be made on any thread. {@link PageView} says what is left
 * out.
 *
 * <p>Every offset is one of the text of the file, also for the page of an entry.
 *
 * <p>A paragraph or a block of more than {@value #PART_LINES} lines, or {@value #PART_LENGTH}
 * characters, is several rows, so that none is much higher than a window. Markup that goes on over
 * such a cut is shown as written. Lists that are more than {@value #MAX_INDENT} deep are shown as
 * written too.
 */
public final class PageContent {
  static final int PART_LINES = ParagraphLines.PART_LINES;
  static final int PART_LENGTH = ParagraphLines.PART_LENGTH;
  static final int MAX_INDENT = ParagraphLines.MAX_INDENT;

  /** A line between the rows of a table, as it is drawn. */
  private static final Pattern TABLE_RULE = Pattern.compile("[─┼]+");

  private final SourceText source;
  private final String key;
  private final Title title;
  private final List<PageRow> rows;

  /** What is said of an entry with its title. */
  private final Set<Fact> facts;

  private final Optional<Set<String>> foldedAtStart;

  private PageContent(
      SourceText source,
      String key,
      Title title,
      List<PageRow> rows,
      Set<Fact> facts,
      Optional<Set<String>> foldedAtStart) {
    this.source = source;
    this.key = key;
    this.title = title;
    this.rows = List.copyOf(rows);
    this.facts = Set.copyOf(facts);
    this.foldedAtStart = foldedAtStart.map(Set::copyOf);
  }

  /**
   * Reads an entry with those below it.
   *
   * @param entry one of the entries of the file
   * @param today what the dates are said from
   */
  public static PageContent of(
      FileOutline file,
      EntryInfo entry,
      Preferences preferences,
      Messages messages,
      LocalDate today) {
    int index = file.entries().indexOf(entry);
    if (index < 0) {
      throw new IllegalArgumentException("not an entry of the file");
    }
    Reader reader = reader(file, preferences, messages, today);
    Title title =
        new Title(
            Optional.of(entry),
            entry.entry().span().start(),
            reader.title(entry),
            reader.facts(entry));
    String key =
        Stream.concat(entry.outlinePath().stream(), Stream.of(words(title.runs())))
            .collect(Collectors.joining("\n", key(file) + "\n", ""));
    return reader.read(key, title, index);
  }

  /**
   * Reads a whole file.
   *
   * @param name what the page is called: the title of the file, or its name
   */
  public static PageContent of(
      FileOutline file, String name, Preferences preferences, Messages messages, LocalDate today) {
    Title title =
        new Title(
            Optional.empty(),
            0,
            name.isEmpty() ? List.of() : List.of(new PageRun(name, Set.of(), 0, Optional.empty())),
            Facts.NONE);
    return reader(file, preferences, messages, today).read(key(file), title, -1);
  }

  private static Reader reader(
      FileOutline file, Preferences preferences, Messages messages, LocalDate today) {
    return new Reader(
        file, ViewRows.whole(preferences, messages, today), messages, preferences.ui().page());
  }

  private static String key(FileOutline file) {
    Path path = file.file().path();
    return path.toString();
  }

  /** The words of a title that a checked box or a moved date does not change. */
  private static String words(List<PageRun> runs) {
    return runs.stream()
        .filter(run -> !run.styles().contains(Style.ANNOTATION))
        .map(PageRun::text)
        .collect(Collectors.joining())
        .strip();
  }

  /** The text of the file, in which all offsets are. */
  public SourceText source() {
    return source;
  }

  public Title title() {
    return title;
  }

  /** What is under the title, in the order of the text. */
  public List<PageRow> rows() {
    return rows;
  }

  /** Whether something is said of the entries of the page. The rows have it in any case. */
  boolean shows(Fact fact) {
    return facts.contains(fact);
  }

  /** What the page says of an entry, of what there is to say. */
  Facts shown(Facts all) {
    return new Facts(
        shows(Fact.STATE) ? all.keyword() : Optional.empty(),
        shows(Fact.PRIORITY) ? all.priority() : Optional.empty(),
        shows(Fact.TAGS) ? all.tags() : List.of(),
        shows(Fact.DATES) ? all.dates() : List.of());
  }

  /** The same for each state of the page. */
  String key() {
    return key;
  }

  /**
   * The keys of the headings that the file wants folded when it is opened; nothing if the
   * preferences do not ask for that.
   */
  Optional<Set<String>> foldedAtStart() {
    return foldedAtStart;
  }

  /**
   * Returns the first lines under the title as plain words, those of the file, for a preview: a
   * link is its description or else its target, and there is no mark of the syntax. Empty lines are
   * left out.
   *
   * @param count how many lines at most
   */
  public List<String> firstLines(int count) {
    return lines(count, _ -> true).stream().map(Line::text).toList();
  }

  /**
   * Returns the same lines of some of the rows as one text, which has the ends of lines that the
   * page has: those of a paragraph are joined as they are there.
   */
  String firstText(int count, Predicate<PageRow> wanted) {
    return lines(count, wanted).stream()
        .map(line -> line.text() + (line.goesOn() ? ParagraphLines.JOIN : '\n'))
        .collect(Collectors.joining())
        .strip();
  }

  /**
   * A line of the file in plain words.
   *
   * @param goesOn whether the page joins the next one to it
   */
  private record Line(String text, boolean goesOn) {
    @Override
    public String toString() {
      return "Line[goesOn=" + goesOn + "]";
    }
  }

  private List<Line> lines(int count, Predicate<PageRow> wanted) {
    List<Line> lines = new ArrayList<>();
    for (PageRow row : rows) {
      if (!wanted.test(row)) {
        continue;
      }
      Map<Integer, StringBuilder> words = new LinkedHashMap<>();
      Link last = null;
      for (PageRun run : row.runs()) {
        Link link = run.link().orElse(null);
        String text = run.text();
        if (link != null && link.description().isEmpty()) {
          // A page has the brackets of some of them.
          text = link == last ? "" : source.text(link.target()).replaceAll("\\s+", " ");
        }
        last = link;
        words
            .computeIfAbsent(source.positionAt(run.start()).line(), _ -> new StringBuilder())
            .append(text);
      }
      int left = words.size();
      for (StringBuilder line : words.values()) {
        left--;
        String text = line.toString().strip();
        if (text.isEmpty() || TABLE_RULE.matcher(text).matches()) {
          continue;
        }
        if (lines.size() == count) {
          return lines;
        }
        lines.add(
            new Line(text, left > 0 && line.charAt(line.length() - 1) == ParagraphLines.JOIN));
      }
    }
    return lines;
  }

  /** Whether it is another state of the same page: that of the same entry, or of the same file. */
  public boolean isOfSamePage(PageContent other) {
    return key.equals(other.key);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "PageContent[rows=" + rows.size() + "]";
  }

  /** Makes the rows. */
  private static final class Reader {
    private final FileOutline file;
    private final SourceText source;
    private final ViewRows words;
    private final Messages messages;
    private final PagePreferences preferences;
    private final List<PageRow> rows = new ArrayList<>();
    private int depth;
    private Optional<EntryInfo> entry = Optional.empty();

    /** Whether the lines of the text are kept as they are in the file. */
    private boolean verse;

    Reader(FileOutline file, ViewRows words, Messages messages, PagePreferences preferences) {
      this.file = file;
      this.source = file.file().document().source();
      this.words = words;
      this.messages = messages;
      this.preferences = preferences;
    }

    /** One heading that the next ones may be in. */
    private record Open(int level, String key) {}

    /**
     * @param index of the entry of the page, or -1 for the file
     */
    PageContent read(String key, Title title, int index) {
      List<EntryInfo> entries = file.entries();
      int root = index < 0 ? 0 : entries.get(index).entry().level();
      if (index < 0) {
        file.file()
            .document()
            .zerothSection()
            .ifPresent(section -> elements(section.elements(), 0));
      } else {
        section(entries.get(index));
      }
      Deque<Open> open = new ArrayDeque<>();
      open.push(new Open(root, key));
      Map<String, Integer> seen = new HashMap<>();
      for (int i = index + 1; i < entries.size(); i++) {
        EntryInfo info = entries.get(i);
        int level = info.entry().level();
        if (level <= root) {
          break;
        }
        while (open.peek().level() >= level) {
          open.pop();
        }
        List<PageRun> runs = title(info);
        String path = open.peek().key() + "\n" + words(runs);
        path += "\n" + seen.merge(path, 1, Integer::sum);
        depth = open.size();
        open.push(new Open(level, path));
        int at = rows.size();
        section(info);
        rows.add(
            at,
            new Heading(
                depth,
                Optional.of(info),
                info.entry().span().start(),
                runs,
                facts(info),
                path,
                rows.size() == at && info.entry().entries().isEmpty()));
      }
      return new PageContent(
          source,
          key,
          title,
          rows,
          Set.copyOf(preferences.facts()),
          switch (preferences.sections()) {
            case OPEN -> Optional.empty();
            case STARTUP -> Optional.of(foldedAtStart());
          });
    }

    /**
     * What {@code #+STARTUP:} folds, or else the preferences. A section is folded with those below
     * it: where these are to be seen, its own text is seen too.
     */
    private Set<String> foldedAtStart() {
      Folding folding = file.file().settings().folded();
      return rows.stream()
          .filter(Heading.class::isInstance)
          .map(Heading.class::cast)
          .filter(heading -> !heading.empty() && isFolded(heading.entry().orElseThrow(), folding))
          .map(Heading::key)
          .collect(Collectors.toSet());
    }

    private static boolean isFolded(EntryInfo entry, Folding folding) {
      int level = entry.entry().level();
      return switch (folding) {
        case FOLD -> true;
        case CONTENT -> entry.entry().entries().isEmpty();
        case TWO_LEVELS -> level >= 2;
        case THREE_LEVELS -> level >= 3;
        case FOUR_LEVELS -> level >= 4;
        case FIVE_LEVELS -> level >= 5;
        case NO_FOLD, SHOW_EVERYTHING -> false;
      };
    }

    private void section(EntryInfo info) {
      entry = Optional.of(info);
      info.entry().section().ifPresent(section -> elements(section.elements(), 0));
    }

    List<PageRun> title(EntryInfo info) {
      HeadlineLine line = info.entry().headline();
      List<PageRun> runs = new ArrayList<>();
      // For Org the word that comments an entry out is no part of the title: it is shown.
      line.commentKeyword()
          .filter(word -> line.title().filter(title -> title.contains(word)).isEmpty())
          .ifPresent(word ->
              runs.add(
                  new PageRun(
                      source.text(word) + " ",
                      Set.of(Style.ANNOTATION),
                      word.start(),
                      Optional.empty())));
      line.title()
          .ifPresent(title -> {
            Optional<Span> cookie = line.cookieInTitle();
            if (cookie.isPresent()) {
              // The priority is shown elsewhere.
              List<PageRun> before =
                  PageRuns.of(source, new Span(title.start(), cookie.get().start()));
              runs.addAll(before);
              if (!before.isEmpty() && cookie.get().end() < title.end()) {
                runs.add(new PageRun(" ", Set.of(), cookie.get().end(), Optional.empty()));
              }
              runs.addAll(PageRuns.of(source, new Span(cookie.get().end(), title.end())));
            } else {
              runs.addAll(PageRuns.of(source, title));
            }
          });
      if (runs.isEmpty()) {
        runs.add(
            new PageRun(
                messages.text("list.untitled"),
                Set.of(Style.ANNOTATION),
                info.entry().span().start(),
                Optional.empty()));
      }
      return runs;
    }

    Facts facts(EntryInfo info) {
      return new Facts(
          info.keyword().map(word -> ViewRows.keyword(info, word)),
          ViewRows.priority(info),
          info.ownTags().stream().map(words::tag).toList(),
          Stream.of(DateMark.Kind.SCHEDULED, DateMark.Kind.DEADLINE, DateMark.Kind.CLOSED)
              .map(kind -> words.date(info, kind))
              .flatMap(Optional::stream)
              .toList());
    }

    private void elements(List<Element> elements, int indent) {
      for (Element element : elements) {
        switch (element) {
          case PropertyDrawer _, Drawer _, Clock _, Comment _, KeywordLine _, BlankLines _ -> {}
          case Paragraph paragraph ->
              paragraph(paragraph.span(), indent, Optional.empty(), Optional.empty(), List.of());
          // A quotation is text, with a margin.
          case Block block when !block.elements().isEmpty() -> {
            boolean outer = verse;
            verse = block.name().map(source::text).filter("verse"::equalsIgnoreCase).isPresent();
            elements(block.elements(), indent + 1);
            verse = outer;
          }
          case PlainList list -> list.items().forEach(item -> item(item, indent + 1));
          case FootnoteDefinition note -> footnote(note, indent + 1);
          case Block block ->
              lines(
                  block.contents(),
                  indent,
                  block
                      .name()
                      .map(source::text)
                      .filter("src"::equalsIgnoreCase)
                      .flatMap(_ -> block.parameters())
                      .map(source::text)
                      .map(text -> text.strip().split("\\s", 2)[0])
                      .filter(text -> !text.isEmpty() && !text.startsWith(":")),
                  false);
          case FixedWidth fixed -> lines(fixed.span(), indent, Optional.empty(), true);
          case Table table -> table(table, indent);
          case HorizontalRule rule -> rows.add(new Rule(depth, entry, rule.span().start(), indent));
        }
      }
    }

    // --- Text and lists --------------------------------------------------------

    private void paragraph(
        Span span, int indent, Optional<String> mark, Optional<Box> box, List<PageRun> before) {
      Optional<String> itsMark = mark;
      Optional<Box> itsBox = box;
      List<PageRun> first = before;
      for (Span part : ParagraphLines.parts(source, ParagraphLines.stripped(source, span))) {
        List<PageRun> runs = new ArrayList<>(first);
        List<PageRun> text = PageRuns.of(source, part);
        runs.addAll(verse || preferences.keepLineBreaks() ? text : PageRuns.joined(text));
        rows.add(new Body(depth, entry, part.start(), runs, indent, itsMark, itsBox));
        itsMark = Optional.empty();
        itsBox = Optional.empty();
        first = List.of();
      }
    }

    private void item(ListItem item, int indent) {
      if (indent > MAX_INDENT) {
        lines(item.span(), indent, Optional.empty(), false);
        return;
      }
      String bullet = source.text(item.bullet());
      String mark = item.ordered(source) ? bullet : PageRow.BULLET;
      Optional<Box> box =
          item.checkboxState(source).map(state -> new Box(state, place(item.bullet().start())));
      List<PageRun> term = new ArrayList<>();
      item.term()
          .ifPresent(span -> {
            for (PageRun run : PageRuns.of(source, span)) {
              Set<Style> styles =
                  Stream.concat(run.styles().stream(), Stream.of(Style.BOLD))
                      .collect(Collectors.toSet());
              term.add(new PageRun(run.text(), styles, run.start(), run.link(), run.date()));
            }
            term.add(new PageRun(" – ", Set.of(), span.end(), Optional.empty()));
          });
      List<Element> elements = item.elements();
      if (!elements.isEmpty() && elements.getFirst() instanceof Paragraph(Span span)) {
        paragraph(span, indent, Optional.of(mark), box, term);
        elements = elements.subList(1, elements.size());
      } else {
        int start = Math.max(item.bullet().end(), item.checkbox().map(Span::end).orElse(0));
        rows.add(new Body(depth, entry, start, term, indent, Optional.of(mark), box));
      }
      elements(elements, indent);
    }

    /** Where an item is, as {@code Part} of the operations counts the lines of an entry. */
    private BoxPlace place(int offset) {
      int line = source.positionAt(offset).line();
      int mark = file.file().document().byteOrderMark().isPresent() ? 1 : 0;
      int start = Math.max(source.lineStart(line), mark);
      String text = source.text(new Span(start, source.lineContentEnd(line)));
      return new BoxPlace(
          start,
          entry,
          entry
              .map(info -> ItemPlace.inEntry(line - info.line(), text))
              .orElseGet(() -> ItemPlace.inFile(line, text)));
    }

    private void footnote(FootnoteDefinition note, int indent) {
      String mark = "[" + note.name().map(source::text).orElse("") + "]";
      List<Element> elements =
          note.children().stream()
              .filter(Element.class::isInstance)
              .map(Element.class::cast)
              .toList();
      if (!elements.isEmpty() && elements.getFirst() instanceof Paragraph(Span span)) {
        paragraph(span, indent, Optional.of(mark), Optional.empty(), List.of());
        elements = elements.subList(1, elements.size());
      } else {
        rows.add(
            new Body(
                depth,
                entry,
                note.span().start(),
                List.of(),
                indent,
                Optional.of(mark),
                Optional.empty()));
      }
      elements(elements, indent);
    }

    // --- Fixed width -----------------------------------------------------------

    /**
     * Adds lines as they are, without the margin that all of them have.
     *
     * @param colons whether each starts with a colon and a space, which are not shown
     */
    private void lines(Span span, int indent, Optional<String> caption, boolean colons) {
      if (span.isEmpty()) {
        return;
      }
      int first = source.positionAt(span.start()).line();
      List<Span> lines = new ArrayList<>();
      int margin = Integer.MAX_VALUE;
      for (int i = first; i < source.lineCount() && source.lineStart(i) < span.end(); i++) {
        int start = Math.max(source.lineStart(i), span.start());
        int end = Math.max(start, Math.min(span.end(), source.lineContentEnd(i)));
        if (end > start && source.charAt(end - 1) == '\r') {
          end--;
        }
        if (colons) {
          start = afterBlanks(start, end) + 1;
          start = Math.min(end, start < end && source.charAt(start) == ' ' ? start + 1 : start);
        }
        int text = afterBlanks(start, end);
        if (text < end) {
          margin = Math.min(margin, text - start);
        }
        lines.add(new Span(start, end));
      }
      List<List<PageRun>> shown = new ArrayList<>();
      for (Span line : lines) {
        Span rest = new Span(Math.min(line.end(), line.start() + margin(margin)), line.end());
        // A line without an end would be laid out as one, however long.
        for (Span part : ParagraphLines.parts(source, rest)) {
          shown.add(
              List.of(new PageRun(source.text(part), Set.of(), part.start(), Optional.empty())));
        }
      }
      fixed(shown, span.start(), indent, Fixed.Kind.BLOCK, caption);
    }

    private static int margin(int found) {
      return found == Integer.MAX_VALUE ? 0 : found;
    }

    private int afterBlanks(int start, int end) {
      int at = start;
      while (at < end && (source.charAt(at) == ' ' || source.charAt(at) == '\t')) {
        at++;
      }
      return at;
    }

    private void table(Table table, int indent) {
      List<TableLine> lines = new ArrayList<>();
      List<Integer> widths = new ArrayList<>();
      for (var row : table.rows()) {
        List<List<PageRun>> cells = new ArrayList<>();
        for (Span cell : row.cells()) {
          List<PageRun> runs = PageRuns.of(source, cell);
          int width = width(PageRuns.shown(runs));
          int column = cells.size();
          cells.add(runs);
          if (column == widths.size()) {
            widths.add(width);
          } else {
            widths.set(column, Math.max(widths.get(column), width));
          }
        }
        lines.add(new TableLine(row.span().start(), row.isRule(), cells));
      }
      List<List<PageRun>> shown = new ArrayList<>();
      for (TableLine line : lines) {
        List<PageRun> runs = new ArrayList<>();
        int at = line.start();
        for (int i = 0; i < widths.size(); i++) {
          if (i > 0) {
            runs.add(drawn(line.rule() ? "─┼─" : " │ ", at));
          }
          if (line.rule()) {
            runs.add(drawn("─".repeat(widths.get(i)), at));
            continue;
          }
          List<PageRun> cell = i < line.cells().size() ? line.cells().get(i) : List.of();
          runs.addAll(cell);
          at = cell.isEmpty() ? at : cell.getLast().start() + cell.getLast().text().length();
          int missing = widths.get(i) - width(PageRuns.shown(cell));
          if (missing > 0 && i < widths.size() - 1) {
            runs.add(drawn(" ".repeat(missing), at));
          }
        }
        shown.add(runs);
      }
      fixed(shown, table.span().start(), indent, Fixed.Kind.TABLE, Optional.empty());
    }

    private record TableLine(int start, boolean rule, List<List<PageRun>> cells) {}

    /** What is not in the file, at the place that it is next to. */
    private static PageRun drawn(String text, int start) {
      return new PageRun(text, Set.of(Style.ANNOTATION), start, Optional.empty());
    }

    private static int width(String text) {
      return text.codePointCount(0, text.length());
    }

    private void fixed(
        List<List<PageRun>> lines,
        int start,
        int indent,
        Fixed.Kind kind,
        Optional<String> caption) {
      for (int from = 0; from < lines.size(); from += PART_LINES) {
        int to = Math.min(lines.size(), from + PART_LINES);
        List<PageRun> runs = new ArrayList<>();
        for (int i = from; i < to; i++) {
          List<PageRun> line = lines.get(i);
          runs.addAll(line);
          if (i < to - 1) {
            PageRun last = line.isEmpty() ? null : line.getLast();
            int at = last == null ? start : last.start() + last.text().length();
            runs.add(new PageRun("\n", Set.of(), at, Optional.empty()));
          }
        }
        rows.add(
            new Fixed(
                depth,
                entry,
                lines.get(from).isEmpty() ? start : lines.get(from).getFirst().start(),
                runs,
                indent,
                kind,
                from == 0 ? caption : Optional.empty(),
                from == 0,
                to == lines.size()));
      }
    }
  }
}
