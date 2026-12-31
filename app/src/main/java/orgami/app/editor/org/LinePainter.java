package orgami.app.editor.org;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.app.editor.LineStyler.LineStyle;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.engine.preferences.EditorPreferences;
import orgami.orgcore.text.OrgCharacters;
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
import orgami.orgcore.tree.FixedWidth;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.HorizontalRule;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.Leaf;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;

/**
 * Gives the style of the lines of a parsed text. What each character is, {@code org-core} has
 * decided: this only maps the leaves of the tree, and the objects of their text, to style classes.
 * The work is done for the lines that are asked for.
 */
final class LinePainter {
  private final Document document;
  private final SourceText source;
  private final Predicate<String> isDone;
  private final EditorPreferences preferences;
  private final boolean page;

  /** What was found in the elements of several lines, for their next lines. */
  private final Map<Node, List<StyledRange>> paragraphs = new IdentityHashMap<>();

  private final Map<Node, Code> code = new IdentityHashMap<>();

  /**
   * @param isDone whether a task keyword is one of finished tasks
   */
  LinePainter(Document document, Predicate<String> isDone, EditorPreferences preferences) {
    this(document, isDone, preferences, false);
  }

  /**
   * @param isDone whether a task keyword is one of finished tasks
   * @param page whether it is for {@link PageLines}
   */
  LinePainter(
      Document document, Predicate<String> isDone, EditorPreferences preferences, boolean page) {
    this.document = document;
    this.source = document.source();
    this.isDone = isDone;
    this.preferences = preferences;
    this.page = page;
  }

  /**
   * Returns the style of a line.
   *
   * @param length the number of characters of the line, without what ends it for the editor: {@code
   *     \r\n} always does, but not for the parser where line ends are mixed
   */
  LineStyle style(int line, int length) {
    if (line >= source.lineCount()) {
      // After the last line break of a text, the editor has an empty line and the tree none.
      return LineStyle.PLAIN;
    }
    int start = source.lineStart(line);
    int end = source.lineEnd(line);
    Ranges ranges = new Ranges();
    List<String> classes = List.of();
    int at = start;
    int first = start;
    do {
      Deque<Container> path = new ArrayDeque<>();
      Leaf leaf = leafAt(at, path);
      if (at == first) {
        classes = lineClasses(path);
        if (leaf instanceof Token mark && mark.kind() == TokenKind.BYTE_ORDER_MARK) {
          // The line begins after it.
          first = leaf.span().end();
        }
      }
      paint(leaf, path.peek(), line, new Span(at, Math.min(end, leaf.span().end())), ranges);
      at = leaf.span().end();
    } while (at < end);

    Ranges columns = new Ranges();
    for (StyledRange range : ranges.list()) {
      columns.add(range.start() - start, Math.min(length, range.end() - start), range.classes());
    }
    return new LineStyle(classes, columns.list());
  }

  /** Returns the leaf that has an offset, and puts what contains it on {@code path}. */
  Leaf leafAt(int offset, Deque<Container> path) {
    Node node = document;
    while (node instanceof Container container) {
      path.push(container);
      node = childAt(container.children(), offset);
    }
    return (Leaf) node;
  }

  /** The children tile their parent. */
  private static Node childAt(List<? extends Node> children, int offset) {
    int low = 0;
    int high = children.size() - 1;
    while (low < high) {
      int middle = (low + high) >>> 1;
      if (children.get(middle).span().end() <= offset) {
        low = middle + 1;
      } else {
        high = middle;
      }
    }
    return children.get(low);
  }

  private List<String> lineClasses(Deque<Container> path) {
    for (Container container : path) {
      if (container instanceof HeadlineLine headline) {
        boolean done = headline.keyword().map(source::text).filter(isDone).isPresent();
        return OrgStyles.headline(
            headline.level(), done && preferences.fadeDoneHeadlines(), preferences.levelColors());
      }
      if (container instanceof Block) {
        return List.of(OrgStyles.BLOCK_LINE);
      }
    }
    return List.of();
  }

