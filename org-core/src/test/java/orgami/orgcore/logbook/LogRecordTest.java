package orgami.orgcore.logbook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Assertions;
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
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Trees;

class LogRecordTest {
  private static final String NOW = "[2024-02-29 Thu 14:05]";

  /** What Org writes with its default wordings; NOW stands for the time of the record. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "State \"DONE\"       from \"TODO\"       NOW;StateChange DONE TODO",
        "State \"DONE\" from \"TODO\" NOW;StateChange DONE TODO",
        "State \"TODO\"       from              NOW;StateChange TODO -",
        "State              from \"TODO\"       NOW;StateChange - TODO",
        "State \"IN \u00C9TAT\" from \"A/B\" NOW \\\\;StateChange IN \u00C9TAT A/B",
        "Rescheduled from \"[2024-02-28 Wed]\" on NOW;RESCHEDULED [2024-02-28 Wed]",
        "Rescheduled from \"[2024-02-28 Wed 9:00 +1w]\" on NOW \\\\;"
            + "RESCHEDULED [2024-02-28 Wed 9:00 +1w]",
        "Not scheduled, was \"[2024-02-28 Wed]\" on NOW;SCHEDULE_REMOVED [2024-02-28 Wed]",
        "New deadline from \"[2024-02-28 Wed]\" on NOW;DEADLINE_CHANGED [2024-02-28 Wed]",
        "Removed deadline, was \"[2024-02-28 Wed]\" on NOW;DEADLINE_REMOVED [2024-02-28 Wed]",
        "Note taken on NOW \\\\;LogNote Note taken on",
        "CLOSING NOTE NOW;LogNote CLOSING NOTE",
        "Refiled on NOW;LogNote Refiled on",
        "NOW;LogNote -",
        // Not quite the wording: a note, never a wrong change.
        "State DONE from TODO NOW;LogNote State DONE from TODO",
        "State \"DONE\" NOW;LogNote State \"DONE\"",
        "State \"DONE from NOW;LogNote State \"DONE from",
        "Rescheduled from \"tomorrow\" on NOW;LogNote Rescheduled from \"tomorrow\" on",
        "Rescheduled from \"[2024-02-28 Wed]\" NOW;LogNote Rescheduled from \"[2024-02-28 Wed]\"",
      })
  void records(String line, String expected) {
    SourceText source = SourceText.of("- " + line.replace("NOW", NOW) + "\n");
    LogRecord item = LogRecord.parse(source, new Span(2, source.length())).orElseThrow();

    assertEquals(NOW, source.text(item.at().span()));
    assertEquals(new Span(2, source.length()), item.span());
    assertEquals(Optional.empty(), item.note());
    assertEquals("", item.noteText(source));
    assertEquals(expected, describe(source, item));
  }

  private static String describe(SourceText source, LogRecord item) {
    return switch (item) {
      case StateChange change ->
          "StateChange "
              + change.to().map(source::text).orElse("-")
              + " "
              + change.from().map(source::text).orElse("-");
      case PlanningChange change -> change.kind() + " " + source.text(change.before().span());
      case LogNote note -> "LogNote " + note.label().map(source::text).orElse("-");
    };
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "Text",
        "\\\\",
        "Note taken on <2024-02-29 Thu 14:05>",
        "Note taken on [2024-02-29 Thu 14:05] and more",
        "Note taken on [2024-02-29 Thu 14:05",
        "Text\n[2024-02-29 Thu 14:05]"
      })
  void notRecords(String text) {
    assertEquals(
        Optional.empty(), LogRecord.parse(SourceText.of(text), new Span(0, text.length())));
  }

  @Test
  void noteOnTheFollowingLines() {
    String text = "- Note taken on " + NOW + " \\\\\r\n  One\r\n    two\r\n\r\n  three\r\n\r\n";
    SourceText source = SourceText.of(text);
    LogRecord item = LogRecord.parse(source, new Span(2, text.length())).orElseThrow();

    assertEquals(
        new Span(text.indexOf("  One"), text.indexOf("three") + 5), item.note().orElseThrow());
    assertEquals("One\n  two\n\nthree", item.noteText(source));
  }

  /** The records of plan/examples/DEMO-NOTES.md §3, lines 337, 631 and 1063. */
  @Test
  void logbooksOfTheDemoFile() {
    Document document =
        OrgParser.parse(Fixtures.source(Fixtures.DEMO), new SyntaxSettings(Set.of("TODO", "DONE")));
    SourceText source = document.source();
    List<Drawer> logbooks =
        Trees.all(document, Drawer.class).stream()
            .filter(drawer -> source.text(drawer.name().orElseThrow()).equals("LOGBOOK"))
            .toList();

    assertEquals(
        List.of(337, 631, 1063),
        logbooks.stream().map(node -> source.positionAt(node.span().start()).line() + 1).toList());
    assertEquals(
        List.of(1, 0, 0), logbooks.stream().map(node -> Logbook.clocks(node).size()).toList());
    LogRecord first = onlyRecord(source, logbooks.get(0));
    assertInstanceOf(LogNote.class, first);
    assertTrue(first.note().isPresent());
    for (Drawer logbook : logbooks.subList(1, 3)) {
      PlanningChange change = assertInstanceOf(PlanningChange.class, onlyRecord(source, logbook));
      assertEquals(PlanningChange.Kind.RESCHEDULED, change.kind());
    }
  }

  private static LogRecord onlyRecord(SourceText source, Drawer logbook) {
    List<LogRecord> records = Logbook.records(source, logbook);
    assertEquals(1, records.size());
    return records.getFirst();
  }

  @Test
  void hostileLinesTakeLinearTime() {
    for (String unit : List.of("[", "[2024-02-29 ", "\"", "State \"", "\\\\", " ", "\n ")) {
      String text = "State \"" + unit.repeat(1_000_000 / unit.length()) + NOW;
      SourceText source = SourceText.of(text);
      Assertions.assertTimeout(
          Duration.ofSeconds(5),
          () -> {
            Optional<LogRecord> found = LogRecord.parse(source, new Span(0, text.length()));
            found.ifPresent(item -> assertTrue(item.noteText(source).length() < text.length()));
          });
    }
  }
}
