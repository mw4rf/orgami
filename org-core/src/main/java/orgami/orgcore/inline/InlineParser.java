package orgami.orgcore.inline;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;
import orgami.orgcore.inline.Emphasis.Style;
import orgami.orgcore.inline.Link.Form;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.TimestampParser;

/**
 * Finds the objects in a span of text: that of a title, of a paragraph, of a table cell. It works
 * on demand, changes nothing in the tree and accepts any text; what is not an object is plain text
 * and is not reported.
 *
 * <p>An object that is recognised takes its text: the search goes on after it, and what is inside
 * is read by {@link #parseContents}. The time is linear in the length of the span, as every search
 * for a closing mark goes on from where the last one for that mark ended.
 *
 * <p>The oracle dumps the objects that Emacs finds ({@code object} lines of {@code
 * oracle/cases/syntax}). Not recognised, so that what they contain is read as any text: subscripts
 * and superscripts, LaTeX fragments, citations, source code and calls in a line, export snippets,
 * line breaks, and the occurrences of a radio target.
 */
public final class InlineParser {
  /** Objects nested deeper than this are not looked for by {@link #all}. */
  static final int MAX_DEPTH = 32;

  /** Longer than any name, so that a run of letters is not copied at each backslash. */
  private static final int LONGEST_ENTITY = 32;

  private static final String FOOTNOTE = "[fn:";
  private static final String BEFORE_EMPHASIS = "-('\"{";
  private static final String AFTER_EMPHASIS = "-.,;:!?'\")}\\[";

  private final SourceText source;
  private final String text;
  private final int start;
  private final int end;
  private final Within within;
  private final LinkParser links;
  private final Next[] emphasisEnds = new Next[Style.values().length];
  private final Next linkEnd;
  private final Next angleEnd;
  private final Next angleBreak;
  private final Next macroEnd;

  /** For each opening bracket of the span, the offset of the one that closes it, or 0. */
  private int[] closingBrackets;

  /** Where the text is, which decides what it may hold. */
  private enum Within {
    TEXT,
    LINK_DESCRIPTION,
    RADIO_TARGET;

    static Within of(InlineObject object) {
      return switch (object) {
        case Link _ -> LINK_DESCRIPTION;
        case Target _ -> RADIO_TARGET;
        default -> TEXT;
      };
    }
  }

  private InlineParser(SourceText source, Span span, Within within) {
    this.source = source;
    this.text = source.text();
    this.start = span.start();
    this.end = span.end();
    this.within = within;
    this.links = new LinkParser(source);
    for (Style style : Style.values()) {
      emphasisEnds[style.ordinal()] = new Next(end, at -> endsEmphasis(at, style.marker()));
    }
    this.linkEnd = new Next(end, at -> startsWith("]]", at));
    this.angleEnd = new Next(end, at -> text.charAt(at) == '>');
    this.angleBreak = new Next(end, this::endsAngleLink);
    this.macroEnd = new Next(end, at -> startsWith(")}}}", at));
  }

  /** Returns the objects of a span, in text order, without those that are inside another one. */
  public static List<InlineObject> parse(SourceText source, Span span) {
    return new InlineParser(source, span, Within.TEXT).parse();
  }

  /**
   * Returns the objects directly inside another one: in an emphasis, in the description of a link,
   * in a footnote or in a radio target. A radio target holds only markup and entities, and the
   * description of a link macros and cookies besides. What is inside these may hold anything.
   */
  public static List<InlineObject> parseContents(SourceText source, InlineObject object) {
    return object
        .contents()
        .map(contents -> new InlineParser(source, contents, Within.of(object)).parse())
        .orElse(List.of());
  }

  /**
   * Returns what looks like a link in a span, whatever is around it, in text order. This is how Org
   * looks for links where it sees no objects, such as in a comment: emphasis hides none.
   */
  public static List<Link> links(SourceText source, Span span) {
    InlineParser parser = new InlineParser(source, span, Within.TEXT);
    List<Link> found = new ArrayList<>();
    int at = span.start();
    while (at < span.end()) {
      Optional<Link> link =
          switch (parser.text.charAt(at)) {
            case '[' -> parser.startsWith("[[", at) ? parser.bracketLink(at) : Optional.empty();
            case '<' -> parser.angleLink(at);
            default -> parser.plainLink(at);
          };
      link.ifPresent(found::add);
      at = link.map(one -> one.span().end()).orElse(at + 1);
    }
    return List.copyOf(found);
  }