  /**
   * Paints the part of a leaf that is on a line.
   *
   * @param parent what the leaf is directly in
   */
  private void paint(Leaf leaf, Container parent, int line, Span part, Ranges ranges) {
    switch (leaf) {
      case TimestampNode stamp -> add(ranges, part, InlinePainter.timestamp(stamp.value()));
      case Comment _ -> add(ranges, part, List.of(OrgStyles.COMMENT));
      case FixedWidth _ -> add(ranges, part, List.of(OrgStyles.FIXED_WIDTH));
      case HorizontalRule _ -> add(ranges, part, List.of(OrgStyles.RULE));
      case BlankLines _ -> {}
      case Paragraph paragraph ->
          ranges.addWithin(
              paragraphs.computeIfAbsent(
                  paragraph, node -> InlinePainter.paint(source, node.span(), List.of(), page)),
              part.start(),
              part.end());
      case Token token -> paint(token, parent, line, part, ranges);
    }
  }

  private static void add(Ranges ranges, Span part, List<String> classes) {
    ranges.add(part.start(), part.end(), classes);
  }

  private void paint(Token token, Container parent, int line, Span part, Ranges ranges) {
    switch (token.kind()) {
      case WHITESPACE, TRAILING_WHITESPACE, LINE_END, BYTE_ORDER_MARK -> {}
      case TITLE -> ranges.addWithin(title((HeadlineLine) parent), part.start(), part.end());
      case TERM -> addInline(ranges, part, List.of(OrgStyles.TERM));
      case STARS -> {
        int last = preferences.hideLeadingStars() ? token.span().end() - 1 : part.start();
        add(ranges, new Span(part.start(), last), List.of(OrgStyles.STARS, OrgStyles.STARS_HIDDEN));
        add(ranges, new Span(last, part.end()), List.of(OrgStyles.STARS));
      }
      case TEXT -> {
        switch (parent) {
          case Block block -> paintContents(token, block, line, part, ranges);
          case TableRow _ -> addInline(ranges, part, List.of(OrgStyles.TABLE));
          default -> addInline(ranges, part, List.of());
        }
      }
      default -> add(ranges, part, classesOf(token, parent));
    }
  }

  private void addInline(Ranges ranges, Span part, List<String> base) {
    ranges.addWithin(InlinePainter.paint(source, part, base, page), part.start(), part.end());
  }

  /** A priority or the word that comments the entry out may be inside the title. */
  private List<StyledRange> title(HeadlineLine headline) {
    List<StyledRange> ranges =
        InlinePainter.paint(source, headline.title().orElseThrow(), List.of(), page);
    ranges = withClass(ranges, headline.cookieInTitle(), OrgStyles.PRIORITY);
    return withClass(ranges, headline.commentInTitle(), OrgStyles.COMMENT_KEYWORD);
  }

  private static List<StyledRange> withClass(
      List<StyledRange> ranges, Optional<Span> span, String styleClass) {
    return span.map(found -> Ranges.withClass(ranges, found.start(), found.end(), styleClass))
        .orElse(ranges);
  }

