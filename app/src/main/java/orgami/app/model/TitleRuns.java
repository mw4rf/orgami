package orgami.app.model;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.app.model.TitleRun.Style;
import orgami.engine.index.EntryInfo;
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
 * Turns the title of an entry into what is shown of it: emphasis and links without their syntax.
 */
public final class TitleRuns {
  /** Deeper objects are shown as written. */
  private static final int MAX_DEPTH = 8;

  private final SourceText source;
  private final List<TitleRun> runs = new ArrayList<>();

  private TitleRuns(SourceText source) {
    this.source = source;
  }

  /**
   * Returns the pieces of a title, in order, none of them empty. A priority cookie in the middle of
   * a title is left out, as the row shows the priority elsewhere.
   */
  public static List<TitleRun> of(EntryInfo entry) {
    TitleRuns title = new TitleRuns(entry.file().document().source());
    Optional<Span> cookie = entry.entry().headline().cookieInTitle();
    entry
        .entry()
        .headline()
        .title()
        .ifPresent(span -> {
          if (cookie.isPresent()) {
            title.add(new Span(span.start(), cookie.get().start()));
            int after = cookie.get().end();
            boolean twoSpaces =
                after < span.end() && title.source.charAt(after) == ' ' && !title.runs.isEmpty();
            title.add(new Span(after + (twoSpaces ? 1 : 0), span.end()));
          } else {
            title.add(span);
          }
        });
    return List.copyOf(title.runs);
  }

  /** Returns the pieces of a text of its own. */
  public static List<TitleRun> of(String text) {
    return of(SourceText.of(text), new Span(0, text.length()));
  }

  /** Returns the pieces of a part of a text, such as one line of a paragraph. */
  static List<TitleRun> of(SourceText source, Span span) {
    TitleRuns line = new TitleRuns(source);
    line.add(span);
    return List.copyOf(line.runs);
  }

  /** Returns the text of the pieces. */
  public static String plain(List<TitleRun> runs) {
    return runs.stream().map(TitleRun::text).collect(Collectors.joining());
  }

  private void add(Span span) {
    add(span, InlineParser.parse(source, span), EnumSet.noneOf(Style.class), 0);
  }

  private void add(Span span, List<InlineObject> objects, Set<Style> styles, int depth) {
    int at = span.start();
    for (InlineObject object : objects) {
      text(new Span(at, object.span().start()), styles);
      object(object, styles, depth);
      at = object.span().end();
    }
    text(new Span(at, span.end()), styles);
  }

  private void object(InlineObject object, Set<Style> styles, int depth) {
    switch (object) {
      case Emphasis emphasis -> {
        Set<Style> with = with(styles, style(emphasis.style()));
        if (emphasis.contents().isPresent()) {
          inside(object, emphasis.text(), with, depth);
        } else {
          text(emphasis.text(), with);
        }
      }
      case Link link ->
          inside(object, link.description().orElse(link.target()), with(styles, Style.LINK), depth);
      case Target target -> text(target.name(), styles);
      case InlineTimestamp _, StatisticsCookie _, FootnoteReference _, Macro _ ->
          text(object.span(), with(styles, Style.ANNOTATION));
      // The names are known, not the characters that they stand for.
      case Entity _ -> text(object.span(), styles);
    }
  }

  private void inside(InlineObject object, Span text, Set<Style> styles, int depth) {
    if (depth < MAX_DEPTH) {
      add(text, InlineParser.parseContents(source, object), styles, depth + 1);
    } else {
      text(text, styles);
    }
  }

  private void text(Span span, Set<Style> styles) {
    if (!span.isEmpty()) {
      runs.add(new TitleRun(source.text(span), styles));
    }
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