  /** Returns the objects of a span at any depth, in text order, each before those inside it. */
  public static List<InlineObject> all(SourceText source, Span span) {
    List<InlineObject> found = new ArrayList<>();
    addAll(source, parse(source, span), 1, found);
    return List.copyOf(found);
  }

  /** The depth is limited, so this recursion is. */
  private static void addAll(
      SourceText source, List<InlineObject> objects, int depth, List<InlineObject> found) {
    for (InlineObject object : objects) {
      found.add(object);
      if (depth < MAX_DEPTH) {
        addAll(source, parseContents(source, object), depth + 1, found);
      }
    }
  }

  private List<InlineObject> parse() {
    List<InlineObject> found = new ArrayList<>();
    int at = start;
    while (at < end) {
      Optional<? extends InlineObject> object = objectAt(at);
      if (object.isPresent()) {
        found.add(object.get());
        at = object.get().span().end();
      } else {
        at++;
      }
    }
    return List.copyOf(found);
  }

  private Optional<? extends InlineObject> objectAt(int at) {
    char c = text.charAt(at);
    return switch (c) {
      case '*', '/', '_', '+', '=', '~' -> emphasis(at, Style.of(c).orElseThrow());
      case '[' -> atBracket(at);
      case '<' -> within == Within.TEXT ? atAngle(at) : Optional.empty();
      case '\\' -> entity(at);
      case '{' -> within == Within.RADIO_TARGET ? Optional.empty() : macro(at);
      default -> within == Within.TEXT ? plainLink(at) : Optional.empty();
    };
  }

  private Optional<? extends InlineObject> atBracket(int at) {
    if (within != Within.TEXT) {
      return within == Within.LINK_DESCRIPTION
          ? StatisticsCookie.parseAt(source, at, end)
          : Optional.empty();
    }
    if (startsWith("[[", at)) {
      return bracketLink(at);
    }
    Optional<FootnoteReference> footnote = footnote(at);
    if (footnote.isPresent()) {
      return footnote;
    }
    Optional<StatisticsCookie> cookie = StatisticsCookie.parseAt(source, at, end);
    return cookie.isPresent() ? cookie : timestamp(at);
  }

  private Optional<? extends InlineObject> atAngle(int at) {
    if (startsWith("<<", at)) {
      Optional<Target> radio = target(at, 3);
      return radio.isPresent() ? radio : target(at, 2);
    }
    Optional<InlineTimestamp> timestamp = timestamp(at);
    return timestamp.isPresent() ? timestamp : angleLink(at);
  }

  private Optional<Emphasis> emphasis(int at, Style style) {
    boolean opens =
        (at == start || isBeforeEmphasis(text.charAt(at - 1)))
            && at + 1 < end
            && !OrgCharacters.isWhitespace(text.charAt(at + 1));
    if (!opens) {
      return Optional.empty();
    }
    int close = emphasisEnds[style.ordinal()].from(at + 2);
    return close < 0
        ? Optional.empty()
        : Optional.of(new Emphasis(new Span(at, close + 1), style, new Span(at + 1, close)));
  }

  private static boolean isBeforeEmphasis(char c) {
    return OrgCharacters.isWhitespace(c) || BEFORE_EMPHASIS.indexOf(c) >= 0;
  }

  /** Returns whether a marker ends an emphasis, whichever one started it. */
  private boolean endsEmphasis(int at, char marker) {
    if (text.charAt(at) != marker || OrgCharacters.isWhitespace(text.charAt(at - 1))) {
      return false;
    }
    return at + 1 == end
        || OrgCharacters.isWhitespace(text.charAt(at + 1))
        || AFTER_EMPHASIS.indexOf(text.charAt(at + 1)) >= 0;
  }

  /** The target holds no bracket that is not protected by a backslash. */
  private Optional<Link> bracketLink(int at) {
    int targetStart = at + 2;
    int targetEnd = targetStart;
    while (targetEnd < end && text.charAt(targetEnd) != '[' && text.charAt(targetEnd) != ']') {
      targetEnd += text.charAt(targetEnd) == '\\' && targetEnd + 1 < end ? 2 : 1;
    }
    if (targetEnd >= end || targetEnd == targetStart || text.charAt(targetEnd) != ']') {
      return Optional.empty();
    }
    Span target = new Span(targetStart, targetEnd);
    if (startsWith("]]", targetEnd)) {
      return Optional.of(links.bracket(new Span(at, targetEnd + 2), target, Optional.empty()));
    }
    // A description is not empty, and may hold single brackets.
    int descriptionStart = targetEnd + 2;
    int close = startsWith("][", targetEnd) ? linkEnd.from(descriptionStart + 1) : -1;
    return close < 0
        ? Optional.empty()
        : Optional.of(
            links.bracket(
                new Span(at, close + 2), target, Optional.of(new Span(descriptionStart, close))));
  }

