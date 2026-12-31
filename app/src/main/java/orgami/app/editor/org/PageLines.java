package orgami.app.editor.org;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import orgami.app.controls.TaskMark;
import orgami.app.editor.LineFrame;
import orgami.app.editor.LineFrame.Sign;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.app.editor.LineStyler.Touch;
import orgami.app.model.ParagraphLines;
import orgami.engine.preferences.EditorPreferences;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.BlankLines;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.CheckboxState;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Comment;
import orgami.orgcore.tree.Container;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Leaf;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Table;

/**
 * Gives the lines of a parsed text the look that they have on the page to read, for the page that
 * is written. The text stays what it is: a mark of the syntax is a range without width, and is
 * shown, dimmed, in the paragraph that the caret is in or that the selection has something of. The
 * mark of an item is drawn, always, and its characters are shown only while the caret is among
 * them.
 *
 * <p>What the page to read leaves out takes no room here either, until the caret is there: the
 * lines {@code #+KEY: value} and those around a block, comments, clocks, folded drawers, blank
 * lines. The line of a planning is shown small.
 */
final class PageLines {
  /** A range without width. */
  private static final String HIDDEN = "page-hidden";

  /** A mark of the syntax that is shown. */
  private static final String MARK = "page-run-mark";

  private static final String RUN = "page-run";

  private final Document document;
  private final SourceText source;
  private final LinePainter painter;
  private final boolean keepsLineBreaks;
  private final Predicate<String> isDone;

  /** Whether a title that has a state has the mark of a task. */
  private final boolean marksTasks;

  /** The lines that go on in the text of the one before; null until it is asked. */
  private BitSet joined;

  /** The lines that end on the screen too, by a mark that is not shown on the page to read. */
  private final BitSet broken = new BitSet();

  /** The lines that a further row of a long paragraph starts with. */
  private final BitSet cuts = new BitSet();

  /**
   * @param keepsLineBreaks whether the lines of a paragraph end where they do in the file
   * @param marksTasks whether a title that has a state has the mark of a task
   */
  PageLines(
      Document document,
      Predicate<String> isDone,
      EditorPreferences preferences,
      boolean keepsLineBreaks,
      boolean marksTasks) {
    this.isDone = isDone;
    this.marksTasks = marksTasks;
    this.keepsLineBreaks = keepsLineBreaks;
    this.document = document;
    this.source = document.source();
    this.painter = new LinePainter(document, isDone, preferences, true);
  }

  // --- The lines that make one text --------------------------------------------

  /** Whether a line is shown as one text with the line before it: see {@link ParagraphLines}. */
  boolean joins(int line) {
    readJoins();
    return joined.get(line);
  }

  private void readJoins() {
    if (joined == null) {
      joined = new BitSet();
      join(document, 0, keepsLineBreaks);
    }
  }

  /**
   * @param indent how many lists, quotations and notes the node is in
   * @param kept whether the lines of the text end where they do in the file
   */
  private void join(Node node, int indent, boolean kept) {
    switch (node) {
      case Paragraph paragraph -> join(paragraph.span(), kept);
      case HeadlineLine _, Drawer _, PropertyDrawer _, Table _ -> {}
      case Block block -> {
        boolean verse =
            block.name().map(source::text).filter("verse"::equalsIgnoreCase).isPresent();
        block.elements().forEach(element -> join(element, indent + 1, keepsLineBreaks || verse));
      }
      case PlainList list -> list.items().forEach(item -> join(item, indent + 1, kept));
      case ListItem item -> {
        if (indent <= ParagraphLines.MAX_INDENT) {
          item.elements().forEach(element -> join(element, indent, kept));
        }
      }
      case FootnoteDefinition note ->
          note.children().forEach(child -> join(child, indent + 1, kept));
      case Container container -> container.children().forEach(child -> join(child, indent, kept));
      default -> {}
    }
  }

  private void join(Span paragraph, boolean kept) {
    Span text = ParagraphLines.stripped(source, paragraph);
    int first = lineOf(text.start());
    int last = lastLine(text);
    if (first == last) {
      return;
    }
    for (int line = first + 1; line <= last && !kept; line++) {
      int end = source.lineStart(line) - 1;
      int content = end > 0 && source.charAt(end - 1) == '\r' ? end - 1 : end;
      Span before = new Span(Math.min(source.lineStart(line - 1), content), content);
      if (ParagraphLines.isBroken(source.text(before))) {
        broken.set(line - 1);
      } else {
        joined.set(line);
      }
    }
    for (Span part : ParagraphLines.parts(source, text)) {
      int line = lineOf(part.start());
      if (part.start() > text.start() && part.start() == source.lineStart(line)) {
        joined.clear(line);
        cuts.set(line);
      }
    }
  }

