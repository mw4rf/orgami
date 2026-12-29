package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.PlanningLine;
import orgami.orgcore.tree.PlanningPair;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.Trees;

class PlanningParserTest {
  /** The line after a headline, and the pairs expected; {@code -} stands for no timestamp. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      ignoreLeadingAndTrailingWhitespace = false,
      value = {
        "SCHEDULED: <2026-12-02 Wed>|SCHEDULED <2026-12-02 Wed>",
        "  \tDEADLINE: <2026-12-02 Wed> \t|DEADLINE <2026-12-02 Wed>",
        "CLOSED: [2026-12-02 Wed 10:00] DEADLINE: <2026-12-03 Thu 09:00-12:00> SCHEDULED:"
            + " <2026-12-01 Tue>|CLOSED [2026-12-02 Wed 10:00], DEADLINE <2026-12-03 Thu"
            + " 09:00-12:00>, SCHEDULED <2026-12-01 Tue>",
        "SCHEDULED:<2026-12-02 Wed>DEADLINE:   <2026-12-03 Thu>|SCHEDULED <2026-12-02 Wed>,"
            + " DEADLINE <2026-12-03 Thu>",
        "SCHEDULED: <2026-12-02 Wed>--<2026-12-03 Thu>|SCHEDULED <2026-12-02 Wed>--<2026-12-03"
            + " Thu>",
        "SCHEDULED: <%%(diary-float 12 5 2)>|SCHEDULED <%%(diary-float 12 5 2)>",
        "SCHEDULED: <2026-02-30 Mon>|SCHEDULED <2026-02-30 Mon>",
        "SCHEDULED: <2026-12-02 Wed> and more|SCHEDULED <2026-12-02 Wed>",
        "SCHEDULED: later DEADLINE: <2026-12-03 Thu>|SCHEDULED -, DEADLINE <2026-12-03 Thu>",
        "SCHEDULED: later|SCHEDULED -",
        "SCHEDULED:|SCHEDULED -",
        // V-07: a word that is not in capitals keeps its kind; the star is for its spelling.
        "deadline: <2026-12-02 Wed>|DEADLINE* <2026-12-02 Wed>",
        "Scheduled: <2026-12-02 Wed>|SCHEDULED* <2026-12-02 Wed>",
        "closed: [2026-12-02 Wed]|CLOSED* [2026-12-02 Wed]",
        "deadline: later|DEADLINE* -",
        "scheduled: <2026-12-02 Wed> deadline: <2026-12-03 Thu>|SCHEDULED* <2026-12-02 Wed>,"
            + " DEADLINE* <2026-12-03 Thu>",
        "CLOSED: [2026-12-02 Wed] Deadline: <2026-12-03 Thu> SCHEDULED: <2026-12-01 Tue>|CLOSED"
            + " [2026-12-02 Wed], DEADLINE* <2026-12-03 Thu>, SCHEDULED <2026-12-01 Tue>",
      })
  void planningLines(String line, String expected) {
    for (String lineEnd : List.of("", "\n", "\r\n")) {
      Document document = parse("* a" + (lineEnd.isEmpty() ? "\n" : lineEnd) + line + lineEnd);
      Entry entry = document.entries().getFirst();

      PlanningLine planning = entry.planning().orElseThrow();
      assertTrue(entry.section().isEmpty());
      assertEquals(
          expected,
          planning.pairs().stream()
              .map(p ->
                  p.keyword()
                      + (p.inCapitals() ? " " : "* ")
                      + p.timestamp().map(document::text).orElse("-"))
              .collect(Collectors.joining(", ")));
      assertEquals(
          lineEnd, planning.token(TokenKind.LINE_END).map(document.source()::text).orElse(""));
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "SCHEDULED: <2026-12-02 Wed>",
        "* a\n\nSCHEDULED: <2026-12-02 Wed>",
        "* a\ntext\nSCHEDULED: <2026-12-02 Wed>",
        "* a\ntext SCHEDULED: <2026-12-02 Wed>",
        "* a\nSCHEDULEDX: <2026-12-02 Wed>",
        "* a\nSCHEDULED <2026-12-02 Wed>",
        "* a\n\u017Fcheduled: <2026-12-02 Wed>",
        "* a\n\u00A0SCHEDULED: <2026-12-02 Wed>",
      })
  void sameShapeElsewhereIsAParagraph(String text) {
    Document document = parse(text);

    assertEquals(List.of(), Trees.all(document, PlanningLine.class));
    assertEquals(1, Trees.all(document, Paragraph.class).size());
  }

  @Test
  void onlyTheFirstLineIsAPlanningLine() {
    Document document =
        parse("* a\nCLOSED: [2026-12-02 Wed]\nSCHEDULED: <2026-12-02 Wed>\nDEADLINE: x\n");

    assertEquals(1, Trees.all(document, PlanningLine.class).size());
    assertEquals(1, document.entries().getFirst().section().orElseThrow().elements().size());
  }

  /** Emacs 32.0.50 gives no scheduled date to the second line. */
  @Test
  void lastPairOfAKeywordCounts() {
    Document two = parse("* a\nSCHEDULED: <2026-12-02 Wed> SCHEDULED: <2026-12-03 Thu>");
    PlanningLine line = two.entries().getFirst().planning().orElseThrow();
    assertEquals(2, line.pairs().size());
    assertEquals(line.pairs().getLast(), line.pair(PlanningKeyword.SCHEDULED).orElseThrow());
    assertEquals(Optional.empty(), line.pair(PlanningKeyword.CLOSED));

    Document emptied = parse("* a\nSCHEDULED: <2026-12-02 Wed> SCHEDULED: later");
    assertEquals(
        Optional.empty(),
        emptied
            .entries()
            .getFirst()
            .planning()
            .orElseThrow()
            .pair(PlanningKeyword.SCHEDULED)
            .orElseThrow()
            .timestamp());
  }

