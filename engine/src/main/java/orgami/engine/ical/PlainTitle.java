package orgami.engine.ical;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.inline.Emphasis;
import orgami.orgcore.inline.FootnoteReference;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.InlineTimestamp;
import orgami.orgcore.inline.Link;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.inline.Target;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The title of an entry without the syntax of Org. Emphasis and targets keep their text, and links
 * their description, or their target if they have none. Active timestamps are left out, since they
 * are dates of events, and so are priority and statistics cookies and footnotes. Inactive
 * timestamps, macros and entities stay as written.
 */
public final class PlainTitle {
  /** Deeper objects are kept as written. */
  private static final int MAX_DEPTH = 8;

  private static final Pattern BLANKS = Pattern.compile("[ \\t]+");

  private final SourceText source;
  private final StringBuilder out = new StringBuilder();

  private PlainTitle(SourceText source) {
    this.source = source;
  }

  /** Returns the title, empty if nothing remains of it. */
  public static String of(EntryInfo entry) {
    Optional<Span> title = entry.entry().headline().title();
    if (title.isEmpty()) {
      return "";
    }
    PlainTitle plain = new PlainTitle(entry.file().document().source());
    Optional<Span> cookie = entry.entry().headline().cookieInTitle();
    if (cookie.isPresent()) {
      plain.add(new Span(title.get().start(), cookie.get().start()));
      plain.add(new Span(cookie.get().end(), title.get().end()));
    } else {
      plain.add(title.get());
    }
    return plain.text();
  }

  /** Returns a text that is shown instead of a title, such as that of a line of the diary. */
  static String of(String text) {
    PlainTitle plain = new PlainTitle(SourceText.of(text));
    plain.add(new Span(0, text.length()));
    return plain.text();
  }

  private String text() {
    return BLANKS.matcher(out).replaceAll(" ").strip();
  }

  private void add(Span span) {
    add(span, InlineParser.parse(source, span), 0);
  }

  private void add(Span span, List<InlineObject> objects, int depth) {
    int at = span.start();
    for (InlineObject object : objects) {
      write(new Span(at, object.span().start()));
      switch (object) {
        case InlineTimestamp stamp when stamp.value().active() -> {}
        case StatisticsCookie _, FootnoteReference _ -> {}
        case Emphasis emphasis -> inside(object, emphasis.text(), depth);
        case Link link -> inside(object, link.description().orElse(link.target()), depth);
        case Target target -> inside(object, target.name(), depth);
        default -> write(object.span());
      }
      at = object.span().end();
    }
    write(new Span(at, span.end()));
  }

  private void inside(InlineObject object, Span text, int depth) {
    if (object.contents().isPresent() && depth < MAX_DEPTH) {
      add(text, InlineParser.parseContents(source, object), depth + 1);
    } else {
      write(text);
    }
  }

  private void write(Span span) {
    out.append(source.text(span));
  }
}
