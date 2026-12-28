package orgami.orgcore.inline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

class StatisticsCookieTest {
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      nullValues = "-",
      value = {
        "[1/2];1/2",
        "[/];_/_",
        "[3/];3/_",
        "[/4];_/4",
        "[50%];50%",
        "[%];_%",
        "[00012345678901234567890/1];00012345678901234567890/1"
      })
  void forms(String text, String expected) {
    List<StatisticsCookie> found = findAll("Ab " + text + "c");

    assertEquals(1, found.size());
    assertEquals(new Span(3, 3 + text.length()), found.getFirst().span());
    assertEquals(expected, describe("Ab " + text + "c", found.getFirst()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"[]", "[1]", "[1/2", "[1 /2]", "[a/b]", "[-1/2]", "[1%2]", "[\u0663/2]"})
  void otherBrackets(String text) {
    assertTrue(findAll(text).isEmpty());
  }

  @Test
  void severalCookiesInASpan() {
    String text = "[9/9] =[1/2]=[[3%] [4/";

    assertEquals(
        "1/2 3%",
        StatisticsCookie.findAll(SourceText.of(text), new Span(1, text.length())).stream()
            .map(cookie -> describe(text, cookie))
            .collect(Collectors.joining(" ")));
    // The span ends inside the cookie.
    assertTrue(StatisticsCookie.findAll(SourceText.of(text), new Span(0, 4)).isEmpty());
  }

  /** DEMO-NOTES.md §3: one cookie, in the title of line 1058. */
  @Test
  void cookieOfTheDemoFile() {
    SourceText source = Fixtures.source(Fixtures.DEMO);
    Document document = OrgParser.parse(source, SyntaxSettings.DEFAULTS);

    assertEquals(
        List.of("1058 6/6"),
        document.allEntries().stream()
            .flatMap(entry -> entry.headline().title().stream())
            .flatMap(title -> StatisticsCookie.findAll(source, title).stream())
            .map(cookie ->
                source.positionAt(cookie.span().start()).line()
                    + 1
                    + " "
                    + describe(source.text(), cookie))
            .toList());
  }

  private static List<StatisticsCookie> findAll(String text) {
    return StatisticsCookie.findAll(SourceText.of(text), new Span(0, text.length()));
  }

  private static String describe(String text, StatisticsCookie cookie) {
    String done = cookie.done().map(span -> text.substring(span.start(), span.end())).orElse("_");
    String total = cookie.total().map(span -> text.substring(span.start(), span.end())).orElse("_");
    return cookie.percentage() ? done + "%" : done + "/" + total;
  }
}