  @Test
  void agendaSeesTheWordsInCapitals() {
    PlanningLine line =
        parse(
                "* a\nDEADLINE: <2026-12-02 Wed> deadline: <2026-12-03 Thu> scheduled: <2026-12-01"
                    + " Tue>")
            .entries()
            .getFirst()
            .planning()
            .orElseThrow();
    List<PlanningPair> pairs = line.pairs();

    assertEquals(3, pairs.size());
    assertEquals(Optional.of(pairs.get(1)), line.pair(PlanningKeyword.DEADLINE));
    assertEquals(Optional.of(pairs.get(2)), line.pair(PlanningKeyword.SCHEDULED));
    assertEquals(List.of(pairs.get(0)), line.agendaPairs());
    assertEquals(Optional.of(pairs.get(0)), line.agendaPair(PlanningKeyword.DEADLINE));
    assertEquals(Optional.empty(), line.agendaPair(PlanningKeyword.SCHEDULED));
  }

  /** Harness test {@code orgami-oracle-letter-case-of-planning-words-in-the-agenda}. */
  @Test
  void agendaSeesNothingOnALineThatStartsInLowerCase() {
    PlanningLine line =
        parse("* a\n  deadline: <2026-12-02 Wed> DEADLINE: <2026-12-03 Thu>")
            .entries()
            .getFirst()
            .planning()
            .orElseThrow();

    assertEquals(List.of(), line.agendaPairs());
    assertEquals(Optional.empty(), line.agendaPair(PlanningKeyword.DEADLINE));
    assertEquals(Optional.of(line.pairs().getLast()), line.pair(PlanningKeyword.DEADLINE));
  }

  @Test
  void planningLineInTheBodyOfAFixture() {
    Document document =
        ParserChecks.parseChecked(
            Fixtures.source("/synthetic/planning-line-in-body.org"),
            SyntaxSettings.DEFAULTS,
            "planning-line-in-body");

    assertEquals(
        List.of(1),
        Trees.all(document, PlanningLine.class).stream()
            .map(line -> document.source().positionAt(line.span().start()).line())
            .toList());
  }

  /** The figures of plan/examples/DEMO-NOTES.md §2. */
  @Test
  void planningLinesOfTheDemoFile() {
    Document document =
        ParserChecks.parseChecked(
            Fixtures.source(Fixtures.DEMO), ParserChecks.DEMO_SETTINGS, Fixtures.DEMO);
    List<PlanningLine> lines =
        document.allEntries().stream().flatMap(entry -> entry.planning().stream()).toList();

    assertEquals(196, lines.size());
    assertEquals(
        "{CLOSED=80, CLOSED DEADLINE=6, CLOSED DEADLINE SCHEDULED=17, CLOSED SCHEDULED=73,"
            + " CLOSED SCHEDULED DEADLINE=6, DEADLINE=4, SCHEDULED=10}",
        lines.stream()
            .map(line ->
                line.pairs().stream()
                    .map(PlanningPair::keyword)
                    .map(PlanningKeyword::name)
                    .collect(Collectors.joining(" ")))
            .collect(Collectors.groupingBy(o -> o, TreeMap::new, Collectors.counting()))
            .toString());
    // Every pair has its timestamp, and nothing on these lines is left over as text.
    assertTrue(
        lines.stream()
            .allMatch(line ->
                line.token(TokenKind.TEXT).isEmpty()
                    && line.pairs().stream().allMatch(p -> p.timestamp().isPresent())));

    SourceText source = document.source();
    var path = Trees.path(document, source.lineStart(419 - 1));
    assertTrue(path.getLast() instanceof Paragraph, "line 419");
  }

  private static Document parse(String text) {
    return ParserChecks.parseChecked(SourceText.of(text), SyntaxSettings.DEFAULTS, "case");
  }
}
