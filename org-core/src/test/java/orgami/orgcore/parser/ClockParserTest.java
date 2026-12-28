package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Trees;

class ClockParserTest {
  private static final String START = "[2024-02-29 Thu 10:00]";
  private static final String END = "[2024-02-29 Thu 11:30]";

  @ParameterizedTest
  @CsvSource(
      ignoreLeadingAndTrailingWhitespace = false,
      nullValues = "-",
      value = {
        "CLOCK: [1],10:00,-,-",
        "  \tCLOCK: \t[1] \t,10:00,-,-",
        "CLOCK: [1]--[2] =>  1:30,10:00,11:30,PT1H30M",
        "CLOCK: [1]--[2] => 212:12 ,10:00,11:30,PT212H12M",
        "CLOCK: [1]--[2],10:00,11:30,-",
        "CLOCK: => 1:30,-,-,PT1H30M",
        "clock: [1],10:00,-,-",
        "CLOCK: => 1234567890:00,-,-,-",
      })
  void clocks(String line, String start, String end, String duration) {
    SourceText source = SourceText.of(expand(line));
    Clock clock = Trees.all(ParserChecks.parse(source.text()), Clock.class).getFirst();

    assertEquals(
        Optional.ofNullable(start), clock.start().map(stamp -> time(stamp.start().orElseThrow())));
    assertEquals(
        Optional.ofNullable(end), clock.end().map(stamp -> time(stamp.start().orElseThrow())));
    assertEquals(Optional.ofNullable(duration).map(Duration::parse), clock.writtenDuration(source));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "CLOCK:",
        "CLOCK: ",
        "CLOCK:[1]",
        "CLOCK [1]",
        "CLOCKS: [1]",
        "CLOCK: [1] => 1:30",
        "CLOCK: [1] text",
        "CLOCK: [1]--[2] => 1:3",
        "CLOCK: [1]--[2] => 1:300",
        "CLOCK: [1]--[2] => :30",
        "CLOCK: [1]--[2]=> 1:30",
        "CLOCK: [1]--[2] =>1:30",
        "CLOCK: [1]--[2] =>",
        "CLOCK: [1]--[2] => 1:30 x",
        "CLOCK: <2024-02-29 Thu 10:00>",
        "x CLOCK: [1]"
      })
  void notClocks(String line) {
    assertEquals("paragraph 1-1", ElementLines.ofBody(expand(line)));
  }

  @Test
  void clockInterruptsAParagraph() {
    assertEquals(
        "paragraph 1-1; clock 2-2; paragraph 3-3",
        ElementLines.ofBody(expand("Text\nCLOCK: [1]\nText\n")));
  }

  @Test
  void clockOfTheDemoFile() {
    Document document = OrgParser.parse(Fixtures.source(Fixtures.DEMO), ParserChecks.DEMO_SETTINGS);
    var clocks = Trees.all(document, Clock.class);

    assertEquals(1, clocks.size());
    assertEquals(
        Optional.of(Duration.ofMinutes(107)), clocks.getFirst().writtenDuration(document.source()));
    assertTrue(clocks.getFirst().end().isPresent());
  }

  private static String expand(String line) {
    return line.replace("[1]", START).replace("[2]", END);
  }

  private static String time(ClockTime time) {
    return time.hour() + ":" + (time.minute() < 10 ? "0" : "") + time.minute();
  }
}
