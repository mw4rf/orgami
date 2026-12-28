package orgami.app.spike.editor.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class OrgTokenizerTest {
  @Test
  void cutsAHeadlineIntoItsParts() {
    assertEquals(
        List.of(
            "HEADLINE ** ",
            "TODO TODO",
            "HEADLINE  Water ",
            "TIMESTAMP <2026-05-01 Fri>",
            "HEADLINE  ",
            "TAGS :home:garden:"),
        describe("** TODO Water <2026-05-01 Fri> :home:garden:"));
    assertEquals(List.of("HEADLINE * ", "DONE DONE"), describe("* DONE"));
  }

  @Test
  void keepsOtherLinesOutOfHeadlines() {
    assertEquals(List.of("HEADLINE * TODOS"), describe("* TODOS"));
    assertEquals(List.of(), describe("*bold* text"));
    assertEquals(List.of(), describe("plain text, 10:30: no drawer"));
  }

  @Test
  void findsDrawersTimestampsAndTables() {
    assertEquals(List.of("DRAWER :PROPERTIES:"), describe(":PROPERTIES:"));
    assertEquals(List.of("DRAWER :ID: sample-1"), describe(":ID: sample-1"));
    assertEquals(List.of("DRAWER :END:"), describe(":END:"));
    assertEquals(
        List.of("TIMESTAMP [2026-05-01]", "TIMESTAMP <2026-05-02 10:00>"),
        describe("from [2026-05-01] to <2026-05-02 10:00>."));
    assertEquals(List.of("TABLE | a | b |"), describe("| a | b |"));
  }

  @Test
  void neverOverlapsOnTheSample() {
    for (String line : SampleNote.text().split("\n", -1)) {
      int column = 0;
      for (OrgToken token : OrgTokenizer.tokenize(line)) {
        assertEquals(true, token.start() >= column && token.end() > token.start(), line);
        column = token.end();
      }
      assertEquals(true, column <= line.length(), line);
    }
  }

  private static List<String> describe(String line) {
    return OrgTokenizer.tokenize(line).stream()
        .map(token -> token.kind() + " " + line.substring(token.start(), token.end()))
        .toList();
  }
}
