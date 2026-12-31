package orgami.app.editor.org;

import static orgami.app.editor.org.Ranges.with;

import java.util.List;
import orgami.app.editor.LineStyler.StyledRange;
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
import orgami.orgcore.timestamp.OrgTimestamp;

/** Styles the objects that {@link InlineParser} finds in a text. */
final class InlinePainter {
  /** What is nested deeper has the style of what contains it. */
  private static final int MAX_DEPTH = 32;

  private final SourceText source;
  private final Ranges ranges = new Ranges();

  private final boolean page;

  private InlinePainter(SourceText source, boolean page) {
    this.source = source;
    this.page = page;
  }

  /**
   * Returns the ranges of a text, by offsets of the source.
   *
   * @param base the classes of all of it
   * @param page whether it is for a page, where a link that is only a name is one with its brackets
   */
  static List<StyledRange> paint(SourceText source, Span span, List<String> base, boolean page) {
    InlinePainter painter = new InlinePainter(source, page);
    painter.paint(span, InlineParser.parse(source, span), base, 1);
    return painter.ranges.list();
  }

  static List<String> timestamp(OrgTimestamp value) {
    return List.of(OrgStyles.TIMESTAMP, value.active() ? OrgStyles.ACTIVE : OrgStyles.INACTIVE);
  }

  private void paint(Span span, List<InlineObject> objects, List<String> base, int depth) {
    int at = span.start();
    for (InlineObject object : objects) {
      if (page && object instanceof Entity) {
        // Shown as it is written, as the text around it.
        continue;
      }
      ranges.add(at, object.span().start(), base);
      paint(object, base, depth);
      at = object.span().end();
    }
    ranges.add(at, span.end(), base);
  }

  private void paint(InlineObject object, List<String> base, int depth) {
    switch (object) {
      case Emphasis emphasis ->
          paint(
              object,
              emphasis.text(),
              with(base, classOf(emphasis.style())),
              with(base, OrgStyles.MARKUP),
              depth);
      case Link link when page && isName(link) -> whole(object, with(base, OrgStyles.LINK));
      case Link link when link.form() == Link.Form.BRACKET ->
          // The description is the link for the reader; the target is, when there is none.
          paint(
              object,
              link.description().orElse(link.target()),
              with(base, OrgStyles.LINK),
              with(base, OrgStyles.LINK_TARGET),
              depth);
      case Link _ -> whole(object, with(base, OrgStyles.LINK));
      case InlineTimestamp stamp ->
          whole(object, with(base, timestamp(stamp.value()).toArray(String[]::new)));
      case StatisticsCookie _ -> whole(object, with(base, OrgStyles.COOKIE));
      case Target target when page -> {
        // The page to read has the name alone.
        List<String> around = with(base, OrgStyles.MARKUP);
        ranges.add(object.span().start(), target.name().start(), around);
        ranges.add(target.name().start(), target.name().end(), with(base, OrgStyles.TARGET));
        ranges.add(target.name().end(), object.span().end(), around);
      }
      case Target _ -> whole(object, with(base, OrgStyles.TARGET));
      case FootnoteReference note -> {
        List<String> classes = with(base, OrgStyles.FOOTNOTE);
        paint(object, note.definition().orElse(object.span()), classes, classes, depth);
      }
      case Entity _ -> whole(object, with(base, OrgStyles.ENTITY));
      case Macro _ -> whole(object, with(base, OrgStyles.MACRO));
    }
  }

  /** Whether a link says only what it leads to, by a name of the text. */
  private static boolean isName(Link link) {
    return link.form() == Link.Form.BRACKET
        && link.description().isEmpty()
        && switch (link.kind()) {
          case FUZZY, HEADING, CUSTOM_ID, CODE_REFERENCE -> true;
          case FILE, ID, EXTERNAL -> false;
        };
  }

  private void whole(InlineObject object, List<String> classes) {
    ranges.add(object.span().start(), object.span().end(), classes);
  }

  /** Paints an object whose text may hold others, with what is around this text. */
  private void paint(
      InlineObject object, Span text, List<String> classes, List<String> around, int depth) {
    ranges.add(object.span().start(), text.start(), around);
    paint(
        text,
        depth < MAX_DEPTH ? InlineParser.parseContents(source, object) : List.of(),
        classes,
        depth + 1);
    ranges.add(text.end(), object.span().end(), around);
  }

  private static String classOf(Emphasis.Style style) {
    return switch (style) {
      case BOLD -> OrgStyles.BOLD;
      case ITALIC -> OrgStyles.ITALIC;
      case UNDERLINE -> OrgStyles.UNDERLINE;
      case STRIKE_THROUGH -> OrgStyles.STRIKE_THROUGH;
      case VERBATIM -> OrgStyles.VERBATIM;
      case CODE -> OrgStyles.CODE;
    };
  }
}
