package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.TokenKind;

class HeadlineParserTest {
  /** Every subset of the optional parts, with several levels, terminators and widths of space. */
  @Test
  void everyCombinationOfParts() {
    int checked = 0;
    for (String stars : List.of("*", "****")) {
      for (String space : List.of(" ", "   ")) {
        for (String keyword : List.of("", "TODO", "DONE")) {
          for (String priority : List.of("", "[#B]", "[#12]")) {
            for (String comment : List.of("", "COMMENT")) {
              for (String title : List.of("", "Title", "Two words: [1/2] TODO")) {
                for (String tags : List.of("", ":one:", ":one:été:@2_#%:")) {
                  for (String trailing : List.of("", " ", " \t ")) {
                    for (String lineEnd : List.of("", "\n", "\r\n")) {
                      check(
                          stars, space, keyword, priority, comment, title, tags, trailing, lineEnd);
                      checked++;
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
    assertEquals(2 * 2 * 3 * 3 * 2 * 3 * 3 * 3 * 3, checked);
  }

  private static void check(
      String stars,
      String space,
      String keyword,
      String priority,
      String comment,
      String title,
      String tags,
      String trailing,
      String lineEnd) {
    List<String> parts =
        List.of(keyword, priority, comment, title, tags).stream()
            .filter(part -> !part.isEmpty())
            .toList();
    String text = stars + space + String.join(space, parts) + trailing + lineEnd;

    Document document =
        ParserChecks.parseChecked(SourceText.of(text), SyntaxSettings.DEFAULTS, text);
    HeadlineLine line = document.entries().getFirst().headline();

    assertEquals(stars.length(), line.level(), text);
    assertEquals(keyword, text(document, line.keyword()), text);
    assertEquals(priority, text(document, line.priority()), text);
    // After a priority cookie, Org reads the word only behind one space.
    boolean commented = !comment.isEmpty() && (priority.isEmpty() || space.length() == 1);
    assertEquals(commented, line.commented(), text);
    assertEquals(
        commented || comment.isEmpty() ? title : (comment + space + title).strip(),
        text(document, line.title()),
        text);
    assertEquals(tags, text(document, line.tags()), text);
    // Without any other part, all the space separates the stars from an empty title.
    assertEquals(parts.isEmpty() ? "" : trailing, text(document, line.trailingWhitespace()), text);
    assertEquals(lineEnd, text(document, line.token(TokenKind.LINE_END)), text);
  }

  /**
   * Particular lines, as Org 9.8.7 reads them, except that a title is never cut. Notation: keyword,
   * priority, COMMENT, title and tags between bars.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      ignoreLeadingAndTrailingWhitespace = false,
      value = {
        // The keyword is a whole word followed by a space or the end of the line.
        "* TODO;TODO||||",
        "* TODO\tx;|||TODO\tx|",
        "* TODOx y;|||TODOx y|",
        "* todo x;|||todo x|",
        "* TODO\u00A0x;|||TODO\u00A0x|",
        "* TODO DONE x;TODO|||DONE x|",
        "* NEXT x;|||NEXT x|",
        "* TODO :a:;TODO||||:a:",
        "* TODO\t:a:;|||TODO|:a:",
        // Priority.
        "* [#A]x;|[#A]||x|",
        "* TODO  \t[#A]\tx;TODO|[#A]||x|",
        "* TODO [#a] x;TODO|[#a]||x|",
        "* [#z] x;|[#z]||x|",
        "* [#\u017F] x;|||[#\u017F] x|",
        "* [#\u212A] x;|||[#\u212A] x|",
        "* [#0] x;|[#0]||x|",
        "* [#64] x;|[#64]||x|",
        "* [#65] x;|||[#65] x|",
        "* [#04] x;|||[#04] x|",
        "* [#AB] x;|||[#AB] x|",
        "* [#\u00E9] x;|||[#\u00E9] x|",
        "* [#A;|||[#A|",
        "* [#;|||[#|",
        "* [#] x;|||[#] x|",
        "* [# A] x;|||[# A] x|",
        "* TODO [#A] [#B] x;TODO|[#A]||[#B] x|",
        // Not in first position (V-01): the cookie counts and stays in the title.
        "* DONE WORD [#A] x;DONE|[#A]||WORD [#A] x|",
        "* x [#A] y;|[#A]||x [#A] y|",
        "* x[#7];|[#7]||x[#7]|",
        "* =[#A]= x;|[#A]||=[#A]= x|",
        "* [[#A]] x;|[#A]||[[#A]] x|",
        "* [#aa] [#65] [#B] [#C] :a:;|[#B]||[#aa] [#65] [#B] [#C]|:a:",
        "* [#a] [#B];|[#a]||[#B]|",
        "* COMMENT [#A] x;|[#A]||COMMENT [#A] x|",
        "* x [#A] COMMENT y;|[#A]|COMMENT|x [#A] COMMENT y|",
        "* x [#A]COMMENT;|[#A]|COMMENT|x [#A]COMMENT|",
        "* COMMENT x [#A] COMMENT :a:;|[#A]|COMMENT|COMMENT x [#A] COMMENT|:a:",
        "* x [#A]  COMMENT y;|[#A]||x [#A]  COMMENT y|",
        "* [#A]\tCOMMENT y;|[#A]||COMMENT y|",
        "* x [#A] [#B] COMMENT y;|[#A]||x [#A] [#B] COMMENT y|",
        // COMMENT.
        "* COMMENTx;|||COMMENTx|",
        "* comment x;|||comment x|",
        "* COMMENT\tx;|||COMMENT\tx|",
        "* COMMENT TODO x;||COMMENT|TODO x|",
        // Tags.
        "* x :a::b:;|||x|:a::b:",
        "* x ::;|||x ::|",
        "* x :a-b: :good:;|||x :a-b:|:good:",
        "* x :good:a-b:good:;|||x :good:a-b:good:|",
        "* x ::a:;|||x|::a:",
        "* x :::;|||x|:::",
        "* x :a:b;|||x :a:b|",
        "* x:a:;|||x:a:|",
        "* x\t:a:;|||x|:a:",
        "* x :a: :b:;|||x :a:|:b:",
        "* x :a-b:;|||x :a-b:|",
        "* x :\u00B2:;|||x :\u00B2:|",
        "* x :e\u0301:;|||x|:e\u0301:",
        "* x :a:\u00A0;|||x :a:\u00A0|",
        "* x\u00A0:a:;|||x\u00A0:a:|",
        "* x :\uD835\uDC00:;|||x|:\uD835\uDC00:",
        "* x :\uD83D\uDE00:;|||x :\uD83D\uDE00:|",
      })
  void particularLines(String text, String expected) {
    Document document =
        ParserChecks.parseChecked(SourceText.of(text), SyntaxSettings.DEFAULTS, text);
    HeadlineLine line = document.entries().getFirst().headline();

    assertEquals(
        expected,
        String.join(
            "|",
            text(document, line.keyword()),
            text(document, line.priority()),
            text(document, line.commentKeyword()),
            text(document, line.title()),
            text(document, line.tags())));
  }

  @Test
  void firstPositionOfThePriority() {
    assertTrue(headline("* TODO  [#A] x").priorityIsFirst());
    assertTrue(headline("* [#A]x [#B]").priorityIsFirst());
    assertEquals(Optional.empty(), headline("* [#A]x [#B]").cookieInTitle());
    assertFalse(headline("* x [#A]").priorityIsFirst());
    assertEquals(Optional.of(new Span(4, 8)), headline("* x [#A]").cookieInTitle());
    assertFalse(headline("* x").priorityIsFirst());
  }

  @Test
  void tagsWithAndWithoutEmptyNames() {
    SourceText source = SourceText.of("* x :a::\u00E9:a:\n");
    HeadlineLine line = headline(source.text());

    assertEquals(List.of("a", "\u00E9", "a"), line.tagNames(source));
    assertEquals(List.of(new Span(5, 6), new Span(8, 9), new Span(10, 11)), line.tagSpans(source));
    assertEquals(List.of("a", "", "\u00E9", "a"), line.tagNamesWithEmpty(source));

    assertEquals(List.of(), headline("* x :::").tagNames(SourceText.of("* x :::")));
    assertEquals(List.of("", ""), headline("* x :::").tagNamesWithEmpty(SourceText.of("* x :::")));
    assertEquals(List.of(), headline("* x").tagNamesWithEmpty(SourceText.of("* x")));
  }

  /** With mixed line endings, a carriage return is a character of the line (V-03). */
  @Test
  void carriageReturnBeforeMixedLineEndings() {
    Document mixed =
        ParserChecks.parseChecked(
            Fixtures.source("/synthetic/mixed-line-endings.org"),
            SyntaxSettings.DEFAULTS,
            "mixed-line-endings");
    assertEquals(2, mixed.entries().size());
    assertEquals(Optional.empty(), mixed.entries().getLast().headline().tags());

    assertTrue(headline("* x :tag:\r\n").tags().isPresent());
    assertEquals(Optional.empty(), headline("* x :tag:\r\n\n").tags());
    assertEquals(Optional.empty(), headline("* TODO\r\n\n").keyword());
  }

  @Test
  void loneCarriageReturnIsTitleText() {
    Document document = ParserChecks.parse("* x :a:\r");

    assertEquals("x :a:\r", text(document, document.entries().getFirst().headline().title()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"*", "*\tx", "*x", " * x", "*\n", "*\u00A0x", "", "x\r* y"})
  void notHeadlines(String text) {
    assertTrue(ParserChecks.parse(text).entries().isEmpty(), text);
  }

  @Test
  void keywordsComeFromTheSettings() {
    SourceText source = SourceText.of("* TODO a\n* WAIT b\n* wait c\n* A/B d\n");
    SyntaxSettings settings = new SyntaxSettings(Set.of("WAIT", "A/B"));

    Document document = ParserChecks.parseChecked(source, settings, "keywords");

    assertEquals(
        ",WAIT,,A/B",
        document.entries().stream()
            .map(entry -> text(document, entry.headline().keyword()))
            .collect(Collectors.joining(",")));
  }

  @Test
  void impossibleKeywordsAreRefused() {
    assertThrows(IllegalArgumentException.class, () -> new SyntaxSettings(Set.of("")));
    assertThrows(IllegalArgumentException.class, () -> new SyntaxSettings(Set.of("IN PROGRESS")));
  }

  private static HeadlineLine headline(String text) {
    return ParserChecks.parse(text).entries().getFirst().headline();
  }

  private static String text(Document document, Optional<Span> span) {
    return span.map(document.source()::text).orElse("");
  }
}
