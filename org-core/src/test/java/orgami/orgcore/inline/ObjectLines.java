package orgami.orgcore.inline;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.orgcore.inline.Link.Kind;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;

/**
 * Describes objects as the dumps of Emacs do ({@code oracle/README.md}): type, first and last
 * character, and for a link its form, its type and its path.
 */
public final class ObjectLines {
  /** What orgami leaves in the text. */
  private static final Set<String> NOT_INTERPRETED =
      Set.of(
          "citation",
          "citation-reference",
          "export-snippet",
          "inline-babel-call",
          "inline-src-block",
          "latex-fragment",
          "line-break",
          "subscript",
          "superscript");

  /** Those of them that hold other objects, which are objects of the text for orgami. */
  private static final Set<String> TRANSPARENT = Set.of("subscript", "superscript");

  private static final Set<String> INTERPRETED =
      Set.of(
          "bold",
          "code",
          "entity",
          "footnote-reference",
          "italic",
          "link",
          "macro",
          "radio-target",
          "statistics-cookie",
          "strike-through",
          "target",
          "timestamp",
          "underline",
          "verbatim");

  /** The occurrence of a radio target, a link without any mark of its own. */
  private static final String RADIO_LINK = "plain radio ";

  private static final Pattern LINE =
      Pattern.compile("([a-z-]+) (\\d+):(\\d+)-(\\d+):(\\d+)(?: (.*))?", Pattern.DOTALL);

  private ObjectLines() {}

  /** Returns every type of object that a title or a paragraph may hold for Emacs. */
  public static Set<String> types() {
    Set<String> types = new TreeSet<>(INTERPRETED);
    types.addAll(NOT_INTERPRETED);
    return types;
  }

  /** Two lists of lines that are equal when orgami reads what Emacs does. */
  public record Comparison(List<String> emacs, List<String> orgami) {}

  /**
   * Compares the objects of Emacs with those of spans of a text, both without the types that orgami
   * does not interpret and without what depends on them:
   *
   * <ul>
   *   <li>what starts inside such an object, but for subscripts and superscripts, whose contents
   *       are compared;
   *   <li>an object that orgami finds across the end of one, such as a link of which Emacs took the
   *       first letters for a subscript, and what Emacs reads in its place.
   * </ul>
   *
   * @throws IllegalArgumentException if Emacs found an object of a type unknown here
   */
  public static Comparison compare(List<String> emacs, SourceText source, List<Span> texts) {
    List<String> expected = new ArrayList<>();
    List<Range> notInterpreted = new ArrayList<>();
    List<Range> hidden = new ArrayList<>();
    for (String line : emacs) {
      Matcher parts = match(line);
      String type = parts.group(1);
      boolean radioLink = type.equals("link") && parts.group(6).startsWith(RADIO_LINK);
      if (radioLink || TRANSPARENT.contains(type)) {
        notInterpreted.add(Range.of(line));
      } else if (NOT_INTERPRETED.contains(type)) {
        notInterpreted.add(Range.of(line));
        hidden.add(Range.of(line));
      } else if (INTERPRETED.contains(type)) {
        expected.add(line);
      } else {
        throw new IllegalArgumentException("unknown type of object: " + type);
      }
    }
    List<String> found = new ArrayList<>();
    for (Span text : texts) {
      for (InlineObject object : InlineParser.all(source, text)) {
        String line = describe(source, object);
        Range range = Range.of(line);
        if (notInterpreted.stream().anyMatch(range::startsInsideAndEndsAfter)) {
          hidden.add(range);
        } else {
          found.add(line);
        }
      }
    }
    expected.removeIf(line -> hidden.stream().anyMatch(Range.of(line)::startsInside));
    found.removeIf(line -> hidden.stream().anyMatch(Range.of(line)::startsInside));
    return new Comparison(expected, found);
  }

  private static Matcher match(String line) {
    Matcher parts = LINE.matcher(line);
    if (!parts.matches()) {
      throw new IllegalArgumentException("not an object");
    }
    return parts;
  }

  /** The places of the first and the last character. */
  private record Range(long first, long last) {
    static Range of(String line) {
      Matcher parts = match(line);
      return new Range(place(parts, 2), place(parts, 4));
    }

    boolean startsInside(Range other) {
      return other.first <= first && first <= other.last;
    }

    boolean startsInsideAndEndsAfter(Range other) {
      return startsInside(other) && last > other.last;
    }
  }

  private static long place(Matcher parts, int group) {
    return Long.parseLong(parts.group(group)) << 32 | Long.parseLong(parts.group(group + 1));
  }

  private static String describe(SourceText source, InlineObject object) {
    Span span = object.span();
    return type(object)
        + " "
        + place(source, span.start())
        + "-"
        + place(source, source.text().offsetByCodePoints(span.end(), -1))
        + (object instanceof Link link ? " " + link(source, link) : "");
  }

  /** Emacs counts characters, and does not see the byte order mark. */
  private static String place(SourceText source, int offset) {
    TextPosition position = source.positionAt(offset);
    int lineStart = source.lineSpan(position.line()).start();
    if (lineStart == 0 && source.text().startsWith("\uFEFF")) {
      lineStart++;
    }
    return (position.line() + 1) + ":" + (source.text().codePointCount(lineStart, offset) + 1);
  }

  private static String type(InlineObject object) {
    return switch (object) {
      case Emphasis emphasis -> emphasis.style().name().toLowerCase(Locale.ROOT).replace('_', '-');
      case Link _ -> "link";
      case InlineTimestamp _ -> "timestamp";
      case StatisticsCookie _ -> "statistics-cookie";
      case Target target -> target.radio() ? "radio-target" : "target";
      case FootnoteReference _ -> "footnote-reference";
      case Entity _ -> "entity";
      case Macro _ -> "macro";
    };
  }

  /** Org writes the type of a file in lower case, the others as in the text. */
  private static String link(SourceText source, Link link) {
    Optional<String> written = link.type().map(source::text);
    String type =
        switch (link.kind()) {
          case FILE -> "file" + written.map(name -> name.substring("file".length())).orElse("");
          case ID, EXTERNAL -> written.orElseThrow();
          case CUSTOM_ID -> "custom-id";
          case CODE_REFERENCE -> "coderef";
          case HEADING, FUZZY -> "fuzzy";
        };
    return link.form().name().toLowerCase(Locale.ROOT)
        + " "
        + type
        + " "
        + (link.kind() == Kind.HEADING ? "*" : "")
        + link.pathText(source)
        + link.search().map(search -> "::" + source.text(search)).orElse("");
  }
}