  private List<String> classesOf(Token token, Container parent) {
    return switch (token.kind()) {
      case STARS -> List.of(OrgStyles.STARS);
      case TODO_KEYWORD ->
          List.of(isDone.test(source.text(token.span())) ? OrgStyles.DONE : OrgStyles.TODO);
      case PRIORITY -> List.of(OrgStyles.PRIORITY);
      case COMMENT_KEYWORD -> List.of(OrgStyles.COMMENT_KEYWORD);
      case TAGS -> List.of(OrgStyles.TAGS);
      case PLANNING_KEYWORD -> List.of(OrgStyles.PLANNING);
      case BULLET -> List.of(OrgStyles.BULLET);
      case COUNTER -> List.of(OrgStyles.COUNTER);
      case CHECKBOX -> {
        boolean checked =
            parent instanceof ListItem item
                && item.checkboxState(source).filter(CheckboxState.CHECKED::equals).isPresent();
        yield checked
            ? List.of(OrgStyles.CHECKBOX, OrgStyles.CHECKBOX_CHECKED)
            : List.of(OrgStyles.CHECKBOX);
      }
      case VALUE ->
          switch (parent) {
            case NodeProperty _ -> List.of(OrgStyles.PROPERTY_VALUE);
            case Block _ -> List.of(OrgStyles.BLOCK_PARAMETERS);
            case Clock _ -> List.of(OrgStyles.CLOCK);
            default -> List.of(OrgStyles.META_VALUE);
          };
      // The punctuation goes with the name it surrounds.
      default ->
          switch (parent) {
            case NodeProperty _ -> List.of(OrgStyles.PROPERTY_KEY);
            case PropertyDrawer _, Drawer _ -> List.of(OrgStyles.DRAWER);
            case Block _ -> List.of(OrgStyles.BLOCK_MARK);
            case KeywordLine _ -> List.of(OrgStyles.META_KEY);
            case Clock _ -> List.of(OrgStyles.CLOCK);
            case FootnoteDefinition _ -> List.of(OrgStyles.FOOTNOTE);
            case TableRow _ -> List.of(OrgStyles.TABLE, OrgStyles.TABLE_LINE);
            // It is no mark of the syntax for who reads: something parts a term from its text.
            case ListItem _ -> List.of(page ? OrgStyles.TERM : OrgStyles.MARKUP);
            default -> List.of(OrgStyles.PLANNING);
          };
    };
  }

  // The contents of blocks that are not Org text

  private void paintContents(Token contents, Block block, int line, Span part, Ranges ranges) {
    String name = OrgCharacters.foldCase(block.name().map(source::text).orElse(""));
    if (name.equals("comment")) {
      add(ranges, part, List.of(OrgStyles.COMMENT));
      return;
    }
    List<String> plain = List.of(OrgStyles.BLOCK);
    Optional<CodeTokeniser> tokeniser =
        name.equals("src") && preferences.highlightCode()
            ? CodeTokeniser.of(language(block))
            : Optional.empty();
    if (tokeniser.isEmpty()) {
      add(ranges, part, plain);
      return;
    }
    int[] at = {part.start()};
    code.computeIfAbsent(contents, node -> new Code(tokeniser.get(), node.span()))
        .read(
            line,
            (start, end, styleClass) -> {
              ranges.add(at[0], start, plain);
              ranges.add(start, end, List.of(OrgStyles.BLOCK, styleClass));
              at[0] = end;
            });
    ranges.add(at[0], part.end(), plain);
  }

  private String language(Block block) {
    String parameters = block.parameters().map(source::text).orElse("");
    int end = 0;
    while (end < parameters.length() && !Character.isWhitespace(parameters.charAt(end))) {
      end++;
    }
    return parameters.substring(0, end);
  }

  /** The code of a block, read down to the last line that was asked for. */
  private final class Code {
    private final CodeTokeniser tokeniser;
    private final int firstLine;

    /** The state before each line that was reached. */
    private int[] states = {CodeTokeniser.START};

    private int known = 1;

    Code(CodeTokeniser tokeniser, Span contents) {
      this.tokeniser = tokeniser;
      this.firstLine = source.positionAt(contents.start()).line();
    }

    void read(int line, CodeTokeniser.Sink sink) {
      int index = line - firstLine;
      while (known <= index) {
        int state = read(firstLine + known - 1, states[known - 1], (start, end, name) -> {});
        if (known == states.length) {
          states = Arrays.copyOf(states, 2 * known + 16);
        }
        states[known++] = state;
      }
      read(line, states[index], sink);
    }

    private int read(int line, int state, CodeTokeniser.Sink sink) {
      return tokeniser.read(
          source.text(), source.lineStart(line), source.lineContentEnd(line), state, sink);
    }
  }
}
