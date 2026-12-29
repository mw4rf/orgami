package orgami.orgcore.fuzz;

import static orgami.orgcore.fuzz.PropertyViolation.require;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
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
 * What must hold for the objects of any span of any text: they are in order, do not overlap, and
 * every span of theirs is inside the one that holds it.
 */
final class InlineProperties {
  /** The depth at which {@link InlineParser#all} stops. */
  private static final int MAX_DEPTH = 32;

  private final BiFunction<SourceText, Span, List<InlineObject>> parser;

  InlineProperties() {
    this(InlineParser::parse);
  }

  /** Checks another parser, to show that a wrong one is found out. */
  InlineProperties(BiFunction<SourceText, Span, List<InlineObject>> parser) {
    this.parser = parser;
  }

  /** Returns the objects at any depth, in text order. */
  List<InlineObject> check(SourceText source, Span host) {
    List<InlineObject> all =
        TimeBudget.DEFAULT.run("inline", host.length(), () -> InlineParser.all(source, host));
    List<InlineObject> found = new ArrayList<>();
    List<InlineObject> top = parser.apply(source, host);
    require(top.equals(parser.apply(source, host)), "inline determinism", host.start());
    checkSpans(top, host);
    Deque<InlineObject> open = new ArrayDeque<>(top);
    Deque<Integer> depths = new ArrayDeque<>();
    top.forEach(_ -> depths.push(1));
    while (!open.isEmpty()) {
      InlineObject object = open.pop();
      int depth = depths.pop();
      found.add(object);
      checkParts(source, object);
      if (depth < MAX_DEPTH) {
        List<InlineObject> inside = InlineParser.parseContents(source, object);
        object.contents().ifPresent(contents -> checkSpans(inside, contents));
        for (InlineObject child : inside.reversed()) {
          open.push(child);
          depths.push(depth + 1);
        }
      }
    }
    require(found.equals(all), "inline all", host.start());
    return found;
  }

  private static void checkSpans(List<InlineObject> objects, Span host) {
    int at = host.start();
    for (InlineObject object : objects) {
      Span span = object.span();
      require(!span.isEmpty() && span.start() >= at, "inline order", span.start());
      require(span.end() <= host.end(), "inline inside host", span.start());
      at = span.end();
    }
  }

  private static void checkParts(SourceText source, InlineObject object) {
    Span span = object.span();
    require(notInPair(source, span.start()), "inline surrogates", span.start());
    require(notInPair(source, span.end()), "inline surrogates", span.end());
    object
        .contents()
        .ifPresent(contents -> {
          boolean strictlyInside = contents.start() > span.start() && contents.end() < span.end();
          require(strictlyInside, "inline contents", span.start());
        });
    switch (object) {
      case Emphasis emphasis -> {
        inside(span, emphasis.text());
        char marker = emphasis.style().marker();
        require(source.charAt(span.start()) == marker, "inline marker", span.start());
        require(source.charAt(span.end() - 1) == marker, "inline marker", span.end());
      }
      case Link link -> {
        inside(span, link.target());
        inside(link.target(), link.path());
        link.type().ifPresent(type -> inside(link.target(), type));
        link.search().ifPresent(search -> inside(link.target(), search));
        link.description().ifPresent(description -> inside(span, description));
        link.pathText(source);
      }
      case InlineTimestamp timestamp ->
          TimestampProperties.checkValue(source.text(span), timestamp.value(), span.start());
      case StatisticsCookie cookie -> {
        cookie.done().ifPresent(done -> inside(span, done));
        cookie.total().ifPresent(total -> inside(span, total));
        Optional<StatisticsCookie> again =
            StatisticsCookie.parseAt(source, span.start(), span.end());
        require(again.equals(Optional.of(cookie)), "inline cookie", span.start());
      }
      case Target target -> inside(span, target.name());
      case FootnoteReference footnote -> {
        footnote.label().ifPresent(label -> inside(span, label));
        footnote.definition().ifPresent(definition -> inside(span, definition));
      }
      case Entity entity -> inside(span, entity.name());
      case Macro macro -> {
        inside(span, macro.name());
        macro.arguments().ifPresent(arguments -> inside(span, arguments));
      }
    }
  }

  private static void inside(Span outer, Span inner) {
    require(outer.contains(inner), "inline part inside object", outer.start());
  }

  /** Returns whether an offset is not between the two halves of a character. */
  static boolean notInPair(SourceText source, int offset) {
    return offset == 0
        || offset == source.length()
        || !Character.isSurrogatePair(source.charAt(offset - 1), source.charAt(offset));
  }
}