  /** It may go on after the end of a line, but only with text. */
  private Optional<Link> angleLink(int at) {
    int typeEnd = links.typeEnd(at + 1, end);
    if (typeEnd < 0) {
      return Optional.empty();
    }
    int close = angleEnd.from(typeEnd + 1);
    int lineBreak = angleBreak.from(typeEnd + 1);
    if (close < 0 || lineBreak >= 0 && lineBreak < close) {
      return Optional.empty();
    }
    return Optional.of(
        links.typed(
            new Span(at, close + 1),
            Form.ANGLE,
            new Span(at + 1, close),
            typeEnd,
            Optional.empty()));
  }

  private Optional<Link> plainLink(int at) {
    if (at > start && OrgCharacters.joinsLetter(text.codePointBefore(at))) {
      return Optional.empty();
    }
    int typeEnd = links.typeEnd(at, end);
    int pathEnd = typeEnd < 0 ? -1 : links.plainPathEnd(typeEnd + 1, end);
    if (pathEnd < 0) {
      return Optional.empty();
    }
    Span span = new Span(at, pathEnd);
    return Optional.of(links.typed(span, Form.PLAIN, span, typeEnd, Optional.empty()));
  }

  private Optional<InlineTimestamp> timestamp(int at) {
    return TimestampParser.parseAt(text, at, end)
        .map(found -> new InlineTimestamp(new Span(at, found.end()), found.timestamp()));
  }

  private Optional<Target> target(int at, int brackets) {
    if (!startsWith("<".repeat(brackets), at)) {
      return Optional.empty();
    }
    int nameStart = at + brackets;
    int nameEnd = nameStart;
    while (nameEnd < end && "<>\n\r".indexOf(text.charAt(nameEnd)) < 0) {
      nameEnd++;
    }
    boolean valid =
        nameEnd > nameStart
            && startsWith(">".repeat(brackets), nameEnd)
            && !OrgCharacters.isBlank(text.charAt(nameStart))
            && !OrgCharacters.isBlank(text.charAt(nameEnd - 1));
    return valid
        ? Optional.of(
            new Target(
                new Span(at, nameEnd + brackets), new Span(nameStart, nameEnd), brackets == 3))
        : Optional.empty();
  }

  /** Org folds the letter case of this mark, but then asks for its {@code f} in lower case. */
  private Optional<FootnoteReference> footnote(int at) {
    int labelStart = at + FOOTNOTE.length();
    if (labelStart >= end
        || text.charAt(at + 1) != 'f'
        || !OrgCharacters.startsWithIgnoringCase(text, at, FOOTNOTE)) {
      return Optional.empty();
    }
    int labelEnd = OrgCharacters.nameEnd(text, labelStart, end);
    Optional<Span> label =
        labelEnd > labelStart ? Optional.of(new Span(labelStart, labelEnd)) : Optional.empty();
    if (label.isPresent() && startsWith("]", labelEnd)) {
      return Optional.of(
          new FootnoteReference(new Span(at, labelEnd + 1), label, Optional.empty()));
    }
    int close = startsWith(":", labelEnd) ? closingBracket(at) : 0;
    return close == 0
        ? Optional.empty()
        : Optional.of(
            new FootnoteReference(
                new Span(at, close + 1), label, Optional.of(new Span(labelEnd + 1, close))));
  }

  /** Returns the offset of the bracket that closes the one at an offset, or 0. */
  private int closingBracket(int open) {
    if (closingBrackets == null) {
      closingBrackets = new int[end - start];
      int[] openBrackets = new int[end - start];
      int depth = 0;
      for (int at = start; at < end; at++) {
        if (text.charAt(at) == '[') {
          openBrackets[depth++] = at;
        } else if (text.charAt(at) == ']' && depth > 0) {
          closingBrackets[openBrackets[--depth] - start] = at;
        }
      }
    }
    return closingBrackets[open - start];
  }

