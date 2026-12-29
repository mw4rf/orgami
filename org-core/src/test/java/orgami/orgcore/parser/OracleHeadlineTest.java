package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.orgcore.SyntaxDump;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningPair;

/**
 * Compares the headlines and their planning items with what Emacs reads in the same files, the
 * demonstration file included.
 */
class OracleHeadlineTest {
  private static final List<PlanningKeyword> ITEMS =
      List.of(PlanningKeyword.CLOSED, PlanningKeyword.DEADLINE, PlanningKeyword.SCHEDULED);

  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#all")
  void sameHeadlinesAndPlanningItems(SyntaxDump dump) {
    SourceText source = dump.source();
    Document document = ParserChecks.parseChecked(source, dump.settings(), dump.name());

    assertEquals(
        String.join("\n", dump.headlines().stream().map(OracleHeadlineTest::describe).toList()),
        String.join(
            "\n", document.allEntries().stream().map(entry -> describe(source, entry)).toList()));
  }

  /**
   * The parser of Org drops the words before a priority cookie; orgami keeps them, as {@code
   * org-get-heading} does, whose title the dump has too.
   */
  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#all")
  void wordsBeforeACookieStayInTheTitle(SyntaxDump dump) {
    SourceText source = dump.source();
    Document document = ParserChecks.parseChecked(source, dump.settings(), dump.name());

    for (int i = 0; i < dump.headlines().size(); i++) {
      HeadlineLine line = document.allEntries().get(i).headline();
      if (line.cookieInTitle().isPresent()) {
        assertEquals(
            dump.headlines().get(i).field("components-title"),
            line.title().map(source::text),
            dump.name() + ":" + dump.headlines().get(i).line());
      }
    }
  }

  private static String describe(SyntaxDump.Headline headline) {
    List<String> fields = new ArrayList<>();
    fields.add("line=" + headline.line());
    for (String name :
        List.of(
            "headline",
            "keyword",
            "priority",
            "comment",
            "title",
            "tags",
            "CLOSED",
            "DEADLINE",
            "SCHEDULED")) {
      headline.field(name).ifPresent(value -> fields.add(name + "=" + value));
    }
    return String.join(" ", fields);
  }

  private static String describe(SourceText source, Entry entry) {
    HeadlineLine line = entry.headline();
    List<String> fields = new ArrayList<>();
    fields.add("line=" + (source.positionAt(entry.span().start()).line() + 1));
    fields.add("headline=" + line.level());
    line.keyword().ifPresent(span -> fields.add("keyword=" + source.text(span)));
    line.priority()
        .map(source::text)
        .ifPresent(cookie -> fields.add("priority=" + cookie.substring(2, cookie.length() - 1)));
    if (line.commented()) {
      fields.add("comment=yes");
    }
    // Org trims the title, also of a carriage return in a file with mixed line endings.
    fields.add(
        "title="
            + titleAfterCookie(source, line)
                .map(source::text)
                .map(title -> title.replaceFirst("[ \t\r]+$", ""))
                .orElse(""));
    List<String> tags = line.tagNamesWithEmpty(source);
    if (!tags.isEmpty()) {
      fields.add("tags=:" + String.join(":", tags) + ":");
    }
    entry
        .planning()
        .ifPresent(planning -> {
          for (PlanningKeyword item : ITEMS) {
            planning.pairs().stream()
                .filter(pair -> itemOfOrgParser(pair) == item)
                .reduce((first, second) -> second)
                .flatMap(pair -> pair.timestamp())
                .ifPresent(stamp -> fields.add(item + "=" + source.text(stamp.span())));
          }
        });
    return String.join(" ", fields);
  }

  /**
   * V-07: the item that the dump has for a pair. Org's parser finds a planning word in any letter
   * case, then compares it with the capitals of {@code SCHEDULED:} and {@code DEADLINE:}, and takes
   * whatever is left for {@code CLOSED:}. So {@code deadline: <2024-02-29 Thu>} in {@code
   * oracle/cases/syntax/letter-case.org} is {@code CLOSED: <2024-02-29 Thu>} in its dump. orgami
   * keeps the kind of the word, as the commands of Org do, and marks its spelling.
   */
  private static PlanningKeyword itemOfOrgParser(PlanningPair pair) {
    return pair.inCapitals() ? pair.keyword() : PlanningKeyword.CLOSED;
  }

  /** Returns the part of the title that Org's parser keeps. */
  static Optional<Span> titleAfterCookie(SourceText source, HeadlineLine line) {
    if (line.cookieInTitle().isEmpty()) {
      return line.title();
    }
    int end = line.title().orElseThrow().end();
    int start = line.commentInTitle().or(line::cookieInTitle).orElseThrow().end();
    start = Blanks.skip(source, start, end);
    return start < end ? Optional.of(new Span(start, end)) : Optional.empty();
  }
}
