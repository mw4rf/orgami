package orgami.app.journal;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.app.model.ParagraphLines;
import orgami.app.model.TitleRun.Style;
import orgami.orgcore.inline.Emphasis;
import orgami.orgcore.inline.Entity;
import orgami.orgcore.inline.FootnoteReference;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;
import orgami.orgcore.inline.Macro;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.inline.Target;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Reads the markup of a part of a text into the pieces that a page shows. Line breaks stay where
 * they are in the file, without the margin of the lines that follow them; {@link #joined} makes one
 * text of them.
 *
 * <p>A link shows its description, or else its target. One without a description that leads to a
 * place by its name, {@code [[Name]]}, stays as it is written, brackets included.
 */
final class PageRuns {
  /** Deeper objects are shown as written. */
  private static final int MAX_DEPTH = 8;

  private final SourceText source;
  private final List<PageRun> runs = new ArrayList<>();

  private PageRuns(SourceText source) {
    this.source = source;
  }

  /** Returns the pieces of a span, none of them empty. */
  static List<PageRun> of(SourceText source, Span span) {
    PageRuns read = new PageRuns(source);
    Span text = ParagraphLines.stripped(source, span);
    read.add(text, InlineParser.parse(source, text), EnumSet.noneOf(Style.class), null, 0);
    return List.copyOf(read.runs);
  }

  /**
   * Joins the lines of a paragraph into one text: an end of a line is a space, which is one
   * character too, so that every place stays. Two backslashes at the end of a line end it, as in
   * Org: see {@link ParagraphLines}.
   */
  static List<PageRun> joined(List<PageRun> runs) {
    return runs.stream()
        .map(run -> {
          String text = run.text();
          if (!text.endsWith("\n")) {
            return run;
          }
          String line = text.substring(0, text.length() - 1);
          String shown =
              ParagraphLines.isBroken(line)
                  ? line.substring(0, line.length() - ParagraphLines.BREAK.length()) + "\n"
                  : line + ParagraphLines.JOIN;
          return new PageRun(shown, run.styles(), run.start(), run.link(), run.date());
        })
        .toList();
  }

  /**
   * Whether a joined piece is the same text as the one before it, cut only by the end of a line.
   * Both are to be laid out as one: a text wraps at another place where a piece ends at a space.
   * Not after a margin, which is hidden there in the text that is written, and cuts it too.
   */
  static boolean goesOn(SourceText source, PageRun before, PageRun run) {
    if (before.text().isEmpty()
        || before.text().charAt(before.text().length() - 1) != ParagraphLines.JOIN
        || !before.styles().equals(run.styles())
        || !before.target().equals(run.target())) {
      return false;
    }
    int end = before.start() + before.text().length();
    if (source.charAt(end - 1) == '\r') {
      end++;
    }
    return source.charAt(end - 1) == '\n' && end == run.start();
  }

  /** Returns the text of pieces, a link by a name without its brackets. */
  static String plain(List<PageRun> runs) {
    return runs.stream().map(PageRuns::words).collect(Collectors.joining());
  }

  /** Returns what is shown of pieces. */
  static String shown(List<PageRun> runs) {
    return runs.stream().map(PageRun::text).collect(Collectors.joining());
  }

  /** Returns the text of a piece without the brackets that are shown of a link by a name. */
  static String words(PageRun run) {
    String text = run.text();
    Link link = run.link().filter(one -> one.description().isEmpty() && isName(one)).orElse(null);
    if (link == null) {
      return text;
    }
    int from = text.startsWith("[[") ? 2 : 0;
    return text.substring(
        from, text.endsWith("]]") ? Math.max(from, text.length() - 2) : text.length());
  }

  private void add(Span span, List<InlineObject> objects, Set<Style> styles, Link link, int depth) {
    int at = span.start();
    for (InlineObject object : objects) {
      if (object instanceof Entity) {
        // Shown as it is written, as the text around it.
        continue;
      }
      text(new Span(at, object.span().start()), styles, link);
      object(object, styles, link, depth);
      at = object.span().end();
    }
    text(new Span(at, span.end()), styles, link);
  }

  private void object(InlineObject object, Set<Style> styles, Link link, int depth) {
    switch (object) {
      case Emphasis emphasis -> {
        Set<Style> with = with(styles, style(emphasis.style()));
        if (emphasis.contents().isPresent()) {
          inside(object, emphasis.text(), with, link, depth);
        } else {
          text(emphasis.text(), with, link);
        }
      }
      case Link found -> {
        Link outer = link == null ? found : link;
        Set<Style> with = with(styles, Style.LINK);
        if (found.description().isPresent()) {
          inside(object, found.description().get(), with, outer, depth);
        } else {
          text(isName(found) ? found.span() : found.target(), with, outer);
        }
      }
      case Target target -> text(target.name(), styles, link);
      case InlineTimestamp date when link == null && date.value().firstDay().isPresent() ->
          text(date.span(), with(styles, Style.ANNOTATION), null, date);
      case InlineTimestamp _, StatisticsCookie _, FootnoteReference _, Macro _ ->
          text(object.span(), with(styles, Style.ANNOTATION), link);
      case Entity _ -> text(object.span(), styles, link);
    }
  }

  private static boolean isName(Link link) {
    return link.form() == Link.Form.BRACKET
        && switch (link.kind()) {
          case FUZZY, HEADING, CUSTOM_ID, CODE_REFERENCE -> true;
          case FILE, ID, EXTERNAL -> false;
        };
  }

  private void inside(InlineObject object, Span text, Set<Style> styles, Link link, int depth) {
    if (depth < MAX_DEPTH) {
      add(text, InlineParser.parseContents(source, object), styles, link, depth + 1);
    } else {
      text(text, styles, link);
    }
  }

  private void text(Span span, Set<Style> styles, Link link) {
    text(span, styles, link, null);
  }

  /** Adds one piece for each line, with its end. */
  private void text(Span span, Set<Style> styles, Link link, InlineTimestamp date) {
    int at = span.start();
    while (at < span.end()) {
      if (at > 0 && source.charAt(at - 1) == '\n') {
        while (at < span.end() && isBlank(source.charAt(at))) {
          at++;
        }
      }
      int end = at;
      while (end < span.end() && source.charAt(end) != '\n') {
        end++;
      }
      boolean broken = end < span.end();
      int last = broken && end > at && source.charAt(end - 1) == '\r' ? end - 1 : end;
      String text = source.text(new Span(at, last)) + (broken ? "\n" : "");
      if (!text.isEmpty()) {
        runs.add(
            new PageRun(text, styles, at, Optional.ofNullable(link), Optional.ofNullable(date)));
      }
      at = broken ? end + 1 : end;
    }
  }

  private static boolean isBlank(char character) {
    return character == ' ' || character == '\t';
  }

  private static Set<Style> with(Set<Style> styles, Style style) {
    Set<Style> all = EnumSet.of(style);
    all.addAll(styles);
    return all;
  }

  private static Style style(Emphasis.Style style) {
    return switch (style) {
      case BOLD -> Style.BOLD;
      case ITALIC -> Style.ITALIC;
      case UNDERLINE -> Style.UNDERLINE;
      case STRIKE_THROUGH -> Style.STRIKE_THROUGH;
      case VERBATIM, CODE -> Style.CODE;
    };
  }
}