  private Optional<Entity> entity(int at) {
    int nameStart = at + 1;
    if (startsWith("_ ", nameStart)) {
      return spaces(at, nameStart);
    }
    int lettersEnd = nameStart;
    while (lettersEnd < end && isAsciiLetter(text.charAt(lettersEnd))) {
      lettersEnd++;
    }
    if (lettersEnd == nameStart) {
      return Optional.empty();
    }
    // With its digits when that is a name, such as that of a fraction, else without them.
    int numberedEnd = lettersEnd + digitsOfName(nameStart, lettersEnd);
    int nameEnd = numberedEnd > lettersEnd && endsName(numberedEnd) ? numberedEnd : lettersEnd;
    if (!endsName(nameEnd)
        || nameEnd - nameStart > LONGEST_ENTITY
        || !EntityNames.NAMES.contains(text.substring(nameStart, nameEnd))) {
      return Optional.empty();
    }
    int spanEnd = startsWith("{}", nameEnd) ? nameEnd + 2 : nameEnd;
    return Optional.of(new Entity(new Span(at, spanEnd), new Span(nameStart, nameEnd)));
  }

  /** An underscore and spaces, whatever follows them. */
  private Optional<Entity> spaces(int at, int nameStart) {
    int nameEnd = nameStart + 1;
    while (nameEnd < end && text.charAt(nameEnd) == ' ') {
      nameEnd++;
    }
    return nameEnd - nameStart - 1 <= EntityNames.MAX_SPACES
        ? Optional.of(new Entity(new Span(at, nameEnd), new Span(nameStart, nameEnd)))
        : Optional.empty();
  }

  /** Returns the number of digits after the few names that have some. */
  private int digitsOfName(int nameStart, int lettersEnd) {
    String digits =
        switch (text.substring(nameStart, Math.min(lettersEnd, nameStart + LONGEST_ENTITY))) {
          case "there" -> "4";
          case "sup" -> "1 2 3";
          case "frac" -> "12 14 32 34";
          default -> "";
        };
    for (String number : digits.split(" ")) {
      if (!number.isEmpty() && startsWith(number, lettersEnd)) {
        return number.length();
      }
    }
    return 0;
  }

  /** Returns whether the name of an entity may end here: no letter goes on with the word. */
  private boolean endsName(int at) {
    return at >= end || !OrgCharacters.isLetter(text.codePointAt(at));
  }

  private Optional<Macro> macro(int at) {
    int nameStart = at + 3;
    if (!startsWith("{{{", at) || nameStart >= end || !isAsciiLetter(text.charAt(nameStart))) {
      return Optional.empty();
    }
    int nameEnd = nameStart;
    while (nameEnd < end && isMacroCharacter(text.charAt(nameEnd))) {
      nameEnd++;
    }
    Span name = new Span(nameStart, nameEnd);
    if (startsWith("}}}", nameEnd)) {
      return Optional.of(new Macro(new Span(at, nameEnd + 3), name, Optional.empty()));
    }
    if (!startsWith("(", nameEnd)) {
      return Optional.empty();
    }
    int close = macroEnd.from(nameEnd + 1);
    return close < 0
        ? Optional.empty()
        : Optional.of(
            new Macro(new Span(at, close + 4), name, Optional.of(new Span(nameEnd + 1, close))));
  }

  private static boolean isMacroCharacter(char c) {
    return isAsciiLetter(c) || c >= '0' && c <= '9' || c == '-' || c == '_';
  }

  private static boolean isAsciiLetter(char c) {
    return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
  }

  /**
   * Returns whether a line ends here and nothing or only a {@code >} is at the start of the next.
   */
  private boolean endsAngleLink(int at) {
    if (text.charAt(at) != '\n') {
      return false;
    }
    int next = at + 1;
    while (next < end && (OrgCharacters.isBlank(text.charAt(next)) || text.charAt(next) == '\r')) {
      next++;
    }
    return next == end || text.charAt(next) == '\n' || text.charAt(next) == '>';
  }

  private boolean startsWith(String mark, int at) {
    return at + mark.length() <= end && text.startsWith(mark, at);
  }

  /**
   * Finds the next offset that satisfies a condition. It is asked with offsets that grow, and never
   * looks at a character twice.
   */
  private static final class Next {
    private final int limit;
    private final IntPredicate condition;
    private int from = -1;
    private int found = -1;

    private Next(int limit, IntPredicate condition) {
      this.limit = limit;
      this.condition = condition;
    }

    /** Returns the first offset that is {@code offset} or after it, or -1. */
    int from(int offset) {
      if (from >= 0 && offset >= from && (found < 0 || offset <= found)) {
        return found;
      }
      from = offset;
      found = -1;
      for (int at = offset; at < limit; at++) {
        if (condition.test(at)) {
          found = at;
          break;
        }
      }
      return found;
    }
  }
}