  /** What is asked of one line. */
  private record Asked(int line, String text, int depth, Touch touch, LineStyle plain) {}

  /**
   * Returns the style of a line.
   *
   * @param text the line as the editor has it
   * @param depth how many headlines the line is under, its own included
   * @param foldable whether the line is a headline with something below it
   * @param isFolded whether the lines below a line are folded, by lines of this text
   */
  LineStyle style(
      int line, String text, int depth, Touch touch, boolean foldable, IntPredicate isFolded) {
    // With the line break where the text goes on after it.
    int length = joins(line + 1) ? text.length() + 1 : text.length();
    Asked asked = new Asked(line, text, depth, touch, painter.style(line, length));
    if (line >= source.lineCount()) {
      return blank(asked, 0);
    }
    int start = source.lineStart(line);
    int at = start + blanks(text, 0);
    boolean empty = at >= start + text.length();
    Deque<Container> path = new ArrayDeque<>();
    Leaf leaf = painter.leafAt(empty ? start : at, path);

    int indent = 0;
    for (Container container : path) {
      if (container instanceof Drawer || container instanceof PropertyDrawer) {
        boolean shown = touch.any() || !isFolded.test(lineOf(container.span().start()));
        return note(asked, 0, shown);
      }
      if (container instanceof ListItem
          || container instanceof Block block && isAround(block, line)) {
        indent++;
      }
    }
    for (Container container : path) {
      switch (container) {
        case HeadlineLine headline -> {
          return heading(asked, headline, planning(path), foldable);
        }
        case Table table -> {
          return fixed(asked, indent, lineOf(table.span().start()), lastLine(table.span()), 0);
        }
        case PlanningLine _ -> {
          return note(asked, 0, true);
        }
        case KeywordLine _, Clock _ -> {
          return note(asked, indent, touch.any());
        }
        case Block block when !isAround(block, line) -> {
          return block(asked, block, indent);
        }
        default -> {}
      }
    }
    return switch (leaf) {
      case BlankLines _ -> blank(asked, indent);
      case Comment _ -> note(asked, indent, touch.any());
      case FixedWidth fixed -> {
        int colon = blanks(text, 0) + 1;
        int prefix = colon < text.length() && text.charAt(colon) == ' ' ? colon + 1 : colon;
        yield fixed(asked, indent, lineOf(fixed.span().start()), lastLine(fixed.span()), prefix);
      }
      case HorizontalRule _ ->
          of(asked, List.of("page-body"), frame(asked, indent, true, true), 0, true, false);
      default -> empty ? blank(asked, indent) : body(asked, path, indent);
    };
  }

  /** Whether a line is one of the Org text in a block. */
  private boolean isAround(Block block, int line) {
    return !block.elements().isEmpty()
        && lineOf(block.contents().start()) <= line
        && line <= lastLine(block.contents());
  }

  private int lineOf(int offset) {
    return source.positionAt(offset).line();
  }

  private int lastLine(Span span) {
    return lineOf(Math.max(span.start(), span.end() - 1));
  }

  /** The first column from one on that is no blank. */
  private static int blanks(String text, int from) {
    int at = from;
    while (at < text.length() && (text.charAt(at) == ' ' || text.charAt(at) == '\t')) {
      at++;
    }
    return at;
  }

  private static LineFrame frame(Asked asked, int indent, boolean first, boolean last) {
    return new LineFrame(
        asked.depth(), indent, 0, LineFrame.NONE, 0, false, false, first, last, false);
  }

  // --- The lines ---------------------------------------------------------------

  private LineStyle blank(Asked asked, int indent) {
    return of(
        asked,
        List.of("page-body"),
        away(frame(asked, indent, true, true), !asked.touch().any()),
        0,
        false,
        false);
  }

  /** A line that is not of the text to read. */
  private LineStyle note(Asked asked, int indent, boolean shown) {
    return of(
        asked,
        List.of("page-note"),
        away(frame(asked, indent, true, true), !shown),
        0,
        false,
        false);
  }

  private static LineFrame away(LineFrame frame, boolean away) {
    return new LineFrame(
        frame.depth(),
        frame.indent(),
        frame.signs(),
        frame.sign(),
        frame.prefix(),
        away,
        frame.ground(),
        frame.first(),
        frame.last(),
        frame.checked());
  }

  private static Optional<PlanningLine> planning(Deque<Container> path) {
    return path.stream()
        .filter(Entry.class::isInstance)
        .findFirst()
        .flatMap(entry -> ((Entry) entry).planning());
  }

