package orgami.orgcore.inline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.inline.Link.Form;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.Trees;

/**
 * The objects one by one, with their parts. {@code OracleInlineTest} compares them with those of
 * Emacs. In the tables, {@code ¶} is a line feed.
 */
class InlineParserTest {
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '\u0001',
      nullValues = "-",
      value = {
        "*b* /i/ _u_ +s+ =v= ~c~;BOLD(b) ITALIC(i) UNDERLINE(u) STRIKE_THROUGH(s) VERBATIM(v) CODE(c)",
        "a (*b*), '/i/' {=v=} -~c~-;BOLD(b) ITALIC(i) VERBATIM(v) CODE(c)",
        "*two words*;BOLD(two words)",
        "*over¶a line*;BOLD(over¶a line)",
        "a*b*;-",
        "*b*c;-",
        "* b*;-",
        "*b *;-",
        "**;-",
        "***;BOLD(*)",
        "**b**;BOLD(*b*) >BOLD(b)",
        "*a* b*;BOLD(a)",
        "*a*b c*;BOLD(a*b c)",
        "*a =b* c=;BOLD(a =b)",
        "=a *b* c=;VERBATIM(a *b* c)",
        "x/y/z and a/b;-",
        "*/both/*;BOLD(/both/) >ITALIC(both)",
        "*a /b _c_/*;BOLD(a /b _c_/) >ITALIC(b _c_) >>UNDERLINE(c)",
        "\u00A0*b*\u00A0;BOLD(b)",
        "\u00AB*b*;-",
        "*b*[1];BOLD(b)",
        "*b*];-",
      })
  void emphasis(String text, String expected) {
    check(text, expected);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      nullValues = "-",
      value = {
        "[[a]];BRACKET FUZZY(a)",
        "x[[a b][c]]y;BRACKET FUZZY(a b)[c]",
        "[[*A title]];BRACKET HEADING(A title)",
        "[[#name]];BRACKET CUSTOM_ID(name)",
        "[[(ref)]];BRACKET CODE_REFERENCE(ref)",
        "[[id:AB-1][c]];BRACKET ID(id|AB-1)[c]",
        "[[file:a b.org]];BRACKET FILE(file|a b.org)",
        "[[file:a.org::*T::u][c]];BRACKET FILE(file|a.org::*T::u)[c]",
        "[[file+emacs:/a]];BRACKET FILE(file+emacs|/a)",
        "[[file:///a/b]];BRACKET FILE(file|/a/b)",
        "[[file://h/b]];BRACKET FILE(file|//h/b)",
        "[[./a.org]];BRACKET FILE(./a.org)",
        "[[../a.org::3]];BRACKET FILE(../a.org::3)",
        "[[/a/b]] [[~/c]] [[~d]];BRACKET FILE(/a/b) BRACKET FILE(~/c) BRACKET FUZZY(~d)",
        "[[.a]];BRACKET FUZZY(.a)",
        "[[https://a.example/b][c]];BRACKET EXTERNAL(https|//a.example/b)[c]",
        "[[mailto:a@b.example]];BRACKET EXTERNAL(mailto|a@b.example)",
        "[[HTTPS://a]];BRACKET EXTERNAL(HTTPS|//a)",
        "[[unknown:a]];BRACKET FUZZY(unknown:a)",
        "[[a\\[1\\]]];BRACKET FUZZY(a[1])",
        "[[a\\\\]];BRACKET FUZZY(a\\)",
        "[[a\\b]];BRACKET FUZZY(a\\b)",
        "[[a\\]];-",
        "[[a  ¶  b]];BRACKET FUZZY(a b)",
        "[[]];-",
        "[[a][]];-",
        "[[a][]]];BRACKET FUZZY(a)[]]",
        "[[a][b] c]];BRACKET FUZZY(a)[b] c]",
        "[[a][b]]];BRACKET FUZZY(a)[b]",
        "[[a] ];-",
        "[[a[b]];-",
        "[[a;-",
        "[[a][*b* https://c [1/2]]];BRACKET FUZZY(a)[*b* https://c [1/2] >BOLD(b)",
        "[[a][b [1/2] \\pi]];BRACKET FUZZY(a)[b [1/2] \\pi] >COOKIE[1/2] >ENTITY(pi)",
      })
  void bracketLinks(String text, String expected) {
    check(text, expected);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      nullValues = "-",
      value = {
        "See https://a.example/b.;PLAIN EXTERNAL(https|//a.example/b)",
        "https://a.example/b/, c;PLAIN EXTERNAL(https|//a.example/b/)",
        "(https://a.example/b);PLAIN EXTERNAL(https|//a.example/b)",
        "https://a.example/b_(c)_d;PLAIN EXTERNAL(https|//a.example/b_(c)_d)",
        "https://a.example/(b(c)).;PLAIN EXTERNAL(https|//a.example/(b(c)))",
        "https://a.example/(b(c(d)));PLAIN EXTERNAL(https|//a.example/)",
        "https://a.example/b?c=d&e=f!;PLAIN EXTERNAL(https|//a.example/b?c=d&e=f)",
        "https://a.example/\u00E9t\u00E9\u2026;PLAIN EXTERNAL(https|//a.example/\u00E9t\u00E9)",
        "https://a-;PLAIN EXTERNAL(https|//a-)",
        "file:a.org::b;PLAIN FILE(file|a.org::b)",
        "id:AB-1;PLAIN ID(id|AB-1)",
        "xhttps://a.example;-",
        "\u00E9https://a.example;-",
        "\u65E5https://a.example;PLAIN EXTERNAL(https|//a.example)",
        "-https://a.example;PLAIN EXTERNAL(https|//a.example)",
        "http:a;-",
        "http:;-",
        "http: a;-",
        "unknown://a.example;-",
        "<https://a.example/b c>;ANGLE EXTERNAL(https|//a.example/b c)",
        "<https://a¶  b>;ANGLE EXTERNAL(https|//ab)",
        "<https:a¶¶b>;-",
        "<https:a¶ >;-",
        "<unknown:a>;-",
        "<mailto:a@b.example>;ANGLE EXTERNAL(mailto|a@b.example)",
      })
  void linksWithoutDoubleBrackets(String text, String expected) {
    check(text, expected);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '\u0001',
      nullValues = "-",
      value = {
        "a <2026-12-02 Wed> [2026-12-02 Wed 10:00];TIMESTAMP TIMESTAMP",
        "<2026-12-02 Wed>--<2026-12-03 Thu>;TIMESTAMP",
        "<%%(diary-float t 4 2)>;TIMESTAMP",
        "<2026-12-02;-",
        "[2026-12-02 Wed] [1/2] [%] [1];TIMESTAMP COOKIE[1/2] COOKIE[%]",
        "<<a b>> <<<c>>>;TARGET(a b) RADIO(c)",
        "<<<*c* [1/2] {{{d}}} [[e]]>>>;RADIO(*c* [1/2] {{{d}}} [[e]]) >BOLD(c)",
        "<< a>> <<a >> <<>> <<a¶b>> <<a>;-",
        "<<<a>>;TARGET(a)",
        "a[fn:1] [fn:a-b:c [d] *e*] [fn::f];FOOTNOTE(1|) FOOTNOTE(a-b|c [d] *e*) >BOLD(e) FOOTNOTE(|f)",
        "[fn:] [fn:a b] [fn:a:b;-",
        "[fn:a.b] x;-",
        "\\alpha \\beta{}x \\pi1 \\pi\u00E9 \\there4 \\frac12 \\frac13;"
            + "ENTITY(alpha) ENTITY(beta) ENTITY(pi) ENTITY(there4) ENTITY(frac12)",
        "\\_  a;ENTITY(_  )",
        "\\foo \\alphab \\frac12x \\sup1x;ENTITY(sup)",
        "[FN:1] [fN:1];FOOTNOTE(1|)",
        "\\ a \\1 \\;-",
        "{{{a}}} {{{b-1(c, (d))}}} {{{e()}}};MACRO(a) MACRO(b-1|c, (d)) MACRO(e|)",
        "{{{1a}}} {{{a b}}} {{{a(b}}} {{{a(b)}};-",
      })
  void otherObjects(String text, String expected) {
    check(text, expected);
  }

  /** Each text is one object from its first character to its last. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "*b*",
        "/i/",
        "_u_",
        "+s+",
        "=v=",
        "~c~",
        "[[a]]",
        "[[a][b]]",
        "<https://a>",
        "https://a",
        "<2026-12-02 Wed>",
        "[2026-12-02 Wed]--[2026-12-03 Thu]",
        "[1/2]",
        "<<a>>",
        "<<<a>>>",
        "[fn:1]",
        "[fn::a [b]]",
        "\\pi",
        "\\pi{}",
        "{{{a}}}",
        "{{{a(b)}}}"
      })
  void spansCoverTheWholeObject(String text) {
    SourceText source = SourceText.of("(" + text + ")");

    assertEquals(
        List.of(text),
        InlineParser.parse(source, new Span(0, source.length())).stream()
            .map(object -> source.text(object.span()))
            .toList());
  }

  private static void check(String text, String expected) {
    SourceText source = SourceText.of(text.replace('\u00B6', '\n'));
    Span span = new Span(0, source.length());
    List<String> found = new ArrayList<>();
    describe(source, InlineParser.parse(source, span), "", found);

    assertEquals(expected == null ? "" : expected, String.join(" ", found).replace('\n', '\u00B6'));
    // The text around the span has no part in the result.
    SourceText inside = SourceText.of("x " + source.text() + "x");
    assertEquals(
        InlineParser.all(source, span).size(),
        InlineParser.all(inside, new Span(2, 2 + source.length())).size());
  }

  private static void describe(
      SourceText source, List<InlineObject> objects, String depth, List<String> found) {
    for (InlineObject object : objects) {
      found.add(depth + describe(source, object));
      describe(source, InlineParser.parseContents(source, object), depth + ">", found);
    }
  }

  private static String describe(SourceText source, InlineObject object) {
    return switch (object) {
      case Emphasis node -> node.style() + "(" + source.text(node.text()) + ")";
      case Link link ->
          link.form()
              + " "
              + link.kind()
              + "("
              + link.type().map(type -> source.text(type) + "|").orElse("")
              + link.pathText(source)
              + link.search().map(search -> "::" + source.text(search)).orElse("")
              + ")"
              + link.description().map(span -> "[" + source.text(span) + "]").orElse("");
      case InlineTimestamp _ -> "TIMESTAMP";
      case StatisticsCookie cookie -> "COOKIE" + source.text(cookie.span());
      case Target target ->
          (target.radio() ? "RADIO(" : "TARGET(") + source.text(target.name()) + ")";
      case FootnoteReference note ->
          "FOOTNOTE("
              + note.label().map(source::text).orElse("")
              + "|"
              + note.definition().map(source::text).orElse("")
              + ")";
      case Entity entity -> "ENTITY(" + source.text(entity.name()) + ")";
      case Macro macro ->
          "MACRO("
              + source.text(macro.name())
              + macro.arguments().map(span -> "|" + source.text(span)).orElse("")
              + ")";
    };
  }

  /** Links of plan/examples/DEMO-NOTES.md §3, and the address in the list of line 1287. */
  @Test
  void linksOfTheDemoFile() {
    Document document =
        OrgParser.parse(Fixtures.source(Fixtures.DEMO), new SyntaxSettings(Set.of("TODO", "DONE")));
    SourceText source = document.source();
    List<String> bracket = new ArrayList<>();
    List<String> others = new ArrayList<>();
    for (Span span : textSpans(document)) {
      for (InlineObject object : InlineParser.all(source, span)) {
        if (object instanceof Link link) {
          String line = (source.positionAt(link.span().start()).line() + 1) + " " + link.kind();
          (link.form() == Form.BRACKET ? bracket : others).add(line);
        }
      }
    }

    assertEquals(
        List.of("407 FUZZY", "650 FILE", "772 ID", "936 FILE", "979 FILE", "1424 EXTERNAL"),
        bracket);
    assertEquals(List.of("1287 EXTERNAL"), others);
  }

  private static List<Span> textSpans(Document document) {
    List<Span> spans = new ArrayList<>();
    Trees.walk(
        document,
        node -> {
          if (node instanceof Entry entry) {
            entry.headline().title().ifPresent(spans::add);
          } else if (node instanceof Paragraph paragraph) {
            spans.add(paragraph.span());
          }
          return true;
        });
    return spans;
  }

  /** Objects are in the span, in order, apart from each other, and inside those that hold them. */
  @Test
  void randomTextsGiveObjectsInOrder() {
    String[] alphabet = {
      "*",
      "/",
      "_",
      "+",
      "=",
      "~",
      "[",
      "]",
      "[[",
      "]]",
      "][",
      "<",
      ">",
      "<<",
      ">>",
      "[fn:",
      ":",
      "a",
      "b c",
      " ",
      " ",
      "\n",
      "\r\n",
      "\\",
      "\\alpha",
      "{}",
      "{{{",
      "}}}",
      "(",
      ")",
      "https:",
      "file:",
      "//x",
      "id:",
      "::",
      "#",
      "[1/2]",
      "<2026-12-02",
      "[2026-12-02 Wed]",
      "--",
      "<%%(",
      ".",
      "-",
      "\u00E9",
      "\uD83D",
      "\uD83D\uDE00",
      "\u00A0",
      "\0"
    };
    for (int seed = 0; seed < 20_000; seed++) {
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder();
      for (int i = random.nextInt(40); i > 0; i--) {
        text.append(alphabet[random.nextInt(alphabet.length)]);
      }
      SourceText source = SourceText.of(text.toString());
      int start = Math.min(random.nextInt(3), source.length());
      checkOrder(source, new Span(start, source.length()), null, "seed " + seed);
    }
  }

  private static void checkOrder(SourceText source, Span span, InlineObject parent, String label) {
    List<InlineObject> objects =
        parent == null
            ? InlineParser.parse(source, span)
            : InlineParser.parseContents(source, parent);
    int at = span.start();
    for (InlineObject object : objects) {
      assertTrue(object.span().start() >= at && !object.span().isEmpty(), label);
      at = object.span().end();
      if (object instanceof Link link) {
        link.pathText(source);
      }
      object
          .contents()
          .ifPresent(contents -> {
            assertTrue(contents.start() > object.span().start(), label);
            assertTrue(contents.end() < object.span().end(), label);
            checkOrder(source, contents, object, label);
          });
    }
    assertTrue(at <= span.end(), label);
  }

  /** Texts on which a search that starts again at each character would take hours. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "*",
        " *a",
        " *a /b _c +d =e ~f",
        "*a ",
        "[",
        "]",
        "[[",
        "[[a",
        "[[a][",
        "[[a][b",
        "[[a\\[",
        "\\",
        "\\a",
        "[fn:",
        "[fn:a:",
        "[fn::a",
        "[1",
        "[1/",
        "<",
        "<<",
        "<<a",
        "<<<a",
        "<https:",
        "<https:a",
        "<https:a\n",
        "<https:\n \n",
        "<2026-12-02 ",
        "<%%(",
        "<%%(a",
        "[2026-12-02 x",
        "{{{",
        "{{{a",
        "{{{a(",
        "{{{a(}}}",
        "https:",
        "https:(",
        "https:((",
        "https:(a",
        "https:.",
        "https:(a(b",
        "https:(https:.",
        "h",
        "a ",
        " ",
        "\n",
        "https:a(b)",
        "([<",
        "_ ",
        "\\_ "
      })
  void hostileTextsTakeLinearTime(String unit) {
    String repeated = unit.repeat(1_000_000 / unit.length());
    for (String text :
        List.of(
            repeated,
            repeated + " \n\n>]]}}})}}}*/",
            "https:(" + repeated,
            "[[a][" + repeated + "]]",
            "*" + repeated + "*",
            repeated + "\n" + " ".repeat(1_000_000) + ">")) {
      SourceText source = SourceText.of(text);
      assertTimeout(
          Duration.ofSeconds(20), () -> InlineParser.all(source, new Span(0, text.length())));
    }
  }

  @Test
  void depthIsLimited() {
    int depth = 100;
    String text = "[fn::".repeat(depth) + "a" + "]".repeat(depth);
    SourceText source = SourceText.of(text);

    assertEquals(
        InlineParser.MAX_DEPTH, InlineParser.all(source, new Span(0, text.length())).size());
  }
}
