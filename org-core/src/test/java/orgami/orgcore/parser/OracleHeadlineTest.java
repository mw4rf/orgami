package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.orgcore.SyntaxDump;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;

/** Compares the parts of the headlines with what Emacs reads in the same files. */
class OracleHeadlineTest {
  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#all")
  void sameKeywordPriorityCommentAndTags(SyntaxDump dump) {
    SourceText source = dump.source();
    Document document = ParserChecks.parseChecked(source, dump.settings(), dump.name());

    List<String> expected = new ArrayList<>();
    for (SyntaxDump.Headline headline : dump.headlines()) {
      expected.add(
          describe(
              headline.line(),
              headline.field("keyword"),
              headline.field("priority"),
              headline.field("comment").isPresent(),
              headline.field("tags")));
    }
    List<String> found = new ArrayList<>();
    for (Entry entry : document.allEntries()) {
      HeadlineLine line = entry.headline();
      List<String> tags = line.tagNamesWithEmpty(source);
      found.add(
          describe(
              source.positionAt(entry.span().start()).line() + 1,
              line.keyword().map(source::text),
              line.priority().map(source::text).map(text -> text.substring(2, text.length() - 1)),
              line.commented(),
              tags.isEmpty() ? Optional.empty() : Optional.of(":" + String.join(":", tags) + ":")));
    }
    assertEquals(String.join("\n", expected), String.join("\n", found));
  }

  private static String describe(
      int line,
      Optional<String> keyword,
      Optional<String> priority,
      boolean comment,
      Optional<String> tags) {
    return line
        + " keyword="
        + keyword.orElse("")
        + " priority="
        + priority.orElse("")
        + " comment="
        + comment
        + " tags="
        + tags.orElse("");
  }
}