  private LineStyle heading(
      Asked asked, HeadlineLine headline, Optional<PlanningLine> planning, boolean foldable) {
    int start = source.lineStart(asked.line());
    boolean shown = asked.touch().any();
    int stars = headline.span().start() - start + headline.level();
    int prefix = blanks(asked.text(), Math.min(stars, asked.text().length()));
    Optional<String> keyword = headline.keyword().filter(_ -> marksTasks).map(source::text);
    Sign sign =
        keyword.isPresent()
            ? new LineFrame.Task(
                isDone.test(keyword.get()),
                TaskMark.isRound(planning),
                foldable ? asked.depth() : 0)
            : foldable ? new LineFrame.Triangle(asked.depth()) : LineFrame.NONE;
    return of(
        asked,
        List.of("page-heading", "page-heading-" + Math.min(3, asked.depth())),
        new LineFrame(
            asked.depth(), 0, 0, sign, shown ? 0 : prefix, false, false, true, true, false),
        prefix,
        shown,
        true);
  }

  private LineStyle block(Asked asked, Block block, int indent) {
    int first = lineOf(block.span().start());
    int last = lastLine(block.span());
    boolean mark = asked.line() == first || asked.line() == last;
    if (!block.elements().isEmpty()) {
      return note(asked, indent, asked.touch().any());
    }
    boolean empty = last - first < 2;
    // The language is the caption of the block.
    boolean captioned = empty || block.parameters().filter(span -> !span.isEmpty()).isPresent();
    LineStyle line =
        fixed(asked, indent, captioned ? first : first + 1, empty ? last : last - 1, 0);
    if (!mark) {
      return line;
    }
    boolean shown = asked.touch().any() || empty || captioned && asked.line() == first;
    LineFrame frame = line.frame().orElseThrow();
    List<String> classes = new ArrayList<>(line.classes());
    classes.add("page-block-mark");
    return new LineStyle(classes, line.ranges(), Optional.of(away(frame, !shown)));
  }

  /**
   * A line in a fixed-width face.
   *
   * @param prefix the characters at the start that are marks
   */
  private LineStyle fixed(Asked asked, int indent, int first, int last, int prefix) {
    boolean shown = asked.touch().any();
    return of(
        asked,
        List.of("page-fixed"),
        new LineFrame(
            asked.depth(),
            indent,
            0,
            LineFrame.NONE,
            shown ? 0 : prefix,
            false,
            true,
            asked.line() == first,
            asked.line() == last,
            false),
        prefix,
        shown,
        false);
  }

  private LineStyle body(Asked asked, Deque<Container> path, int indent) {
    int start = source.lineStart(asked.line());
    String text = asked.text();
    ListItem item =
        path.stream()
            .filter(one -> one instanceof ListItem || one instanceof Block)
            .findFirst()
            .filter(ListItem.class::isInstance)
            .map(ListItem.class::cast)
            .orElse(null);
    int prefix = blanks(text, 0);
    Sign sign = LineFrame.NONE;
    boolean own = item != null && lineOf(item.bullet().start()) == asked.line();
    Optional<CheckboxState> state = item == null ? Optional.empty() : item.checkboxState(source);
    if (own) {
      int end =
          Math.max(
              item.bullet().end(),
              Math.max(
                  item.counter().map(Span::end).orElse(0),
                  item.checkbox().map(Span::end).orElse(0)));
      prefix = blanks(text, Math.min(text.length(), end - start));
      Optional<String> number =
          item.ordered(source) ? Optional.of(source.text(item.bullet())) : Optional.empty();
      sign =
          state.isPresent()
              ? new LineFrame.Box(state.get(), number)
              : number.isPresent() ? new LineFrame.Number(number.get()) : new LineFrame.Bullet();
    }
    Leaf leaf =
        painter.leafAt(
            Math.min(source.length() - 1, start + Math.min(prefix, Math.max(0, text.length() - 1))),
            new ArrayDeque<>());
    boolean first = own;
    boolean last = true;
    boolean ofItem = own;
    if (leaf instanceof Paragraph paragraph) {
      readJoins();
      first |= lineOf(paragraph.span().start()) == asked.line() || cuts.get(asked.line());
      last = lastLine(paragraph.span()) == asked.line() || cuts.get(asked.line() + 1);
      ofItem |=
          item != null
              && !item.elements().isEmpty()
              && item.elements().getFirst().equals(paragraph);
    }
    boolean checked = ofItem && state.filter(CheckboxState.CHECKED::equals).isPresent();
    int signs = !own && ofItem && state.isPresent() && item.ordered(source) ? 1 : 0;
    boolean shown = asked.touch().isBefore(prefix);
    LineStyle style =
        of(
            asked,
            item == null ? List.of("page-body") : List.of("page-body", "page-item"),
            new LineFrame(
                asked.depth(),
                own ? indent - 1 : indent,
                signs,
                sign,
                shown ? 0 : prefix,
                false,
                false,
                first,
                last,
                checked),
            prefix,
            shown,
            true);
    return broken.get(asked.line()) && text.endsWith(ParagraphLines.BREAK)
        ? withMark(style, text.length() - ParagraphLines.BREAK.length(), text, asked.touch().any())
        : style;
  }

