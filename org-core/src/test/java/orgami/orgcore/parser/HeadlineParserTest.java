package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    assertEquals(!comment.isEmpty(), line.commented(), text);
    assertEquals(title, text(document, line.title()), text);
    assertEquals(tags, text(document, line.tags()), text);
    // Without any other part, all the space separates the stars from an empty title.
    assertEquals(parts.isEmpty() ? "" : trailing, text(document, line.trailingWhitespace()), text);
    assertEquals(lineEnd, text(document, line.token(TokenKind.LINE_END)), text);
  }

  /**
   * Particular lines. The expected parts were read from Emacs 32.0.50 with Org 9.8.7, except where
   * a comment says otherwise. Notation: keyword, priority, COMMENT, title and tags between bars.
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
        "* [#0] x;|[#0]||x|",
        "* [#64] x;|[#64]||x|",
        "* [#65] x;|||[#65] x|",
        "* [#04] x;|||[#04] x|",
        "* [#AB] x;|||[#AB] x|",
        "* [#\u00E9] x;|||[#\u00E9] x|",
        "* [#A;|||[#A|",
        "* [#;|||[#|",
        "* TODO [#A] [#B] x;TODO|[#A]||[#B] x|",
        // Verify V-01: Emacs takes these two cookies and drops the words before them.
        "* DONE FACTURER [#A] x;DONE|||FACTURER [#A] x|",
        "* x [#A] y;|||x [#A] y|",
        // COMMENT.
        "* COMMENTx;|||COMMENTx|",
        "* comment x;|||comment x|",
        "* COMMENT\tx;|||COMMENT\tx|",
        "* COMMENT TODO x;||COMMENT|TODO x|",
        // Tags.
        "* x :a::b:;|||x|:a::b:",
        "* x ::;|||x ::|",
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
        // Not read from Emacs.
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
            text(document, line.token(TokenKind.COMMENT_KEYWORD)),
            text(document, line.title()),
            text(document, line.tags())));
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

  private static String text(Document document, Optional<Span> span) {
    return span.map(document.source()::text).orElse("");
  }
}