  /** Makes a mark of the characters at the end of a line. */
  private static LineStyle withMark(LineStyle style, int from, String text, boolean shown) {
    Ranges ranges = new Ranges();
    for (StyledRange range : style.ranges()) {
      ranges.add(range.start(), Math.min(from, range.end()), range.classes());
    }
    ranges.add(from, text.length(), List.of(RUN, shown ? MARK : HIDDEN));
    return new LineStyle(style.classes(), ranges.list(), style.frame());
  }

  // --- The characters ------------------------------------------------------------

  /**
   * Makes the style of a line.
   *
   * @param prefix the characters at the start that are marks of the syntax
   * @param prefixShown whether they are shown
   * @param marks whether the line has other marks
   */
  private static LineStyle of(
      Asked asked,
      List<String> classes,
      LineFrame frame,
      int prefix,
      boolean prefixShown,
      boolean marks) {
    List<String> all = new ArrayList<>(asked.plain().classes());
    all.addAll(List.of("page-row", "page-flow", "page-line"));
    all.addAll(classes);
    Runs runs = new Runs(prefix, prefixShown, marks, asked.touch().any());
    int at = 0;
    for (StyledRange range : asked.plain().ranges()) {
      runs.add(at, range.start(), List.of());
      if (marks && range.classes().contains(OrgStyles.TAGS)) {
        runs.closeGap(asked.text(), range.start(), asked.touch());
      }
      runs.add(range.start(), range.end(), range.classes());
      at = range.end();
    }
    runs.add(at, asked.text().length(), List.of());
    return new LineStyle(all, runs.ranges.list(), Optional.of(frame));
  }

  /** Collects the ranges of a line with the classes of the page. */
  private record Runs(Ranges ranges, int prefix, boolean prefixShown, boolean marks, boolean here) {
    Runs(int prefix, boolean prefixShown, boolean marks, boolean here) {
      this(new Ranges(), prefix, prefixShown, marks, here);
    }

    void add(int start, int end, List<String> classes) {
      int text = Math.clamp(prefix, start, Math.max(start, end));
      ranges.add(start, text, List.of(RUN, prefixShown ? MARK : HIDDEN));
      if (text >= end) {
        return;
      }
      List<String> all = new ArrayList<>(classes);
      all.add(RUN);
      boolean mark =
          marks && (classes.contains(OrgStyles.MARKUP) || classes.contains(OrgStyles.LINK_TARGET));
      if (mark) {
        all.add(here ? MARK : HIDDEN);
      } else {
        classes.stream().map(PageLines::onPage).flatMap(Optional::stream).forEach(all::add);
      }
      ranges.add(text, end, List.copyOf(all));
    }

    /**
     * Tags are aligned by spaces in a text; on a page one is enough, unless the caret is in them.
     */
    void closeGap(String text, int tags, Touch touch) {
      int from = tags;
      while (from > prefix && text.charAt(from - 1) == ' ') {
        from--;
      }
      if (ranges.list().isEmpty()
          || isIn(touch.anchor(), from, tags)
          || isIn(touch.caret(), from, tags)) {
        return;
      }
      StyledRange gap = ranges.list().getLast();
      if (tags - from > 1 && gap.start() <= from && gap.end() == tags) {
        ranges.list().removeLast();
        ranges.add(gap.start(), from + 1, gap.classes());
        ranges.add(from + 1, tags, List.of(RUN, HIDDEN));
      }
    }
  }

  private static boolean isIn(int column, int from, int end) {
    return from < column && column < end;
  }

  /** The class that something has on the page to read. */
  private static Optional<String> onPage(String styleClass) {
    return Optional.ofNullable(
        switch (styleClass) {
          case OrgStyles.BOLD, OrgStyles.TERM -> "page-run-bold";
          case OrgStyles.ITALIC -> "page-run-italic";
          case OrgStyles.UNDERLINE -> "page-run-underline";
          case OrgStyles.STRIKE_THROUGH -> "page-run-strike-through";
          case OrgStyles.VERBATIM, OrgStyles.CODE -> "page-run-code";
          case OrgStyles.LINK -> "page-run-link";
          case OrgStyles.TIMESTAMP,
              OrgStyles.COOKIE,
              OrgStyles.FOOTNOTE,
              OrgStyles.MACRO,
              OrgStyles.COMMENT_KEYWORD,
              OrgStyles.TABLE_LINE,
              OrgStyles.RULE ->
              "page-run-annotation";
          default -> null;
        });
  }
}
